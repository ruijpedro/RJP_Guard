package pt.rjp.guard;

import android.Manifest;
import android.app.Notification;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.ContactsContract;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class GuardNotificationListener extends NotificationListenerService {
    private static final Pattern PHONE_PATTERN = Pattern.compile("(?<!\\d)(?:\\+?\\d[\\d .()\\-]{7,}\\d)(?!\\d)");

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active == null) return;
            for (StatusBarNotification sbn : active) {
                if (sbn == null || getPackageName().equals(sbn.getPackageName())) continue;
                String appName = appLabel(sbn.getPackageName());
                AppTrustStore.observeApp(this, sbn.getPackageName(), appName);
            }
        } catch (Exception ignored) {}
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || sbn.getNotification() == null) return;
        if (getPackageName().equals(sbn.getPackageName())) return;

        Notification n = sbn.getNotification();
        String title = stringExtra(n, Notification.EXTRA_TITLE);
        String text = stringExtra(n, Notification.EXTRA_TEXT);
        String big = stringExtra(n, Notification.EXTRA_BIG_TEXT);
        String subText = stringExtra(n, Notification.EXTRA_SUB_TEXT);

        String appName = appLabel(sbn.getPackageName());
        AppTrustStore.observeApp(this, sbn.getPackageName(), appName);
        String appMode = AppTrustStore.modeFor(this, sbn.getPackageName());
        if (AppTrustStore.MODE_IGNORE.equals(appMode)) return;

        String combined = (title + " " + text + " " + big + " " + subText).trim();

        if (combined.length() < 8) return;
        // Score the content before applying trust exceptions. A reported domain
        // or other strong fraud pattern must not be hidden by a trusted app.
        RiskAnalyzer.Result result = RiskAnalyzer.analyze(this, combined);
        if (TrustedNotificationClassifier.shouldSuppressInformational(sbn.getPackageName(), appMode, result.reportedDomain)) {
            AppTrustStore.recordScrutiny(this, sbn.getPackageName(), appName,
                    "ℹ️ APP INFORMATIVA — SEM DOMÍNIO REPORTADO", false);
            return;
        }
        boolean messaging = TrustedNotificationClassifier.isMessagingNotification(sbn.getPackageName(), n);
        boolean trustedMode = AppTrustStore.MODE_TRUSTED.equals(appMode)
                || AppTrustStore.MODE_SYSTEM_TRUSTED.equals(appMode);

        TrustedNotificationClassifier.Result trustedEvent = TrustedNotificationClassifier.classify(
                sbn.getPackageName(), appMode, n, combined);
        if (trustedEvent.safe && result.level != RiskAnalyzer.Level.SCAM) {
            AppTrustStore.recordSafeEvent(this, sbn.getPackageName(), appName,
                    trustedEvent.verdict, trustedEvent.reason, trustedEvent.update);
            return;
        }

        // Safe numbers may suppress low-confidence warnings only when the number
        // is the displayed sender (not an order/reference number in the body).
        String senderNumber = PHONE_PATTERN.matcher(title.trim()).matches() ? extractNumber(title) : "";
        if (senderNumber.isEmpty() && messaging) senderNumber = numberForUniqueContactName(title);
        boolean safeSender = !senderNumber.isEmpty() && GuardStore.isSafe(this, senderNumber);
        // Do not store a reference or order number as the sender's phone number.
        String number = senderNumber;

        boolean suppressedWarning = TrustedNotificationClassifier.shouldSuppressWarning(
                result.level, trustedMode, messaging, safeSender);
        boolean alertGenerated = result.level != RiskAnalyzer.Level.SAFE && !suppressedWarning;
        if (result.level == RiskAnalyzer.Level.SAFE && trustedMode && !messaging) {
            AppTrustStore.recordSafeEvent(this, sbn.getPackageName(), appName,
                    "🟢 NOTIFICAÇÃO SEM SINAIS DE BURLA",
                    "Notificação habitual de app confiável, sem sinais suficientes de burla.", false);
            return;
        }
        String scrutinyVerdict = result.level == RiskAnalyzer.Level.SCAM
                ? "🔴 POSSÍVEL BURLA"
                : suppressedWarning ? "🟢 AVISO FRACO SUPRIMIDO"
                : result.level == RiskAnalyzer.Level.WARNING ? "🟡 ATENÇÃO" : "🟢 SEM SINAIS SUFICIENTES";
        AppTrustStore.recordScrutiny(this, sbn.getPackageName(), appName, scrutinyVerdict, alertGenerated);
        if (!alertGenerated) return;

        String sender = title.trim();
        if (sender.isEmpty()) sender = !number.isEmpty() ? number : "Remetente não identificado";

        String alertTitle = result.level == RiskAnalyzer.Level.SCAM ? "🔴 POSSÍVEL BURLA" : "🟡 ATENÇÃO";
        String warning = result.reason + " Não envie dinheiro, códigos ou dados pessoais.";
        GuardNotifier.show(this, alertTitle + " • " + appName, warning, result.level == RiskAnalyzer.Level.SCAM);

        String level = result.level == RiskAnalyzer.Level.SCAM ? "🔴 POSSÍVEL BURLA" : "🟡 ATENÇÃO";
        GuardStore.addAlert(this, new AlertRecord(
                System.currentTimeMillis(),
                "Mensagem / notificação",
                sender,
                number,
                appName,
                level,
                result.reason + (trustedMode ? " • App confiável; conteúdo suspeito mantido em análise." : ""),
                "Análise local RJP Guard • " + AppTrustStore.modeLabel(appMode),
                "Alerta apresentado",
                snippet(text.isEmpty() ? big : text),
                sbn.getPackageName(),
                String.join("\n", SiteTrustRules.scan(combined, java.util.Collections.emptySet()).eligibleHosts)
        ));
        GuardStore.addHistory(this, level + " — " + appName + " — " + sender + " — " + result.reason);
    }

    private String stringExtra(Notification n, String key) {
        if (n.extras == null) return "";
        CharSequence value = n.extras.getCharSequence(key, "");
        return value == null ? "" : value.toString().trim();
    }

    private String extractNumber(String value) {
        if (value == null || value.isEmpty()) return "";
        Matcher m = PHONE_PATTERN.matcher(value);
        while (m.find()) {
            String candidate = m.group();
            String canonical = SpamDatabase.canonical(candidate);
            if (canonical.length() >= 9 && canonical.length() <= 15) return candidate.trim();
        }
        return "";
    }


    private String numberForUniqueContactName(String displayName) {
        if (displayName == null || displayName.trim().isEmpty()) return "";
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return "";

        String found = "";
        String selection = ContactsContract.Contacts.DISPLAY_NAME_PRIMARY + " = ?";
        String[] args = {displayName.trim()};
        String[] projection = {ContactsContract.CommonDataKinds.Phone.NUMBER};
        try (Cursor cursor = getContentResolver().query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI, projection, selection, args, null)) {
            if (cursor == null) return "";
            while (cursor.moveToNext()) {
                String value = cursor.getString(0);
                if (value == null || value.trim().isEmpty()) continue;
                if (found.isEmpty()) found = value.trim();
                else if (!SpamDatabase.canonical(found).equals(SpamDatabase.canonical(value))) return "";
            }
        } catch (Exception ignored) { return ""; }
        return found;
    }

    private String snippet(String value) {
        if (value == null) return "";
        String s = value.replaceAll("\\s+", " ").trim();
        return s.length() <= 180 ? s : s.substring(0, 177) + "…";
    }

    private String appLabel(String packageName) {
        try {
            return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(packageName, 0)).toString();
        } catch (Exception e) {
            return packageName;
        }
    }
}
