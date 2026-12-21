package pt.rjp.guard;

import java.net.IDN;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only the exact canonical HTTPS host is trusted. No network lookups or wildcard matching. */
public final class SiteTrustRules {
    private static final Pattern LINK = Pattern.compile(
            "(?iu)(?:https?://|www\\.)[^\\s<>\"'…]+|(?<![\\p{L}\\p{N}_.@/-])(?:[\\p{L}\\p{N}][\\p{L}\\p{N}-]*\\.)+[\\p{L}][\\p{L}\\p{N}-]+[^\\s<>\"'…]*");
    private static final Pattern LEGACY_LINK = Pattern.compile("(?i)(https?://|www\\.|\\b[a-z0-9][a-z0-9.-]*\\.(com|pt|net|org|xyz|top|info|click|live|site|online|shop|icu|buzz|link)\\b)");
    private static final Pattern DNS_NAME = Pattern.compile("(?i)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+(?:[a-z]{2,63}|xn--[a-z0-9-]{2,59})");
    private SiteTrustRules() {}

    /** Returns the exact normalized domain or an empty string if not eligible for trust. */
    public static String canonicalHost(String input) {
        if (input == null) return "";
        String value = input.trim();
        if (value.isEmpty() || value.length() > 4096 || value.contains("\\") || value.contains("*")
                || value.chars().anyMatch(Character::isWhitespace)) return "";
        try {
            // Bare host/path is accepted as HTTPS; explicit HTTP or foreign schemes are not.
            URI uri = new URI(value.matches("(?i)^[a-z][a-z0-9+.-]*://.*") ? value : "https://" + value);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.isOpaque() || uri.getRawUserInfo() != null) return "";
            String authority = uri.getRawAuthority();
            if (authority == null || authority.isEmpty() || authority.contains("@") || authority.contains("%")) return "";
            // Do not whitelist nonstandard ports or IP literals.
            int colon = authority.indexOf(':');
            if (colon >= 0) {
                if (!authority.substring(colon).equals(":443")) return "";
                authority = authority.substring(0, colon);
            }
            if (authority.endsWith(".")) authority = authority.substring(0, authority.length() - 1);
            String ascii = IDN.toASCII(authority, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
            if (ascii.length() > 253 || !DNS_NAME.matcher(ascii).matches()) return "";
            return ascii;
        } catch (Exception e) { return ""; }
    }

    private static String trimSentencePunctuation(String value) {
        while (!value.isEmpty() && ".,;!?)]}".indexOf(value.charAt(value.length() - 1)) >= 0) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    public static final class Scan {
        public final boolean hasLinks;
        public final boolean hasUntrustedLinks;
        public final int trustedLinkCount;
        public final List<String> eligibleHosts;
        Scan(boolean hasLinks, boolean hasUntrustedLinks, int trustedLinkCount, Set<String> hosts) {
            this.hasLinks = hasLinks;
            this.hasUntrustedLinks = hasUntrustedLinks;
            this.trustedLinkCount = trustedLinkCount;
            this.eligibleHosts = Collections.unmodifiableList(new ArrayList<>(hosts));
        }
    }

    public static Scan scan(String text, Set<String> trustedHosts) {
        if (text == null) text = "";
        Set<String> saved = trustedHosts == null ? Collections.emptySet() : trustedHosts;
        Set<String> found = new LinkedHashSet<>();
        Matcher matcher = LINK.matcher(text);
        // Keep the legacy detector as a conservative fallback for malformed links.
        Matcher legacy = LEGACY_LINK.matcher(text);
        boolean hasLinks = false, untrusted = false;
        int trusted = 0;
        int previousEnd = 0;
        while (matcher.find()) {
            if (legacy.region(previousEnd, matcher.start()).find()) {
                hasLinks = true; untrusted = true;
            }
            previousEnd = matcher.end();
            hasLinks = true;
            String candidate = trimSentencePunctuation(matcher.group());
            String host = canonicalHost(candidate);
            if (!host.isEmpty()) found.add(host);
            // No partial exemptions for malformed, ambiguous or non-HTTPS links.
            String lower = candidate.toLowerCase(Locale.ROOT);
            int afterScheme = lower.startsWith("https://") ? 8 : lower.startsWith("http://") ? 7 : 0;
            boolean nestedUrl = lower.indexOf("https://", afterScheme) >= 0 || lower.indexOf("http://", afterScheme) >= 0;
            if (host.isEmpty() || !saved.contains(host) || nestedUrl) untrusted = true;
            else trusted++;
        }
        if (legacy.region(previousEnd, text.length()).find()) { hasLinks = true; untrusted = true; }
        return new Scan(hasLinks, untrusted, trusted, found);
    }
}
