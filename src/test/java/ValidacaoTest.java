import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ValidacaoTest {

    @Test
    void aceitaPontoDecimal() {
        assertEquals(new BigDecimal("100.50"), Validacao.parseValor("100.50"));
    }

    @Test
    void aceitaVirgulaDecimalBrasileira() {
        assertEquals(new BigDecimal("100.50"), Validacao.parseValor("100,50"));
    }

    @Test
    void aceitaSeparadorDeMilhar() {
        assertEquals(new BigDecimal("1000.50"), Validacao.parseValor("1.000,50"));
    }

    @Test
    void aceitaInteiro() {
        assertEquals(new BigDecimal("50.00"), Validacao.parseValor("50"));
    }

    @Test
    void rejeitaNaNEInfinity() {
        assertThrows(IllegalArgumentException.class, () -> Validacao.parseValor("NaN"));
        assertThrows(IllegalArgumentException.class, () -> Validacao.parseValor("Infinity"));
    }

    @Test
    void rejeitaZeroENegativo() {
        assertThrows(IllegalArgumentException.class, () -> Validacao.parseValor("0"));
        assertThrows(IllegalArgumentException.class, () -> Validacao.parseValor("-10,00"));
    }

    @Test
    void rejeitaMaisDeDuasCasasDecimais() {
        assertThrows(IllegalArgumentException.class, () -> Validacao.parseValor("10,999"));
    }

    @Test
    void rejeitaTextoVazioOuNaoNumerico() {
        assertThrows(IllegalArgumentException.class, () -> Validacao.parseValor(""));
        assertThrows(IllegalArgumentException.class, () -> Validacao.parseValor("abc"));
        assertThrows(IllegalArgumentException.class, () -> Validacao.parseValor(null));
    }

    @Test
    void validaNome() {
        assertEquals("Maria", Validacao.validarNome("  Maria  "));
        assertThrows(IllegalArgumentException.class, () -> Validacao.validarNome(""));
        assertThrows(IllegalArgumentException.class,
                () -> Validacao.validarNome("a".repeat(Validacao.NOME_MAX + 1)));
    }

    @Test
    void validaSenhaMinima() {
        Validacao.validarSenha("123456"); // não lança
        assertThrows(IllegalArgumentException.class, () -> Validacao.validarSenha("12345"));
        assertThrows(IllegalArgumentException.class, () -> Validacao.validarSenha(null));
    }
}
