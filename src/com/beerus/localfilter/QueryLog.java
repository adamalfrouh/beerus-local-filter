package com.beerus.localfilter;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * سجل تشخيص محلي لطلبات DNS: الوقت، محجوب/مسموح، واسم النطاق فقط.
 * لا يغادر الهاتف إلا إذا نسخه المستخدم أو شاركه بنفسه.
 */
public final class QueryLog {
    private QueryLog() {}

    public static final int MAX_ENTRIES = 200;

    public static final class Entry {
        public final long timeMillis;
        public final boolean blocked;
        public final String domain;
        /** سبب القرار: A مسموح، B قائمة إعلانات، S الوضع الصارم، L تعلم مسموح، b تعلم محجوب. */
        public final String reason;

        public Entry(long timeMillis, boolean blocked, String domain) {
            this(timeMillis, blocked, domain, blocked ? "B" : "A");
        }

        public Entry(long timeMillis, boolean blocked, String domain, String reason) {
            this.timeMillis = timeMillis;
            this.blocked = blocked;
            this.domain = DnsLogic.normalize(domain);
            this.reason = reason == null || reason.isEmpty()
                    ? (blocked ? "B" : "A") : reason;
        }

        public static Entry fromDecision(long timeMillis, DnsLogic.Decision decision,
                                         String domain) {
            String reason;
            switch (decision) {
                case BLOCK_STRICT: reason = "S"; break;
                case LEARN_ALLOW: reason = "L"; break;
                case LEARN_BLOCK: reason = "b"; break;
                case BLOCK_LIST: reason = "B"; break;
                default: reason = "A";
            }
            return new Entry(timeMillis, DnsLogic.isBlockDecision(decision), domain, reason);
        }

        public String reasonAr() {
            switch (reason) {
                case "S": return "محجوب (الوضع الصارم: غير مسموح)";
                case "B": return "محجوب (قائمة إعلانات)";
                case "b": return "محجوب (قائمة إعلانات أثناء التعلم)";
                case "L": return "مسموح (تعلم)";
                default: return "مسموح";
            }
        }

        public String serialize() {
            return timeMillis + "\t" + (blocked ? "B" : "A") + "\t" + domain
                    + "\t" + reason;
        }

        public String display() {
            String time = new SimpleDateFormat("HH:mm:ss", Locale.ROOT)
                    .format(new Date(timeMillis));
            return time + "  " + (blocked ? "⛔ " : "✓ ") + reasonAr() + "  " + domain;
        }
    }

    /**
     * مجموعة إدخالات متطابقة في النطاق والحالة والسبب، تُعرض مرة واحدة
     * مع عدّاد تكرار وآخر وقت، بدل بطاقات مكررة تملأ الشاشة.
     */
    public static final class Group {
        public final String domain;
        public final boolean blocked;
        public final String reason;
        public final int count;
        public final long latestTimeMillis;

        Group(Entry first, int count, long latestTimeMillis) {
            this.domain = first.domain;
            this.blocked = first.blocked;
            this.reason = first.reason;
            this.count = count;
            this.latestTimeMillis = latestTimeMillis;
        }

        public String reasonAr() {
            return new Entry(latestTimeMillis, blocked, domain, reason).reasonAr();
        }

        /** سبب قصير لسطر واحد في بطاقة السجل المضغوطة. */
        public String reasonShortAr() {
            switch (reason) {
                case "S": return "محجوب • صارم";
                case "B": return "محجوب • قائمة";
                case "b": return "محجوب • تعلم";
                case "L": return "مسموح • تعلم";
                default: return "مسموح";
            }
        }

        public String countLabel() {
            return "×" + count;
        }

        public String display() {
            String time = new SimpleDateFormat("HH:mm:ss", Locale.ROOT)
                    .format(new Date(latestTimeMillis));
            return time + "  " + (blocked ? "⛔ " : "✓ ") + reasonAr()
                    + "  " + countLabel() + "  " + domain;
        }
    }

    /**
     * تجميع الإدخالات المتطابقة (نطاق + حالة + سبب) في مجموعة واحدة بعدّاد
     * وآخر وقت، مرتبة بالأحدث أولاً. البحث والمرشحات تُطبَّق قبل التجميع
     * فيبقى عدّاد المجموعة مطابقاً لما يراه المستخدم.
     */
    public static List<Group> group(List<Entry> entries) {
        Map<String, Entry> firstByKey = new LinkedHashMap<>();
        Map<String, int[]> countByKey = new LinkedHashMap<>();
        Map<String, Long> latestByKey = new LinkedHashMap<>();
        if (entries != null) {
            for (Entry e : entries) {
                if (e == null || !DnsLogic.isValidDomain(e.domain)) continue;
                String key = e.domain + "\t" + (e.blocked ? "B" : "A") + "\t" + e.reason;
                if (!firstByKey.containsKey(key)) {
                    firstByKey.put(key, e);
                    countByKey.put(key, new int[]{0});
                    latestByKey.put(key, e.timeMillis);
                }
                countByKey.get(key)[0]++;
                if (e.timeMillis > latestByKey.get(key)) {
                    latestByKey.put(key, e.timeMillis);
                }
            }
        }
        List<Group> out = new ArrayList<>();
        for (Map.Entry<String, Entry> kv : firstByKey.entrySet()) {
            out.add(new Group(kv.getValue(), countByKey.get(kv.getKey())[0],
                    latestByKey.get(kv.getKey())));
        }
        // الأحدث أولاً بحسب آخر وقت في المجموعة، مع ثبات ترتيب المتساوية
        Collections.sort(out, (a, b) -> Long.compare(b.latestTimeMillis, a.latestTimeMillis));
        return out;
    }

    /** إضافة إدخال في المقدمة مع حد أقصى، وإرجاع القائمة الجديدة. */
    public static List<Entry> add(List<Entry> entries, Entry entry) {
        List<Entry> out = new ArrayList<>();
        if (entry != null && DnsLogic.isValidDomain(entry.domain)) out.add(entry);
        if (entries != null) {
            for (Entry e : entries) {
                if (out.size() >= MAX_ENTRIES) break;
                if (e != null && DnsLogic.isValidDomain(e.domain)) out.add(e);
            }
        }
        return out;
    }

    public static String serialize(List<Entry> entries) {
        StringBuilder sb = new StringBuilder();
        if (entries != null) {
            for (Entry e : entries) {
                if (e != null) sb.append(e.serialize()).append('\n');
            }
        }
        return sb.toString();
    }

    /** تحليل السجل المحفوظ، مع تجاهل الأسطر التالفة. */
    public static List<Entry> parse(String text) {
        List<Entry> out = new ArrayList<>();
        if (text == null) return out;
        for (String raw : text.split("\\r?\\n")) {
            String[] parts = raw.trim().split("\\t");
            if (parts.length != 3 && parts.length != 4) continue;
            try {
                long time = Long.parseLong(parts[0]);
                boolean blocked;
                if (parts[1].equals("B")) blocked = true;
                else if (parts[1].equals("A")) blocked = false;
                else continue;
                String domain = DnsLogic.normalize(parts[2]);
                if (!DnsLogic.isValidDomain(domain)) continue;
                String reason = parts.length == 4 ? parts[3] : (blocked ? "B" : "A");
                out.add(new Entry(time, blocked, domain, reason));
                if (out.size() >= MAX_ENTRIES) break;
            } catch (NumberFormatException ignored) {
                // سطر تالف يُتجاهل
            }
        }
        return out;
    }

    /** بحث بسيط في النطاقات، من دون حساسية لحالة الأحرف. */
    public static List<Entry> search(List<Entry> entries, String query) {
        List<Entry> out = new ArrayList<>();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (entries == null) return out;
        for (Entry e : entries) {
            if (q.isEmpty() || e.domain.contains(q)
                    || (q.equals("محجوب") && e.blocked)
                    || (q.equals("مسموح") && !e.blocked)
                    || ((q.equals("صارم") || q.equals("الصارم")) && e.reason.equals("S"))
                    || ((q.equals("تعلم") || q.equals("التعلم"))
                            && (e.reason.equals("L") || e.reason.equals("b")))) {
                out.add(e);
            }
        }
        return out;
    }

    /**
     * نص جاهز للنسخ أو المشاركة لتشخيص إعلانات تطبيق معين.
     * مجمّع كالعرض تماماً: كل نطاق وحالة وسبب مرة واحدة مع عدّاد التكرار
     * وآخر وقت، فلا يغرق النص بمكررات الثانية نفسها.
     */
    public static String shareText(List<Entry> entries) {
        StringBuilder sb = new StringBuilder();
        sb.append("سجل مصفاة بيروس المحلية\n");
        sb.append("آخر وقت  الحالة  التكرار  النطاق\n");
        List<Group> groups = group(entries);
        if (groups.isEmpty()) {
            sb.append("لا توجد طلبات مسجلة بعد.\n");
            return sb.toString();
        }
        for (Group g : groups) sb.append(g.display()).append('\n');
        return sb.toString();
    }
}
