package pt.rjp.guard;

import org.junit.Test;
import static org.junit.Assert.*;

public class RiskAnalyzerTest {
    private void check(RiskAnalyzer.Level expected, String message) {
        RiskAnalyzer.Result actual = RiskAnalyzer.analyze(message);
        assertEquals(message + " (" + actual.reason + ")", expected, actual.level);
    }

    @Test public void legitimateNotificationsRemainSilent() {
        check(RiskAnalyzer.Level.SAFE, "MB WAY: Pagamento concluído com sucesso, 12,90 EUR.");
        check(RiskAnalyzer.Level.SAFE, "Banco: Transferência recebida. Saldo atualizado.");
        check(RiskAnalyzer.Level.SAFE, "Via Verde: pagamento da portagem efetuado.");
        check(RiskAnalyzer.Level.SAFE, "CTT: a sua encomenda foi entregue. Mais informações em https://ctt.pt");
        check(RiskAnalyzer.Level.SAFE, "Google Play: Atualizações disponíveis para 3 aplicações.");
        check(RiskAnalyzer.Level.SAFE, "Segurança: o seu código de verificação é 123456. Nunca partilhe o código.");
        check(RiskAnalyzer.Level.SAFE, "O seu PIN foi alterado com sucesso.");
        check(RiskAnalyzer.Level.SAFE, "Olá pai, cheguei à escola.");
        check(RiskAnalyzer.Level.SAFE, "Novo número de encomenda 987654321.");
        check(RiskAnalyzer.Level.SAFE, "AnyDesk foi atualizado.");
        check(RiskAnalyzer.Level.SAFE, "A sincronização foi concluída agora.");
        check(RiskAnalyzer.Level.SAFE, "Não envie dinheiro nem partilhe o seu código.");
    }

    @Test public void actionableThreatsAreStillFlagged() {
        check(RiskAnalyzer.Level.SCAM, "Olá mãe, mudei de número. Envia dinheiro para este IBAN.");
        check(RiskAnalyzer.Level.SCAM, "CTT: encomenda retida. Pague a taxa em https://exemplo.invalid");
        check(RiskAnalyzer.Level.SCAM, "Banco: conta bloqueada. Regularize imediatamente em https://exemplo.invalid");
        check(RiskAnalyzer.Level.SCAM, "Envie o código SMS que recebeu.");
        check(RiskAnalyzer.Level.SCAM, "Instale AnyDesk para resolver o problema.");
        check(RiskAnalyzer.Level.SCAM, "Confirme os seus dados bancários em https://exemplo.invalid");
        check(RiskAnalyzer.Level.SCAM, "Não partilhe o seu código. Envie o código recebido para mim.");
        check(RiskAnalyzer.Level.WARNING, "Transfira 50 euros.");
        check(RiskAnalyzer.Level.WARNING, "Olá pai, tenho um novo número.");
        check(RiskAnalyzer.Level.WARNING, "Veja https://bit.ly/exemplo");
    }

    @Test public void informationalAppPolicy() {
        RiskAnalyzer.Result example = RiskAnalyzer.analyze("Exemplo de burla: envie o seu código SMS.");
        assertEquals("Example alone looks suspicious", RiskAnalyzer.Level.SCAM, example.level);
        assertTrue(AppTrustStore.isInformationalPackage("com.openai.chatgpt"));
        assertTrue(TrustedNotificationClassifier.shouldSuppressInformational("com.openai.chatgpt", AppTrustStore.MODE_TRUSTED, example.reportedDomain));
        assertFalse(TrustedNotificationClassifier.shouldSuppressInformational("com.openai.chatgpt", AppTrustStore.MODE_ANALYZE, false));
        assertFalse(TrustedNotificationClassifier.shouldSuppressInformational("com.openai.chatgpt", AppTrustStore.MODE_TRUSTED, true));
        assertFalse(TrustedNotificationClassifier.shouldSuppressInformational("com.whatsapp", AppTrustStore.MODE_TRUSTED, false));
        assertFalse(TrustedNotificationClassifier.shouldSuppressInformational("fake.com.openai.chatgpt", AppTrustStore.MODE_TRUSTED, false));
    }

    @Test public void trustNeverHidesStrongRiskOrMessagingWarnings() {
        assertTrue(TrustedNotificationClassifier.shouldSuppressWarning(RiskAnalyzer.Level.WARNING, true, false, false));
        assertFalse(TrustedNotificationClassifier.shouldSuppressWarning(RiskAnalyzer.Level.SCAM, true, false, false));
        assertFalse(TrustedNotificationClassifier.shouldSuppressWarning(RiskAnalyzer.Level.SCAM, true, true, true));
        assertFalse(TrustedNotificationClassifier.shouldSuppressWarning(RiskAnalyzer.Level.WARNING, true, true, false));
        assertTrue(TrustedNotificationClassifier.shouldSuppressWarning(RiskAnalyzer.Level.WARNING, false, true, true));
        assertFalse(TrustedNotificationClassifier.shouldSuppressWarning(RiskAnalyzer.Level.WARNING, false, false, false));
        assertTrue(TrustedNotificationClassifier.isMessagingNotification("com.whatsapp", null));
        assertTrue(TrustedNotificationClassifier.isMessagingNotification("com.whatsapp.w4b", null));
        assertTrue(TrustedNotificationClassifier.isMessagingNotification("org.thoughtcrime.securesms", null));
        assertFalse(TrustedNotificationClassifier.isMessagingNotification("com.android.vending", null));
    }
}
