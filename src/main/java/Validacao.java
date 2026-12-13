import java.math.BigDecimal;

/**
 * Validações puras (sem banco de dados) usadas pelo console e pelo DAO.
 * Ficam separadas para poderem ser testadas isoladamente.
 */
public final class Validacao {

    public static final int NOME_MAX = 100; // coluna nome_titular VARCHAR(100)
    public static final int SENHA_MIN = 6;

    private Validacao() {
    }

    /**
     * Converte o texto digitado em valor monetário.
     * Aceita vírgula ou ponto como separador decimal ("100,50", "100.50")
     * e separador de milhar ("1.000,50"). Rejeita texto não numérico
     * (inclui "NaN"/"Infinity", que o Double.parseDouble aceitava),
     * valores menores ou iguais a zero e mais de 2 casas decimais.
     */
    public static BigDecimal parseValor(String texto) {
        if (texto == null || texto.isBlank()) {
            throw new IllegalArgumentException("Valor inválido: informe um número maior que zero.");
        }
        String normalizado = texto.trim().replace(" ", "");
        if (normalizado.contains(",") && normalizado.contains(".")) {
            // Formato brasileiro com milhar: 1.000,50
            normalizado = normalizado.replace(".", "").replace(",", ".");
        } else if (normalizado.contains(",")) {
            normalizado = normalizado.replace(",", ".");
        }
        BigDecimal valor;
        try {
            valor = new BigDecimal(normalizado);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Valor inválido: informe um número maior que zero.");
        }
        validarValor(valor);
        return valor.setScale(2);
    }

    /** Garante valor positivo com no máximo 2 casas decimais (DECIMAL(10,2)). */
    public static void validarValor(BigDecimal valor) {
        if (valor == null || valor.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Valor inválido: deve ser maior que zero.");
        }
        if (valor.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("Valor inválido: use no máximo 2 casas decimais.");
        }
    }

    public static String validarNome(String nome) {
        if (nome == null || nome.isBlank()) {
            throw new IllegalArgumentException("Nome do titular não pode ser vazio.");
        }
        String limpo = nome.trim();
        if (limpo.length() > NOME_MAX) {
            throw new IllegalArgumentException(
                    "Nome do titular deve ter no máximo " + NOME_MAX + " caracteres.");
        }
        return limpo;
    }

    public static void validarSenha(String senha) {
        if (senha == null || senha.length() < SENHA_MIN) {
            throw new IllegalArgumentException(
                    "Senha deve ter pelo menos " + SENHA_MIN + " caracteres.");
        }
    }
}
