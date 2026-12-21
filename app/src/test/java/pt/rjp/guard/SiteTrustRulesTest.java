package pt.rjp.guard;

import org.junit.Test;
import java.util.Collections;
import java.util.Set;

import static org.junit.Assert.*;

public class SiteTrustRulesTest {
    private static final Set<String> SAVED = Collections.singleton("exemplo.pt");

    @Test public void acceptsOnlyCanonicalExplicitHost() {
        assertEquals("exemplo.pt", SiteTrustRules.canonicalHost("https://EXEMPLO.pt:443/conta?q=1"));
        assertEquals("www.exemplo.pt", SiteTrustRules.canonicalHost("www.exemplo.pt"));
        assertEquals("exemplo.pt", SiteTrustRules.canonicalHost("exemplo.pt"));
        assertEquals("xn--caf-dma.pt", SiteTrustRules.canonicalHost("https://café.pt/info"));
        assertEquals("", SiteTrustRules.canonicalHost("http://exemplo.pt"));
        assertEquals("", SiteTrustRules.canonicalHost("https://exemplo.pt@falso.pt"));
        assertEquals("", SiteTrustRules.canonicalHost("https://exemplo.pt:8443"));
        assertEquals("", SiteTrustRules.canonicalHost("*.exemplo.pt"));
        assertEquals("", SiteTrustRules.canonicalHost("file://exemplo.pt"));
        assertEquals("", SiteTrustRules.canonicalHost("https://exemplo.pt\\@falso.pt"));
        assertEquals("", SiteTrustRules.canonicalHost("https://127.0.0.1"));
    }

    @Test public void exactMatchDoesNotTrustLookalikesOrOtherLinks() {
        assertFalse(SiteTrustRules.scan("Consulta https://exemplo.pt/conta.", SAVED).hasUntrustedLinks);
        assertFalse(SiteTrustRules.scan("Consulta exemplo.pt", SAVED).hasUntrustedLinks);
        assertTrue(SiteTrustRules.scan("https://exemplo.pt.falso.pt", SAVED).hasUntrustedLinks);
        assertTrue(SiteTrustRules.scan("https://falso-exemplo.pt", SAVED).hasUntrustedLinks);
        assertTrue(SiteTrustRules.scan("https://sub.exemplo.pt", SAVED).hasUntrustedLinks);
        assertTrue(SiteTrustRules.scan("http://exemplo.pt", SAVED).hasUntrustedLinks);
        assertTrue(SiteTrustRules.scan("https://exemplo.pt@falso.pt", SAVED).hasUntrustedLinks);
        assertTrue(SiteTrustRules.scan("https://exemplo.pt https://falso.pt", SAVED).hasUntrustedLinks);
        assertTrue(SiteTrustRules.scan("https://exemplo.pt/?redirect=https://falso.pt", SAVED).hasUntrustedLinks);
        assertTrue(SiteTrustRules.scan("https://exemplo.pt", Collections.emptySet()).hasUntrustedLinks);
        assertTrue(SiteTrustRules.scan("https://exemplo.pt https://", SAVED).hasUntrustedLinks);
        SiteTrustRules.Scan scan = SiteTrustRules.scan("https://exemplo.pt/a?secret=1 https://outro.pt/b", SAVED);
        assertEquals(2, scan.eligibleHosts.size());
        assertEquals("exemplo.pt", scan.eligibleHosts.get(0));
        assertEquals("outro.pt", scan.eligibleHosts.get(1));
    }

    @Test public void trustReducesWeakLinkOnly() {
        String normal = "Banco: confirme o pagamento em https://exemplo.pt";
        assertEquals(RiskAnalyzer.Level.WARNING, RiskAnalyzer.analyzeWithTrustedSites(normal, Collections.emptySet(), "").level);
        assertEquals(RiskAnalyzer.Level.SAFE, RiskAnalyzer.analyzeWithTrustedSites(normal, SAVED, "").level);
        assertEquals(RiskAnalyzer.Level.WARNING, RiskAnalyzer.analyzeWithTrustedSites(normal + " https://falso.pt", SAVED, "").level);
        assertEquals(RiskAnalyzer.Level.SCAM, RiskAnalyzer.analyzeWithTrustedSites("Envie o código SMS em https://exemplo.pt", SAVED, "").level);
        RiskAnalyzer.Result reported = RiskAnalyzer.analyzeWithTrustedSites("https://exemplo.pt", SAVED, "exemplo.pt");
        assertEquals(RiskAnalyzer.Level.SCAM, reported.level);
        assertTrue(reported.reportedDomain);
        assertEquals(RiskAnalyzer.Level.WARNING, RiskAnalyzer.analyzeWithTrustedSites("Veja https://bit.ly/abc", Collections.singleton("bit.ly"), "").level);
    }
}
