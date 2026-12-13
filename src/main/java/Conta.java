import java.math.BigDecimal;

public class Conta {
    private final int idConta;
    private final String nomeTitular;
    private final BigDecimal saldo;

    public Conta(int idConta, String nomeTitular, BigDecimal saldo) {
        this.idConta = idConta;
        this.nomeTitular = nomeTitular != null ? nomeTitular : "";
        this.saldo = saldo != null ? saldo : BigDecimal.ZERO;
    }

    public int getIdConta() {
        return idConta;
    }

    public String getNomeTitular() {
        return nomeTitular;
    }

    public BigDecimal getSaldo() {
        return saldo;
    }
}
