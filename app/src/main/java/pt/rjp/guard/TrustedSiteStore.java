package pt.rjp.guard;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

/** User decisions are stored on-device in their own preferences, never in the community feed. */
public final class TrustedSiteStore {
    private static final String PREFS = "rjp_guard_trusted_sites";
    private static final String HOSTS = "exact_https_hosts";
    private TrustedSiteStore() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    public static synchronized Set<String> all(Context c) {
        if (c == null) return new TreeSet<>();
        Set<String> result = new TreeSet<>();
        for (String saved : prefs(c).getStringSet(HOSTS, new HashSet<>())) {
            String host = SiteTrustRules.canonicalHost(saved);
            if (!host.isEmpty() && host.equals(saved)) result.add(host);
        }
        return result;
    }

    public static synchronized boolean add(Context c, String input) {
        String host = SiteTrustRules.canonicalHost(input);
        if (c == null || host.isEmpty()) return false;
        Set<String> sites = all(c);
        sites.add(host);
        return prefs(c).edit().putStringSet(HOSTS, new HashSet<>(sites)).commit();
    }

    public static synchronized boolean remove(Context c, String host) {
        if (c == null) return false;
        Set<String> sites = all(c);
        if (!sites.remove(host)) return false;
        return prefs(c).edit().putStringSet(HOSTS, new HashSet<>(sites)).commit();
    }
}
