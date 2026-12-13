package com.beerus.localfilter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * منطق نقي لتصفية DNS: تحليل اسم النطاق من طلب DNS، مطابقة القوائم،
 * تحليل ملفات hosts، وبناء رد NXDOMAIN. لا يعتمد على Android ليُختبر محلياً.
 */
public final class DnsLogic {
    private DnsLogic() {}

    /** نتيجة تحليل سؤال DNS واحد. */
    public static final class Question {
        public final String domain;
        public final int qtype;
        public final int qclass;
        /** نهاية قسم السؤال داخل الرسالة (بعد QTYPE وQCLASS). */
        public final int endOffset;
        Question(String d, int t, int c, int e) { domain = d; qtype = t; qclass = c; endOffset = e; }
    }

    /** تطبيع اسم نطاق: حروف صغيرة، من دون نقطة أخيرة أو مسافات. */
    public static String normalize(String domain) {
        if (domain == null) return "";
        String d = domain.trim().toLowerCase(Locale.ROOT);
        while (d.endsWith(".")) d = d.substring(0, d.length() - 1);
        while (d.startsWith(".")) d = d.substring(1);
        return d;
    }

    /** تحقق بسيط وآمن من صلاحية اسم نطاق. */
    public static boolean isValidDomain(String domain) {
        String d = normalize(domain);
        if (d.length() < 3 || d.length() > 253) return false;
        if (!d.contains(".")) return false;
        String[] labels = d.split("\\.");
        for (String label : labels) {
            if (label.length() < 1 || label.length() > 63) return false;
            if (label.startsWith("-") || label.endsWith("-")) return false;
            for (int i = 0; i < label.length(); i++) {
                char ch = label.charAt(i);
                boolean ok = (ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9') || ch == '-';
                if (!ok) return false;
            }
        }
        // آخر جزء يجب أن يحتوي حرفاً واحداً على الأقل (ليس عنوان IP)
        String tld = labels[labels.length - 1];
        boolean hasLetter = false;
        for (int i = 0; i < tld.length(); i++) {
            char ch = tld.charAt(i);
            if (ch >= 'a' && ch <= 'z') { hasLetter = true; break; }
        }
        return hasLetter;
    }

    /**
     * هل يطابق النطاق أي إدخال في المجموعة، هو أو أي نطاق أب له؟
     * مثال: ads.example.com يطابق example.com.
     */
    public static boolean matchesAny(String domain, Set<String> entries) {
        if (entries == null || entries.isEmpty()) return false;
        String d = normalize(domain);
        while (!d.isEmpty()) {
            if (entries.contains(d)) return true;
            int dot = d.indexOf('.');
            if (dot < 0) break;
            d = d.substring(dot + 1);
        }
        return false;
    }

    /** نطاقات محلية لا تُحجب أبداً حتى لا تنكسر الشبكة المنزلية. */
    private static final Set<String> NEVER_BLOCK = new HashSet<>();
    static {
        NEVER_BLOCK.add("local");
        NEVER_BLOCK.add("lan");
        NEVER_BLOCK.add("home");
        NEVER_BLOCK.add("home.arpa");
        NEVER_BLOCK.add("fritz.box");
        NEVER_BLOCK.add("localhost");
        NEVER_BLOCK.add("internal");
        NEVER_BLOCK.add("intranet");
    }

    /**
     * قرار الحجب: استثناء المستخدم يتغلب دائماً، ثم الحجب اليدوي،
     * ثم استثناءات قوائم التصفية نفسها، ثم قوائم الحجب.
     */
    public static boolean isBlocked(String domain, Set<String> blocklist,
                                    Set<String> manualBlock, Set<String> allowlist) {
        return isBlocked(domain, blocklist, manualBlock, allowlist, null);
    }

    public static boolean isBlocked(String domain, Set<String> blocklist,
                                    Set<String> manualBlock, Set<String> allowlist,
                                    Set<String> listExceptions) {
        String d = normalize(domain);
        if (d.isEmpty()) return false;
        if (matchesAny(d, NEVER_BLOCK)) return false;
        if (matchesAny(d, allowlist)) return false;
        if (matchesAny(d, manualBlock)) return true;
        if (matchesAny(d, listExceptions)) return false;
        return matchesAny(d, blocklist);
    }

    // ---------- أوضاع التصفية الثلاثة (v3) ----------

    /** الوضع العادي: قوائم الحجب كما في v2. */
    public static final int MODE_NORMAL = 0;
    /** وضع التعلم: يسمح كالعادي ويجمع النطاقات المستعملة فعلاً. */
    public static final int MODE_LEARN = 1;
    /** الوضع الصارم: منع افتراضي، لا يمر إلا المسموح صراحة. */
    public static final int MODE_STRICT = 2;

    public static String modeNameAr(int mode) {
        if (mode == MODE_LEARN) return "وضع التعلم";
        if (mode == MODE_STRICT) return "الوضع الصارم";
        return "الوضع العادي";
    }

    /** سبب قرار التصفية، يُحفظ في السجل ليعرف مو لماذا حُجب أو سُمح. */
    public enum Decision {
        ALLOW,            // مسموح
        BLOCK_LIST,       // محجوب بقوائم الإعلانات أو الحجب اليدوي
        BLOCK_STRICT,     // محجوب في الصارم لأنه غير مسموح صراحة
        LEARN_ALLOW,      // مسموح أثناء التعلم وجُمع للمراجعة
        LEARN_BLOCK       // محجوب بقوائم الإعلانات أثناء التعلم
    }

    public static boolean isBlockDecision(Decision d) {
        return d == Decision.BLOCK_LIST || d == Decision.BLOCK_STRICT
                || d == Decision.LEARN_BLOCK;
    }

    /**
     * مطابقة قائمة سماح الوضع الصارم: إدخال بصيغة =domain يعني النطاق
     * نفسه فقط، وإدخال domain وحده يعني النطاق وكل فروعه.
     */
    public static boolean matchesStrictAllow(String domain, Set<String> strictAllow) {
        if (strictAllow == null || strictAllow.isEmpty()) return false;
        String d = normalize(domain);
        if (strictAllow.contains("=" + d)) return true;
        return matchesAny(d, strictAllow);
    }

    /** هل النطاق من الاستثناءات الأساسية الحذرة التي تمر حتى في الصارم؟ */
    public static boolean isEssential(String domain, Set<String> essentialAllow) {
        String d = normalize(domain);
        return matchesAny(d, NEVER_BLOCK) || matchesAny(d, essentialAllow);
    }

    /**
     * قرار التصفية بحسب الوضع.
     *
     * العادي والتعلم: كقرار v2 تماماً (استثناء المستخدم، ثم الحجب
     * اليدوي، ثم استثناءات القوائم، ثم قوائم الحجب)، والتعلم يميّز
     * النتيجة فقط ليجمع المسموح.
     *
     * الصارم: منع افتراضي. يمر فقط: المحلي والأساسي الحذر، وسماح
     * الصارم الصريح من المستخدم (يتغلب على القوائم لأنه قراره بعد
     * رؤية السجل)، واستثناءات المستخدم، والنطاقات المعتمدة من التعلم
     * بشرط ألا تكون في قوائم الحجب. الحجب اليدوي يحجب دائماً.
     * كل ما عدا ذلك محجوب حتى لو لم يكن في أي قائمة إعلانات،
     * ولهذا تُحجب شبكات إعلانات جديدة لم تصل القوائم بعد.
     */
    public static Decision decide(int mode, String domain, Set<String> blocklist,
                                  Set<String> manualBlock, Set<String> allowlist,
                                  Set<String> listExceptions, Set<String> essentialAllow,
                                  Set<String> strictAllow, Set<String> learnedAllow) {
        String d = normalize(domain);
        if (d.isEmpty()) return Decision.ALLOW;
        if (mode == MODE_STRICT) {
            if (isEssential(d, essentialAllow)) return Decision.ALLOW;
            if (matchesAny(d, manualBlock)) return Decision.BLOCK_LIST;
            if (matchesStrictAllow(d, strictAllow)) return Decision.ALLOW;
            if (matchesAny(d, allowlist)) return Decision.ALLOW;
            if (matchesAny(d, learnedAllow)
                    && !matchesAny(d, blocklist)) return Decision.ALLOW;
            if (matchesAny(d, blocklist)) return Decision.BLOCK_LIST;
            return Decision.BLOCK_STRICT;
        }
        boolean blocked = isBlocked(d, blocklist, manualBlock, allowlist, listExceptions);
        if (mode == MODE_LEARN) {
            return blocked ? Decision.LEARN_BLOCK : Decision.LEARN_ALLOW;
        }
        return blocked ? Decision.BLOCK_LIST : Decision.ALLOW;
    }

    /**
     * النطاق الأساسي التقريبي: آخر جزأين، أو ثلاثة لصيغ مثل co.uk.
     * يستعمل لخيار «السماح بالنطاق الأساسي وكل فروعه» من السجل.
     */
    public static String baseDomain(String domain) {
        String d = normalize(domain);
        String[] labels = d.split("\\.");
        if (labels.length <= 2) return d;
        String second = labels[labels.length - 2];
        String tld = labels[labels.length - 1];
        boolean twoPartSuffix = tld.length() == 2 && (second.equals("co")
                || second.equals("com") || second.equals("org") || second.equals("net")
                || second.equals("ac") || second.equals("gov") || second.equals("edu"));
        int take = twoPartSuffix ? 3 : 2;
        StringBuilder sb = new StringBuilder();
        for (int i = labels.length - take; i < labels.length; i++) {
            if (sb.length() > 0) sb.append('.');
            sb.append(labels[i]);
        }
        return sb.toString();
    }

    /**
     * نطاقات التعلم القابلة للاعتماد: المسموحة المستعملة فعلاً،
     * بعد استبعاد ما في قوائم الحجب أو الحجب اليدوي أو الأساسي
     * (الأساسي يمر أصلاً فلا حاجة لاعتماده). مرتبة أبجدياً للمراجعة.
     */
    public static List<String> approvableLearned(Set<String> candidates,
                                                 Set<String> blocklist,
                                                 Set<String> manualBlock,
                                                 Set<String> essentialAllow) {
        List<String> out = new ArrayList<>();
        if (candidates == null) return out;
        for (String raw : candidates) {
            String d = normalize(raw);
            if (!isValidDomain(d)) continue;
            if (isEssential(d, essentialAllow)) continue;
            if (matchesAny(d, manualBlock)) continue;
            if (matchesAny(d, blocklist)) continue;
            out.add(d);
        }
        out.sort(String::compareTo);
        return out;
    }

    /** تحليل أسطر قائمة سماح الصارم مع حفظ علامة = للنطاق نفسه فقط. */
    public static Set<String> parseStrictAllowLines(String text) {
        Set<String> out = new HashSet<>();
        if (text == null) return out;
        for (String raw : text.split("\r?\n")) {
            String line = raw.trim();
            boolean exact = line.startsWith("=");
            String d = normalize(exact ? line.substring(1) : line);
            if (isValidDomain(d)) out.add(exact ? "=" + d : d);
        }
        return out;
    }

    /**
     * تحليل أول سؤال في رسالة DNS. يعيد null عند أي خلل،
     * وعندها يمرَّر الطلب كما هو حتى لا ينكسر الإنترنت.
     */
    public static Question parseQuestion(byte[] msg, int length) {
        try {
            if (msg == null || length < 12 || length > msg.length) return null;
            int flags = u16(msg, 2);
            if ((flags & 0x8000) != 0) return null; // هذا رد وليس طلباً
            int qdcount = u16(msg, 4);
            if (qdcount < 1) return null;
            StringBuilder name = new StringBuilder();
            int pos = 12;
            int jumps = 0;
            while (true) {
                if (pos >= length) return null;
                int len = msg[pos] & 0xFF;
                if (len == 0) { pos++; break; }
                if ((len & 0xC0) == 0xC0) {
                    // مؤشر ضغط: غير متوقع في السؤال، لكن نتعامل معه بأمان
                    if (pos + 1 >= length) return null;
                    int ptr = ((len & 0x3F) << 8) | (msg[pos + 1] & 0xFF);
                    if (ptr >= length || ++jumps > 5) return null;
                    pos = ptr;
                    continue;
                }
                if ((len & 0xC0) != 0) return null;
                if (pos + 1 + len > length) return null;
                if (name.length() > 0) name.append('.');
                for (int i = 0; i < len; i++) {
                    name.append((char) (msg[pos + 1 + i] & 0xFF));
                }
                pos += 1 + len;
                if (name.length() > 253) return null;
            }
            if (pos + 4 > length) return null;
            int qtype = u16(msg, pos);
            int qclass = u16(msg, pos + 2);
            String domain = normalize(name.toString());
            if (domain.isEmpty()) return null;
            return new Question(domain, qtype, qclass, pos + 4);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * بناء رد NXDOMAIN لطلب DNS: النطاق «غير موجود»،
     * فيتوقف التطبيق عن الاتصال بخادم الإعلان من دون كسر بقية الاتصال.
     */
    public static byte[] buildNxDomainResponse(byte[] query, int length, Question q) {
        int respLen = q.endOffset;
        byte[] resp = new byte[respLen];
        System.arraycopy(query, 0, resp, 0, respLen);
        int flags = u16(query, 2);
        int respFlags = 0x8000            // QR: رد
                | (flags & 0x7800)        // opcode كما هو
                | 0x0400                  // AA
                | (flags & 0x0100)        // RD كما في الطلب
                | 0x0080                  // RA: التكرار متاح
                | 3;                      // RCODE = NXDOMAIN
        resp[2] = (byte) (respFlags >> 8);
        resp[3] = (byte) respFlags;
        put16(resp, 4, 1);   // QDCOUNT
        put16(resp, 6, 0);   // ANCOUNT
        put16(resp, 8, 0);   // NSCOUNT
        put16(resp, 10, 0);  // ARCOUNT
        return resp;
    }

    /**
     * تحليل نص ملف hosts أو قائمة نطاقات سطراً سطراً.
     * يقبل صيغ: «0.0.0.0 domain» و«127.0.0.1 domain» و«domain» وحده،
     * ويتجاهل التعليقات والأسطر غير الصالحة.
     */
    public static Set<String> parseHosts(String text) {
        return parseFilterList(text).blocked;
    }

    /** نتيجة تحليل قائمة تصفية: نطاقات حجب واستثناءات صريحة داخل القائمة. */
    public static final class ParsedList {
        public final Set<String> blocked = new HashSet<>();
        public final Set<String> exceptions = new HashSet<>();
    }

    /**
     * تحليل آمن لقوائم hosts وقواعد adblock البسيطة فقط.
     * يقبل ||domain^ و@@||domain^ وصيغ hosts والنطاق وحده،
     * ويتجاهل القواعد المعقدة والمسارات والwildcards والتعبيرات النمطية
     * بدل تنفيذها أو تخمين معناها.
     */
    public static ParsedList parseFilterList(String text) {
        ParsedList out = new ParsedList();
        if (text == null) return out;
        for (String raw : text.split("\r?\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("!") || line.startsWith("[")
                    || line.startsWith("#") || line.contains("##")
                    || line.contains("#@#") || line.contains("#?#")) continue;
            boolean exception = false;
            String candidate = null;
            if (line.startsWith("@@||")) {
                exception = true;
                candidate = simpleAdblockDomain(line.substring(4));
            } else if (line.startsWith("||")) {
                candidate = simpleAdblockDomain(line.substring(2));
            } else {
                int hash = line.indexOf('#');
                if (hash >= 0) line = line.substring(0, hash).trim();
                if (line.isEmpty()) continue;
                String[] parts = line.split("\\s+");
                if (parts.length == 1) candidate = parts[0];
                else if (isIpLiteral(parts[0])) candidate = parts[1];
            }
            if (candidate == null) continue;
            String d = normalize(candidate);
            if (d.equals("localhost") || d.equals("broadcasthost")) continue;
            if (!isValidDomain(d)) continue;
            if (exception) out.exceptions.add(d);
            else out.blocked.add(d);
        }
        // الاستثناء الصريح داخل القائمة يلغي الحجب المطابق تماماً
        out.blocked.removeAll(out.exceptions);
        return out;
    }

    /** يستخرج النطاق من قاعدة بسيطة domain^ أو domain^$modifier فقط. */
    private static String simpleAdblockDomain(String rest) {
        int caret = rest.indexOf('^');
        if (caret < 0) return null;
        String domain = rest.substring(0, caret);
        String tail = rest.substring(caret + 1);
        if (!tail.isEmpty() && !tail.startsWith("$")) return null;
        if (domain.contains("*") || domain.contains("/") || domain.contains(":")
                || domain.contains("?") || domain.contains("#")) return null;
        return domain;
    }

    /** دمج نتائج قوائم متعددة مع إزالة التكرار وتغليب الاستثناءات. */
    public static ParsedList mergeParsedLists(Iterable<ParsedList> lists) {
        ParsedList out = new ParsedList();
        if (lists == null) return out;
        for (ParsedList list : lists) {
            if (list == null) continue;
            out.blocked.addAll(list.blocked);
            out.exceptions.addAll(list.exceptions);
        }
        out.blocked.removeAll(out.exceptions);
        return out;
    }

    /** هل النص عنوان IP حرفي (IPv4 أو IPv6)؟ يستعمل أيضاً للتحقق من خادم DNS العلوي. */
    public static boolean isIpLiteral(String s) {
        if (s == null) return false;
        String t = s.trim();
        if (t.contains(":")) {
            // IPv6: أحرف سداسية ونقطتان رأسيتان فقط، ونقطتان على الأقل
            if (t.length() < 2 || t.length() > 45) return false;
            int colons = 0;
            for (int i = 0; i < t.length(); i++) {
                char ch = t.charAt(i);
                if (ch == ':') colons++;
                else if (!((ch >= '0' && ch <= '9') || (ch >= 'a' && ch <= 'f') || (ch >= 'A' && ch <= 'F') || ch == '.')) return false;
            }
            return colons >= 2;
        }
        String[] parts = t.split("\\.");
        if (parts.length != 4) return false;
        for (String p : parts) {
            if (p.isEmpty() || p.length() > 3) return false;
            int v = 0;
            for (int i = 0; i < p.length(); i++) {
                char ch = p.charAt(i);
                if (ch < '0' || ch > '9') return false;
                v = v * 10 + (ch - '0');
            }
            if (v > 255) return false;
        }
        return true;
    }

    /** تحويل قائمة نصية مفصولة بأسطر إلى مجموعة نطاقات صالحة. */
    public static Set<String> parseDomainLines(String text) {
        Set<String> out = new HashSet<>();
        if (text == null) return out;
        for (String raw : text.split("\r?\n")) {
            String d = normalize(raw);
            if (isValidDomain(d)) out.add(d);
        }
        return out;
    }

    /**
     * تحليل فهرس روابط قوائم مثل Firebog ticked: سطر لكل رابط HTTPS،
     * مع إزالة التكرار وحد أقصى، وتجاهل أي رابط غير مشفر أو غريب.
     */
    public static List<String> parseUrlIndex(String text, int maxUrls) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        Set<String> seen = new HashSet<>();
        for (String raw : text.split("\r?\n")) {
            String url = raw.trim();
            if (!url.startsWith("https://") || url.length() > 500
                    || url.contains(" ") || url.contains("\t")) continue;
            if (seen.add(url)) out.add(url);
            if (out.size() >= maxUrls) break;
        }
        return out;
    }

    /** ترتيب مجموعة نطاقات أبجدياً لعرضها. */
    public static List<String> sorted(Set<String> set) {
        List<String> list = new ArrayList<>(set);
        list.sort(String::compareTo);
        return list;
    }

    static int u16(byte[] b, int off) {
        return ((b[off] & 0xFF) << 8) | (b[off + 1] & 0xFF);
    }

    static void put16(byte[] b, int off, int v) {
        b[off] = (byte) (v >> 8);
        b[off + 1] = (byte) v;
    }
}
