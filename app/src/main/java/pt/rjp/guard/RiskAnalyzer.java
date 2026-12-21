package pt.rjp.guard;

import android.content.Context;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Set;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Local heuristic: score actionable requests and suspicious context, not isolated brand/status words. */
public final class RiskAnalyzer {
    public enum Level { SAFE("SEGURO"), WARNING("ATENÇÃO"), SCAM("POSSÍVEL BURLA"); public final String label; Level(String l){label=l;} }
    public static final class Result {
        public final Level level;
        public final String reason;
        public final boolean reportedDomain;
        Result(Level l, String r) { this(l, r, false); }
        Result(Level l, String r, boolean reportedDomain) { level = l; reason = r; this.reportedDomain = reportedDomain; }
    }

    private static final Pattern SHORTENER = Pattern.compile("\\b(bit\\.ly|tinyurl\\.com|t\\.co|cutt\\.ly|rebrand\\.ly|is\\.gd)/", Pattern.CASE_INSENSITIVE);
    private static final Pattern PAYMENT_REQUEST = Pattern.compile("\\b(?:transfira|pague|deposite|envia dinheiro|envie dinheiro|enviar dinheiro|manda dinheiro|mande dinheiro|mandar dinheiro)\\b|\\b(?:faca|faz|fazer|efetue|efetuar|realize|realizar|autorize|autorizar|solicito|solicitamos|proceda|transfere|transferir|pagar|depositar)\\b[^.!?]{0,40}\\b(?:pagamento|transferencia|deposito|mb way|mbway)\\b");
    private static final Pattern CREDENTIAL_REQUEST = Pattern.compile("\\b(?:envie|envia|enviar|partilhe|partilha|partilhar|compartilhe|compartilhar|forneca|fornecer|indique|indicar|introduza|introduzir|digite|informe|comunique|comunicar|confirme|confirmar|valide|validar|atualize|atualizar|insira|inserir|solicito|solicitamos)\\b[^.!?]{0,55}\\b(?:codigo|pin|password|palavra passe|senha|token|otp|credenciais|dados bancarios|dados do cartao|numero do cartao|dados pessoais)\\b");
    private static final Pattern CREDENTIAL_SHARING = Pattern.compile("\\b(?:envie|envia|enviar|partilhe|partilha|partilhar|compartilhe|compartilhar|forneca|fornecer|indique|indicar|comunique|comunicar)\\b[^.!?]{0,55}\\b(?:codigo|pin|password|palavra passe|senha|token|otp|credenciais|dados bancarios|dados do cartao|numero do cartao)\\b");
    private static final Pattern NEGATED_ACTION = Pattern.compile("\\b(?:nao|nunca|jamais|nem)\\s+(?:(?:deve|devera)\\s+)?(?:envie|envia|enviar|partilhe|partilha|partilhar|compartilhe|compartilhar|forneca|fornecer|indique|indicar|introduza|introduzir|digite|informe|comunique|comunicar|transfira|transfere|transferir|pague|pagar|autorize|autorizar|instale|instalar|clique|clicar|divulgue|divulgar)\\b");
    private static final Pattern REMOTE_REQUEST = Pattern.compile("\\b(?:instale|instalar|descarregue|descarregar|permita|permitir|ative|ativar|abra|abrir|partilhe|partilhar|conceda|conceder)\\b[^.!?]{0,45}\\b(?:anydesk|teamviewer|acesso remoto|controlo remoto|ecra)\\b|\\b(?:instale esta app|instalar esta aplicacao|partilhar ecra|partilhe o ecra)\\b");
    private static final Pattern LINK_REQUEST = Pattern.compile("\\b(?:clique|clicar|carregue|acesse|aceda|aceder|abra|abrir|siga|visite|visitar|confirme|confirmar|valide|validar|regularize|regularizar|atualize|atualizar|verifique|verificar)\\b");

    private RiskAnalyzer() {}

    public static Result analyze(String original) { return analyze(null, original); }

    public static Result analyze(Context context, String original) {
        String badDomain = context == null || original == null ? "" : SpamDatabase.get(context).findSpamDomain(original);
        return analyzeWithTrustedSites(original, TrustedSiteStore.all(context), badDomain);
    }

    static Result analyzeWithTrustedSites(String original, Set<String> trustedHosts, String badDomain) {
        if (original == null || original.trim().isEmpty()) return new Result(Level.SAFE,"Sem conteúdo para analisar.");
        String text = normalize(original);
        // Remove only the negated action, not the rest of the message: a later real
        // request or a reported domain must still be detected.
        String actionText = NEGATED_ACTION.matcher(text).replaceAll("aviso preventivo");
        int signals = 0;
        List<String> reasons = new ArrayList<>();
        SiteTrustRules.Scan links = SiteTrustRules.scan(original, trustedHosts);
        boolean link = links.hasUntrustedLinks;
        boolean shortener = SHORTENER.matcher(text).find();
        boolean family = containsAny(text,"sou o teu filho","sou a tua filha","sou teu filho","sou tua filha","ola pai","ola mae");
        boolean changedNumber = containsAny(text,"mudei de numero","perdi o telemovel","parti o telemovel","este e o meu novo numero","tenho um novo numero") || (family && containsAny(text,"novo numero"));
        boolean payment = PAYMENT_REQUEST.matcher(actionText).find();
        boolean credential = CREDENTIAL_REQUEST.matcher(actionText).find();
        boolean remote = REMOTE_REQUEST.matcher(actionText).find();
        boolean suspiciousSituation = containsAny(text,"conta bloqueada","conta suspensa","cartao bloqueado",
                "atividade suspeita","encomenda retida","divida pendente","evite bloqueio","evitar bloqueio",
                "regularize hoje","ultimo aviso","penhora");
        boolean knownEntity = containsAny(text,"banco","financas","autoridade tributaria","seguranca social",
                "ctt","alfandega","portagem","via verde","irs","reembolso","mb way","mbway");
        boolean financialContext = containsAny(text,"pagamento","transferencia","iban","referencia multibanco","reembolso","mb way","mbway");
        boolean linkRequest = link && LINK_REQUEST.matcher(actionText).find();
        boolean urgency = containsAny(actionText,"urgente","imediatamente","ultimo aviso","prazo termina","regularize hoje","agora mesmo");
        boolean promise = containsAny(text,"investimento garantido","lucro garantido","premio inesperado","ganhou um premio","ganhou o sorteio");

        if (changedNumber) { signals += family ? 3 : 2; reasons.add("mudança inesperada de número" + (family ? " com referência familiar" : "")); }
        if (family && payment && !changedNumber) { signals += 2; reasons.add("pedido financeiro com referência familiar"); }
        if (payment) { signals += 2; reasons.add("pedido de pagamento ou transferência"); }
        if (credential) { signals += CREDENTIAL_SHARING.matcher(actionText).find() ? 4 : 3; reasons.add("pedido efetivo de código ou dados sensíveis"); }
        if (suspiciousSituation && (links.hasLinks || payment || credential || urgency)) {
            signals += 2; reasons.add("situação sensível acompanhada de pedido ou ligação");
        }
        if (knownEntity && (payment || credential || (linkRequest && (financialContext || suspiciousSituation)))) {
            signals += 1; reasons.add("pedido associado a uma entidade conhecida");
        }
        if (financialContext && linkRequest && !payment && !credential && !suspiciousSituation) {
            signals += 1; reasons.add("pedido de ação por ligação em contexto financeiro");
        }
        if (urgency && (payment || credential || linkRequest || changedNumber || remote || suspiciousSituation)) {
            signals += 1; reasons.add("pressão para agir rapidamente");
        }
        if (link) { signals += 1; reasons.add("contém ligação externa não confiável"); }
        if (shortener) { signals += 2; reasons.add("usa ligação encurtada que oculta o destino"); }
        if (promise) { signals += 2; reasons.add("promessa financeira ou prémio inesperado"); }
        if (remote) { signals += containsAny(actionText,"anydesk","teamviewer","acesso remoto","controlo remoto","ecra") ? 4 : 3; reasons.add("pedido de instalação ou acesso remoto"); }
        boolean reportedDomain = badDomain != null && !badDomain.isEmpty();
        if (reportedDomain) { signals += 4; reasons.add("domínio reportado pela CallShield: " + badDomain); }

        Level level = signals >= 4 ? Level.SCAM : signals >= 2 ? Level.WARNING : Level.SAFE;
        String reason = level == Level.SAFE
                ? "Não foram encontrados sinais suficientes de burla."
                : "Detetado: " + joinReasons(reasons) + ".";
        if (links.trustedLinkCount > 0) reason += " • Domínio(s) guardado(s): apenas o sinal fraco de ligação foi reduzido.";
        return new Result(level, reason, reportedDomain);
    }

    private static String normalize(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}","")
                .toLowerCase(Locale.ROOT).replaceAll("\\s+"," ").trim();
    }
    private static boolean containsAny(String text, String... needles) {
        for (String n : needles) {
            int from = 0;
            while (from < text.length()) {
                int i = text.indexOf(n, from);
                if (i < 0) break;
                int end = i + n.length();
                if ((i == 0 || !Character.isLetterOrDigit(text.charAt(i - 1)))
                        && (end == text.length() || !Character.isLetterOrDigit(text.charAt(end)))) return true;
                from = i + 1;
            }
        }
        return false;
    }
    private static String joinReasons(List<String> r) {
        if (r.size() == 1) return r.get(0);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < r.size(); i++) {
            if (i > 0) sb.append(i == r.size() - 1 ? " e " : ", ");
            sb.append(r.get(i));
        }
        return sb.toString();
    }
}
