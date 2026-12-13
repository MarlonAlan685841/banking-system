import org.mindrot.jbcrypt.BCrypt;
import java.math.BigDecimal;
import java.sql.*;
import java.util.logging.Logger;
import java.util.logging.Level;

public class ContaDAO {
    private static final Logger LOGGER = Logger.getLogger(ContaDAO.class.getName());
    // Configuração via variáveis de ambiente (nunca grave senha no código):
    //   DB_URL      (padrão: jdbc:postgresql://localhost:5432/bank_db)
    //   DB_USER     (padrão: postgres)
    //   DB_PASSWORD (obrigatória, sem padrão)
    private static final String DB_URL = envOrDefault("DB_URL", "jdbc:postgresql://localhost:5432/bank_db");
    private static final String DB_USER = envOrDefault("DB_USER", "postgres");
    private static final String DB_PASSWORD = System.getenv("DB_PASSWORD");
    private Connection conn;

    private static String envOrDefault(String nome, String padrao) {
        String valor = System.getenv(nome);
        return (valor == null || valor.isBlank()) ? padrao : valor;
    }

    public ContaDAO() {
        if (DB_PASSWORD == null || DB_PASSWORD.isBlank()) {
            throw new IllegalStateException(
                "Variável de ambiente DB_PASSWORD não definida. "
                + "Defina DB_PASSWORD (e, se precisar, DB_URL e DB_USER) antes de executar.");
        }
        conectar();
    }

    private void conectar() {
        try {
            conn = DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD);
        } catch (SQLException e) {
            LOGGER.log(Level.SEVERE, "Erro ao conectar ao banco de dados: ", e);
            throw new RuntimeException("Falha na conexão com o banco de dados.");
        }
    }

    /** Devolve a conexão, reconectando se ela tiver caído/fechado. */
    private Connection conexao() {
        try {
            if (conn == null || conn.isClosed() || !conn.isValid(2)) {
                conectar();
            }
        } catch (SQLException e) {
            conectar();
        }
        return conn;
    }

    @FunctionalInterface
    private interface OperacaoTransacional<T> {
        T executar(Connection c) throws SQLException;
    }

    /**
     * Executa a operação numa transação única: commit no sucesso e
     * rollback em QUALQUER erro (SQLException ou validação), sempre
     * restaurando o autoCommit ao final.
     */
    private <T> T emTransacao(OperacaoTransacional<T> operacao) throws SQLException {
        Connection c = conexao();
        c.setAutoCommit(false);
        try {
            T resultado = operacao.executar(c);
            c.commit();
            return resultado;
        } catch (SQLException | RuntimeException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(true);
        }
    }

    public int criarConta(String nome, String senha) throws SQLException {
        String nomeValido = Validacao.validarNome(nome);
        Validacao.validarSenha(senha);
        String hashedSenha = BCrypt.hashpw(senha, BCrypt.gensalt());
        return emTransacao(c -> {
            String sql = "INSERT INTO contas (nome_titular, senha, saldo) VALUES (?, ?, 0.00) RETURNING id_conta";
            try (PreparedStatement pstmt = c.prepareStatement(sql)) {
                pstmt.setString(1, nomeValido);
                pstmt.setString(2, hashedSenha);
                try (ResultSet rs = pstmt.executeQuery()) {
                    if (rs.next()) {
                        int idConta = rs.getInt("id_conta");
                        registrarTransacao(c, idConta, "CRIACAO", BigDecimal.ZERO, null);
                        return idConta;
                    }
                    throw new SQLException("Falha ao recuperar ID da conta criada.");
                }
            }
        });
    }

    public Conta autenticarConta(int idConta, String senha) throws SQLException {
        String sql = "SELECT id_conta, nome_titular, senha, saldo FROM contas WHERE id_conta = ?";
        try (PreparedStatement pstmt = conexao().prepareStatement(sql)) {
            pstmt.setInt(1, idConta);
            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next() && senha != null && BCrypt.checkpw(senha, rs.getString("senha"))) {
                    return new Conta(rs.getInt("id_conta"), rs.getString("nome_titular"),
                            rs.getBigDecimal("saldo"));
                }
                return null;
            }
        }
    }

    /** Consulta o saldo atual direto do banco (não usa o valor da autenticação). */
    public BigDecimal consultarSaldo(int idConta) throws SQLException {
        String sql = "SELECT saldo FROM contas WHERE id_conta = ?";
        try (PreparedStatement pstmt = conexao().prepareStatement(sql)) {
            pstmt.setInt(1, idConta);
            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getBigDecimal("saldo");
                }
                throw new IllegalArgumentException("Conta não encontrada.");
            }
        }
    }

    public void depositar(int idConta, BigDecimal valor) throws SQLException {
        Validacao.validarValor(valor);
        emTransacao(c -> {
            String sql = "UPDATE contas SET saldo = saldo + ? WHERE id_conta = ?";
            try (PreparedStatement pstmt = c.prepareStatement(sql)) {
                pstmt.setBigDecimal(1, valor);
                pstmt.setInt(2, idConta);
                if (pstmt.executeUpdate() == 0) {
                    throw new IllegalArgumentException("Conta não encontrada.");
                }
            }
            registrarTransacao(c, idConta, "DEPOSITO", valor, null);
            return null;
        });
    }

    public void sacar(int idConta, BigDecimal valor) throws SQLException {
        Validacao.validarValor(valor);
        emTransacao(c -> {
            // O guard saldo >= ? no próprio UPDATE evita saldo negativo
            // mesmo com saques simultâneos.
            String sql = "UPDATE contas SET saldo = saldo - ? WHERE id_conta = ? AND saldo >= ?";
            try (PreparedStatement pstmt = c.prepareStatement(sql)) {
                pstmt.setBigDecimal(1, valor);
                pstmt.setInt(2, idConta);
                pstmt.setBigDecimal(3, valor);
                if (pstmt.executeUpdate() == 0) {
                    if (!contaExiste(c, idConta)) {
                        throw new IllegalArgumentException("Conta não encontrada.");
                    }
                    throw new IllegalArgumentException("Saldo insuficiente.");
                }
            }
            registrarTransacao(c, idConta, "SAQUE", valor, null);
            return null;
        });
    }

    public void transferir(int idContaOrigem, int idContaDestino, BigDecimal valor) throws SQLException {
        Validacao.validarValor(valor);
        if (idContaOrigem == idContaDestino) {
            throw new IllegalArgumentException("Não é possível transferir para a mesma conta.");
        }
        emTransacao(c -> {
            // Trava as duas linhas com FOR UPDATE, sempre na ordem crescente
            // de id para evitar deadlock entre transferências simultâneas.
            int menor = Math.min(idContaOrigem, idContaDestino);
            int maior = Math.max(idContaOrigem, idContaDestino);
            BigDecimal saldoMenor = saldoComTrava(c, menor);
            BigDecimal saldoMaior = saldoComTrava(c, maior);
            if (saldoMenor == null || saldoMaior == null) {
                throw new IllegalArgumentException(saldoMenor == null && menor == idContaOrigem
                        || saldoMaior == null && maior == idContaOrigem
                        ? "Conta de origem não encontrada."
                        : "Conta de destino não encontrada.");
            }
            BigDecimal saldoOrigem = (idContaOrigem == menor) ? saldoMenor : saldoMaior;
            if (saldoOrigem.compareTo(valor) < 0) {
                throw new IllegalArgumentException("Saldo insuficiente na conta de origem.");
            }

            atualizarSaldo(c, "UPDATE contas SET saldo = saldo - ? WHERE id_conta = ?",
                    valor, idContaOrigem);
            atualizarSaldo(c, "UPDATE contas SET saldo = saldo + ? WHERE id_conta = ?",
                    valor, idContaDestino);

            registrarTransacao(c, idContaOrigem, "TRANSFERENCIA_SAIDA", valor, idContaDestino);
            registrarTransacao(c, idContaDestino, "TRANSFERENCIA_ENTRADA", valor, idContaOrigem);
            return null;
        });
    }

    /** Lê o saldo travando a linha (SELECT ... FOR UPDATE); null se não existir. */
    private BigDecimal saldoComTrava(Connection c, int idConta) throws SQLException {
        String sql = "SELECT saldo FROM contas WHERE id_conta = ? FOR UPDATE";
        try (PreparedStatement pstmt = c.prepareStatement(sql)) {
            pstmt.setInt(1, idConta);
            try (ResultSet rs = pstmt.executeQuery()) {
                return rs.next() ? rs.getBigDecimal("saldo") : null;
            }
        }
    }

    private boolean contaExiste(Connection c, int idConta) throws SQLException {
        String sql = "SELECT 1 FROM contas WHERE id_conta = ?";
        try (PreparedStatement pstmt = c.prepareStatement(sql)) {
            pstmt.setInt(1, idConta);
            try (ResultSet rs = pstmt.executeQuery()) {
                return rs.next();
            }
        }
    }

    private void atualizarSaldo(Connection c, String sql, BigDecimal valor, int idConta)
            throws SQLException {
        try (PreparedStatement pstmt = c.prepareStatement(sql)) {
            pstmt.setBigDecimal(1, valor);
            pstmt.setInt(2, idConta);
            pstmt.executeUpdate();
        }
    }

    private void registrarTransacao(Connection c, int idConta, String tipo, BigDecimal valor,
            Integer idContaDestino) throws SQLException {
        String sql = "INSERT INTO transacoes (id_conta, tipo, valor, id_conta_destino) VALUES (?, ?, ?, ?)";
        try (PreparedStatement pstmt = c.prepareStatement(sql)) {
            pstmt.setInt(1, idConta);
            pstmt.setString(2, tipo);
            pstmt.setBigDecimal(3, valor);
            if (idContaDestino != null) {
                pstmt.setInt(4, idContaDestino);
            } else {
                pstmt.setNull(4, Types.INTEGER);
            }
            pstmt.executeUpdate();
        }
    }

    public void closeConnection() {
        try {
            if (conn != null && !conn.isClosed()) {
                conn.close();
            }
        } catch (SQLException e) {
            LOGGER.log(Level.WARNING, "Erro ao fechar conexão: ", e);
        }
    }
}
