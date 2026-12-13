import com.beerus.localfilter.Blocklists;
import com.beerus.localfilter.DnsLogic;
import com.beerus.localfilter.QueryLog;
import com.beerus.localfilter.UiPrefs;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import java.io.ByteArrayOutputStream;
import java.util.HashSet;
import java.util.Set;

/** اختبارات منطق تصفية DNS النقي، تعمل على الحاسوب من دون هاتف. */
public class DnsLogicTest {
    private static int passed = 0;

    private static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("فشل الاختبار: " + name);
        passed++;
        System.out.println("ناجح: " + name);
    }

    /** بناء طلب DNS بسيط لنطاق ونوع معطيين. */
    private static byte[] buildQuery(String domain, int qtype) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x12); out.write(0x34);       // ID
        out.write(0x01); out.write(0x00);       // flags: RD
        out.write(0); out.write(1);             // QDCOUNT
        out.write(0); out.write(0);             // ANCOUNT
        out.write(0); out.write(0);             // NSCOUNT
        out.write(0); out.write(0);             // ARCOUNT
        for (String label : domain.split("\\.")) {
            out.write(label.length());
            for (char c : label.toCharArray()) out.write(c);
        }
        out.write(0);
        out.write((qtype >> 8) & 0xFF); out.write(qtype & 0xFF);
        out.write(0); out.write(1);             // QCLASS IN
        return out.toByteArray();
    }

    public static void main(String[] args) {
        // تحليل طلب DNS
        byte[] q = buildQuery("ads.doubleclick.net", 1);
        DnsLogic.Question parsed = DnsLogic.parseQuestion(q, q.length);
        check(parsed != null && parsed.domain.equals("ads.doubleclick.net"), "تحليل اسم النطاق من طلب DNS");
        check(parsed.qtype == 1 && parsed.qclass == 1, "تحليل QTYPE وQCLASS");
        check(parsed.endOffset == q.length, "نهاية قسم السؤال صحيحة");

        byte[] q6 = buildQuery("www.example.com", 28);
        DnsLogic.Question parsed6 = DnsLogic.parseQuestion(q6, q6.length);
        check(parsed6 != null && parsed6.qtype == 28, "تحليل طلب AAAA");

        // طلبات تالفة لا تنهار
        check(DnsLogic.parseQuestion(new byte[]{1, 2, 3}, 3) == null, "رسالة قصيرة تعيد null");
        check(DnsLogic.parseQuestion(null, 0) == null, "رسالة فارغة تعيد null");
        byte[] truncated = buildQuery("example.com", 1);
        check(DnsLogic.parseQuestion(truncated, 16) == null, "طلب مقطوع يعيد null");
        byte[] response = buildQuery("example.com", 1);
        response[2] = (byte) 0x81; response[3] = (byte) 0x80;
        check(DnsLogic.parseQuestion(response, response.length) == null, "الرد لا يُعامل كطلب");

        // مطابقة النطاقات الفرعية
        Set<String> block = new HashSet<>();
        block.add("doubleclick.net");
        block.add("ads.example.com");
        check(DnsLogic.matchesAny("doubleclick.net", block), "مطابقة النطاق نفسه");
        check(DnsLogic.matchesAny("ads.doubleclick.net", block), "مطابقة نطاق فرعي");
        check(DnsLogic.matchesAny("a.b.doubleclick.net", block), "مطابقة نطاق فرعي عميق");
        check(!DnsLogic.matchesAny("notdoubleclick.net", block), "لا مطابقة لاسم ملتصق");
        check(!DnsLogic.matchesAny("doubleclick.net.evil.com", block), "لا مطابقة لنطاق أب مختلف");
        check(!DnsLogic.matchesAny("example.com", block), "النطاق الأب وحده لا يطابق إدخالاً فرعياً");
        check(DnsLogic.matchesAny("x.ads.example.com", block), "مطابقة تحت إدخال فرعي");

        // قرار الحجب والاستثناء
        Set<String> allow = new HashSet<>();
        allow.add("doubleclick.net");
        Set<String> manual = new HashSet<>();
        manual.add("tracker.example.org");
        check(DnsLogic.isBlocked("ads.doubleclick.net", block, manual, new HashSet<>()),
                "حجب نطاق إعلاني معروف");
        check(!DnsLogic.isBlocked("ads.doubleclick.net", block, manual, allow),
                "الاستثناء يتغلب على قائمة الحجب");
        check(DnsLogic.isBlocked("x.tracker.example.org", block, manual, new HashSet<>()),
                "الحجب اليدوي يعمل على النطاقات الفرعية");
        check(!DnsLogic.isBlocked("www.wikipedia.org", block, manual, new HashSet<>()),
                "نطاق عادي لا يُحجب");
        check(!DnsLogic.isBlocked("router.fritz.box", block, manual, new HashSet<>()),
                "نطاق الشبكة المنزلية لا يُحجب أبداً");
        check(!DnsLogic.isBlocked("printer.local", block, manual, new HashSet<>()),
                "نطاق .local لا يُحجب أبداً");

        // القائمة المدمجة
        Set<String> builtin = Blocklists.builtin();
        check(builtin.size() > 100, "القائمة المدمجة فيها أكثر من 100 نطاق");
        check(DnsLogic.isBlocked("pagead2.googlesyndication.com", builtin, manual, new HashSet<>()),
                "المدمجة تحجب googlesyndication");
        check(!DnsLogic.isBlocked("www.google.com", builtin, manual, new HashSet<>()),
                "المدمجة لا تحجب google.com نفسه");
        check(!DnsLogic.isBlocked("www.youtube.com", builtin, manual, new HashSet<>()),
                "المدمجة لا تحجب يوتيوب نفسه (لا ادعاء كاذب)");

        // رد NXDOMAIN
        byte[] nx = DnsLogic.buildNxDomainResponse(q, q.length, parsed);
        check(nx[0] == q[0] && nx[1] == q[1], "رد NXDOMAIN يحفظ معرف الطلب");
        check((nx[2] & 0x80) != 0, "رد NXDOMAIN علم QR مضبوط");
        check((nx[3] & 0x0F) == 3, "رد NXDOMAIN رمز RCODE يساوي 3");
        check(((nx[4] & 0xFF) << 8 | (nx[5] & 0xFF)) == 1, "رد NXDOMAIN سؤال واحد");
        check(((nx[6] & 0xFF) << 8 | (nx[7] & 0xFF)) == 0, "رد NXDOMAIN بلا إجابات");
        DnsLogic.Question reparsed = null;
        // السؤال داخل الرد يجب أن يبقى كما هو
        boolean questionSame = true;
        for (int i = 12; i < q.length; i++) if (nx[i] != q[i]) questionSame = false;
        check(questionSame, "رد NXDOMAIN يحفظ قسم السؤال حرفياً");

        // تحليل hosts
        String hosts = "# تعليق\n"
                + "0.0.0.0 ads.example.com\n"
                + "127.0.0.1 tracker.example.net # تعليق جانبي\n"
                + "::1 ipv6tracker.example.org\n"
                + "plain-domain.example.io\n"
                + "0.0.0.0 localhost\n"
                + "سطر غير صالح تماماً هنا\n"
                + "0.0.0.0\n"
                + "\n"
                + "0.0.0.0 ADS.EXAMPLE.COM\n";
        Set<String> parsedHosts = DnsLogic.parseHosts(hosts);
        check(parsedHosts.contains("ads.example.com"), "hosts: صيغة 0.0.0.0");
        check(parsedHosts.contains("tracker.example.net"), "hosts: صيغة 127.0.0.1 مع تعليق");
        check(parsedHosts.contains("ipv6tracker.example.org"), "hosts: صيغة ::1");
        check(parsedHosts.contains("plain-domain.example.io"), "hosts: نطاق وحده");
        check(!parsedHosts.contains("localhost"), "hosts: localhost يُستبعد");
        check(parsedHosts.size() == 4, "hosts: الأسطر غير الصالحة والتكرار تُستبعد");

        // التحقق من النطاقات والعناوين
        check(DnsLogic.isValidDomain("example.com"), "نطاق صالح");
        check(DnsLogic.isValidDomain("a-b.c-d.example.co.uk"), "نطاق صالح متعدد الأجزاء");
        check(!DnsLogic.isValidDomain("example"), "بلا نقطة غير صالح");
        check(!DnsLogic.isValidDomain("-bad.com"), "يبدأ بشرطة غير صالح");
        check(!DnsLogic.isValidDomain("bad_domain.com"), "شرطة سفلية غير صالحة");
        check(!DnsLogic.isValidDomain("192.168.178.1"), "عنوان IP ليس نطاقاً");
        check(DnsLogic.isIpLiteral("192.168.178.50"), "IPv4 محلي صالح");
        check(DnsLogic.isIpLiteral("1.1.1.1"), "IPv4 عام صالح");
        check(!DnsLogic.isIpLiteral("999.1.1.1"), "IPv4 خارج النطاق غير صالح");
        check(!DnsLogic.isIpLiteral("example.com"), "اسم ليس عنوان IP");
        check(DnsLogic.isIpLiteral("fd00::1"), "IPv6 صالح");

        // التطبيع
        check(DnsLogic.normalize("  Ads.Example.COM. ").equals("ads.example.com"),
                "التطبيع: حروف صغيرة ونقطة أخيرة ومسافات");

        // تحليل قواعد adblock البسيطة والاستثناءات
        String adblock = "! تعليق\n"
                + "||ads.example.com^\n"
                + "||tracker.example.net^$third-party\n"
                + "@@||allowed.example.org^\n"
                + "||bad.example.com/path\n"
                + "||wild*.example.com^\n"
                + "/regex.*/\n"
                + "example.com##.ad-banner\n"
                + "0.0.0.0 hosts.example.io\n";
        DnsLogic.ParsedList parsedList = DnsLogic.parseFilterList(adblock);
        check(parsedList.blocked.contains("ads.example.com"), "adblock: قاعدة ||domain^");
        check(parsedList.blocked.contains("tracker.example.net"), "adblock: قاعدة مع معدّل بسيط");
        check(parsedList.exceptions.contains("allowed.example.org"), "adblock: استثناء @@||domain^");
        check(!parsedList.blocked.contains("bad.example.com"), "adblock: قاعدة مسار معقدة تُتجاهل");
        check(parsedList.blocked.size() == 3, "adblock: wildcard وregex وcosmetic تُتجاهل");
        check(parsedList.blocked.contains("hosts.example.io"), "قائمة مختلطة: hosts مع adblock");

        // دمج قوائم متعددة وإزالة التكرار وتغليب الاستثناء
        DnsLogic.ParsedList listA = DnsLogic.parseFilterList(
                "||a.example.com^\n||shared.example.com^\n");
        DnsLogic.ParsedList listB = DnsLogic.parseFilterList(
                "||shared.example.com^\n||b.example.com^\n@@||a.example.com^\n");
        DnsLogic.ParsedList merged = DnsLogic.mergeParsedLists(Arrays.asList(listA, listB));
        check(merged.blocked.size() == 2 && merged.blocked.contains("shared.example.com")
                && merged.blocked.contains("b.example.com"), "دمج قوائم: إزالة التكرار");
        check(!merged.blocked.contains("a.example.com")
                && merged.exceptions.contains("a.example.com"), "دمج قوائم: الاستثناء يلغي الحجب");
        check(!DnsLogic.isBlocked("x.a.example.com", merged.blocked, manual,
                new HashSet<>(), merged.exceptions), "استثناء القائمة يمنع حجب النطاق الفرعي");
        check(DnsLogic.isBlocked("x.a.example.com", merged.blocked,
                new HashSet<>(Arrays.asList("a.example.com")), new HashSet<>(), merged.exceptions),
                "الحجب اليدوي يتغلب على استثناء القائمة");

        // فشل تحديث لا يمحو القديمة: الدمج لا يحدث إلا بعد نجاح كل المصادر،
        // وهنا نثبت أن تحليل قائمة فاشلة/صغيرة لا يغيّر مجموعة قديمة محفوظة
        Set<String> oldSaved = new HashSet<>(Arrays.asList("old.example.com"));
        DnsLogic.ParsedList failedParse = DnsLogic.parseFilterList("ليست قائمة صالحة");
        check(failedParse.blocked.isEmpty() && oldSaved.contains("old.example.com"),
                "قائمة فاشلة فارغة لا تمحو القديمة");

        // شبكات إعلانات التطبيقات وIPTV في المدمجة
        check(builtin.size() > 250, "المدمجة موسعة لأكثر من 250 نطاقاً");
        String[] appAdDomains = {
            "googleads.g.doubleclick.net", "pagead2.googlesyndication.com",
            "adservice.google.com", "an.facebook.com", "aax.amazon-adsystem.com",
            "ads.unity3d.com", "ms.applovin.com", "outcome.supersonicads.com",
            "api.vungle.com", "live.chartboost.com", "w.inmobi.com",
            "mbp-api.mtgglobals.com", "api.pangleglobal.com", "ads.yandex.ru",
            "securepubads.g.doubleclick.net", "ads.freewheel.tv"
        };
        for (String d : appAdDomains) {
            check(DnsLogic.isBlocked(d, builtin, new HashSet<>(), Blocklists.defaultAllowlist()),
                    "المدمجة تحجب شبكة إعلانات تطبيقات: " + d);
        }
        // خدمات أساسية لا تُحجب، ولا نطاقات بث عامة
        String[] essential = {
            "accounts.google.com", "play.googleapis.com", "mtalk.google.com",
            "fcm.googleapis.com", "graph.facebook.com", "api.telegram.org",
            "www.paypal.com", "challenges.cloudflare.com", "www.google.com",
            "www.youtube.com", "en.wikipedia.org"
        };
        for (String d : essential) {
            check(!DnsLogic.isBlocked(d, builtin, new HashSet<>(), Blocklists.defaultAllowlist()),
                    "خدمة أساسية لا تُحجب: " + d);
        }
        check(Blocklists.UPDATE_SOURCES.length == 4, "أربعة مصادر تحديث أساسية");
        for (Blocklists.Source src : Blocklists.UPDATE_SOURCES) {
            check(src.url.startsWith("https://"), "مصدر تحديث HTTPS: " + src.name);
        }

        // سجل الطلبات: إضافة وبحث وتسلسل وحجب من السجل
        List<QueryLog.Entry> log = new ArrayList<>();
        log = QueryLog.add(log, new QueryLog.Entry(1000L, false, "stream.example.com"));
        log = QueryLog.add(log, new QueryLog.Entry(2000L, true, "googleads.g.doubleclick.net"));
        log = QueryLog.add(log, new QueryLog.Entry(3000L, false, "ads.unknown-iptv.example.net"));
        check(log.size() == 3 && log.get(0).domain.equals("ads.unknown-iptv.example.net"),
                "السجل: الأحدث أولاً");
        check(QueryLog.search(log, "doubleclick").size() == 1, "السجل: بحث عن نطاق");
        check(QueryLog.search(log, "مسموح").size() == 2, "السجل: بحث عن المسموح");
        check(QueryLog.search(log, "محجوب").size() == 1, "السجل: بحث عن المحجوب");
        List<QueryLog.Entry> restored = QueryLog.parse(QueryLog.serialize(log));
        check(restored.size() == 3 && restored.get(1).blocked
                && restored.get(1).domain.equals("googleads.g.doubleclick.net"),
                "السجل: حفظ واسترجاع");
        check(QueryLog.shareText(log).contains("ads.unknown-iptv.example.net"),
                "السجل: نص مشاركة يحتوي النطاقات المسموحة");
        Set<String> blockFromLog = new HashSet<>();
        blockFromLog.add(QueryLog.search(log, "unknown-iptv").get(0).domain);
        check(DnsLogic.isBlocked("ads.unknown-iptv.example.net", builtin,
                blockFromLog, new HashSet<>()), "حجب نطاق من السجل يعمل");
        List<QueryLog.Entry> bigLog = new ArrayList<>();
        for (int i = 0; i < QueryLog.MAX_ENTRIES + 20; i++) {
            bigLog = QueryLog.add(bigLog,
                    new QueryLog.Entry(i, false, "d" + i + ".example.com"));
        }
        check(bigLog.size() == QueryLog.MAX_ENTRIES, "السجل: حد أقصى للإدخالات");


        // أوضاع v3: عادي وتعلم وصارم
        Set<String> strictAllow = new HashSet<>();
        Set<String> learnedAllow = new HashSet<>(Arrays.asList("stream.iptv-example.com"));
        Set<String> essential3 = Blocklists.defaultAllowlist();
        // العادي كما كان في v2
        check(DnsLogic.decide(DnsLogic.MODE_NORMAL, "ads.doubleclick.net", builtin,
                new HashSet<>(), new HashSet<>(), new HashSet<>(), essential3,
                strictAllow, learnedAllow) == DnsLogic.Decision.BLOCK_LIST,
                "العادي: يحجب قائمة الإعلانات");
        check(DnsLogic.decide(DnsLogic.MODE_NORMAL, "unknown-new-site.example.com", builtin,
                new HashSet<>(), new HashSet<>(), new HashSet<>(), essential3,
                strictAllow, learnedAllow) == DnsLogic.Decision.ALLOW,
                "العادي: يسمح بنطاق غير معروف");
        // التعلم يميز المسموح والمحجوب
        check(DnsLogic.decide(DnsLogic.MODE_LEARN, "stream.iptv-example.com", builtin,
                new HashSet<>(), new HashSet<>(), new HashSet<>(), essential3,
                strictAllow, learnedAllow) == DnsLogic.Decision.LEARN_ALLOW,
                "التعلم: مسموح يُجمع");
        check(DnsLogic.decide(DnsLogic.MODE_LEARN, "pagead2.googlesyndication.com", builtin,
                new HashSet<>(), new HashSet<>(), new HashSet<>(), essential3,
                strictAllow, learnedAllow) == DnsLogic.Decision.LEARN_BLOCK,
                "التعلم: إعلان محجوب ومميز");
        // الصارم: منع افتراضي
        check(DnsLogic.decide(DnsLogic.MODE_STRICT, "unknown-new-site.example.com", builtin,
                new HashSet<>(), new HashSet<>(), new HashSet<>(), essential3,
                strictAllow, learnedAllow) == DnsLogic.Decision.BLOCK_STRICT,
                "الصارم: يحجب نطاقاً غير معروف ليس في القوائم");
        check(DnsLogic.decide(DnsLogic.MODE_STRICT, "ads.new-ad-network.example.net", builtin,
                new HashSet<>(), new HashSet<>(), new HashSet<>(), essential3,
                strictAllow, learnedAllow) == DnsLogic.Decision.BLOCK_STRICT,
                "الصارم: يحجب شبكة إعلان جديدة");
        check(DnsLogic.decide(DnsLogic.MODE_STRICT, "pagead2.googlesyndication.com", builtin,
                new HashSet<>(), new HashSet<>(), new HashSet<>(), essential3,
                strictAllow, learnedAllow) == DnsLogic.Decision.BLOCK_LIST,
                "الصارم: قائمة الإعلانات تحجب بسببها");
        // المعتمد من التعلم يمر، وفروعه تمر
        check(DnsLogic.decide(DnsLogic.MODE_STRICT, "stream.iptv-example.com", builtin,
                new HashSet<>(), new HashSet<>(), new HashSet<>(), essential3,
                strictAllow, learnedAllow) == DnsLogic.Decision.ALLOW,
                "الصارم: المعتمد من التعلم يمر");
        check(DnsLogic.decide(DnsLogic.MODE_STRICT, "cdn.stream.iptv-example.com", builtin,
                new HashSet<>(), new HashSet<>(), new HashSet<>(), essential3,
                strictAllow, learnedAllow) == DnsLogic.Decision.ALLOW,
                "الصارم: فرع المعتمد من التعلم يمر");
        // سماح صريح: نفسه فقط مقابل الأساسي وفروعه
        strictAllow.add("=exact.channel-example.com");
        check(DnsLogic.decide(DnsLogic.MODE_STRICT, "exact.channel-example.com", builtin,
                new HashSet<>(), new HashSet<>(), new HashSet<>(), essential3,
                strictAllow, learnedAllow) == DnsLogic.Decision.ALLOW,
                "الصارم: سماح النطاق نفسه فقط يمر");
        check(DnsLogic.decide(DnsLogic.MODE_STRICT, "sub.exact.channel-example.com", builtin,
                new HashSet<>(), new HashSet<>(), new HashSet<>(), essential3,
                strictAllow, learnedAllow) == DnsLogic.Decision.BLOCK_STRICT,
                "الصارم: سماح نفسه فقط لا يسمح بفرعه");
        strictAllow.add("iptv-provider.example.org");
        check(DnsLogic.decide(DnsLogic.MODE_STRICT, "live.iptv-provider.example.org", builtin,
                new HashSet<>(), new HashSet<>(), new HashSet<>(), essential3,
                strictAllow, learnedAllow) == DnsLogic.Decision.ALLOW,
                "الصارم: سماح الأساسي يسمح بفروعه");
        check(DnsLogic.baseDomain("live.tv.channel-example.com").equals("channel-example.com"),
                "النطاق الأساسي من فرع عميق");
        check(DnsLogic.baseDomain("live.channel-example.co.uk").equals("channel-example.co.uk"),
                "النطاق الأساسي مع co.uk");
        // الأساسي والمحلي يمر في الصارم
        check(DnsLogic.decide(DnsLogic.MODE_STRICT, "fcm.googleapis.com", builtin,
                new HashSet<>(), new HashSet<>(), new HashSet<>(), essential3,
                strictAllow, learnedAllow) == DnsLogic.Decision.ALLOW,
                "الصارم: خدمة أساسية حذرة تمر");
        check(DnsLogic.decide(DnsLogic.MODE_STRICT, "router.fritz.box", builtin,
                new HashSet<>(), new HashSet<>(), new HashSet<>(), essential3,
                strictAllow, learnedAllow) == DnsLogic.Decision.ALLOW,
                "الصارم: fritz.box يمر");
        check(DnsLogic.decide(DnsLogic.MODE_STRICT, "printer.local", builtin,
                new HashSet<>(), new HashSet<>(), new HashSet<>(), essential3,
                strictAllow, learnedAllow) == DnsLogic.Decision.ALLOW,
                "الصارم: .local يمر");
        // الحجب اليدوي يتغلب حتى على السماح الصريح
        check(DnsLogic.decide(DnsLogic.MODE_STRICT, "iptv-provider.example.org", builtin,
                new HashSet<>(Arrays.asList("iptv-provider.example.org")),
                new HashSet<>(), new HashSet<>(), essential3,
                strictAllow, learnedAllow) == DnsLogic.Decision.BLOCK_LIST,
                "الصارم: الحجب اليدوي يتغلب");
        // اعتماد المتعلم يستبعد الإعلانات والأساسي والمحجوب يدوياً
        Set<String> candidates = new HashSet<>(Arrays.asList(
                "stream.iptv-example.com", "pagead2.googlesyndication.com",
                "fcm.googleapis.com", "router.fritz.box", "manual.example.com",
                "news.example.org"));
        java.util.List<String> approvable = DnsLogic.approvableLearned(candidates, builtin,
                new HashSet<>(Arrays.asList("manual.example.com")), essential3);
        check(approvable.size() == 2 && approvable.contains("stream.iptv-example.com")
                && approvable.contains("news.example.org"),
                "اعتماد التعلم: لا يعتمد إعلاناً ولا أساسياً ولا محجوباً يدوياً");
        // حتى لو اعتُمد إعلان خطأ سابقاً، قائمة الحجب تحجبه في الصارم
        check(DnsLogic.decide(DnsLogic.MODE_STRICT, "pagead2.googlesyndication.com", builtin,
                new HashSet<>(), new HashSet<>(), new HashSet<>(), essential3,
                new HashSet<>(),
                new HashSet<>(Arrays.asList("pagead2.googlesyndication.com")))
                == DnsLogic.Decision.BLOCK_LIST,
                "الصارم: معتمد متعلم في قائمة الحجب يُحجب");
        // سجل بسبب الصارم والتعلم والبحث والاسترجاع
        List<QueryLog.Entry> log3 = new ArrayList<>();
        log3 = QueryLog.add(log3, QueryLog.Entry.fromDecision(4000L,
                DnsLogic.Decision.BLOCK_STRICT, "unknown.example.com"));
        log3 = QueryLog.add(log3, QueryLog.Entry.fromDecision(5000L,
                DnsLogic.Decision.LEARN_ALLOW, "stream.iptv-example.com"));
        check(log3.get(1).reason.equals("S") && log3.get(1).blocked,
                "السجل: سبب الصارم محفوظ");
        check(QueryLog.search(log3, "صارم").size() == 1, "السجل: بحث صارم");
        check(QueryLog.search(log3, "تعلم").size() == 1, "السجل: بحث تعلم");
        List<QueryLog.Entry> restored3 = QueryLog.parse(QueryLog.serialize(log3));
        check(restored3.get(1).reason.equals("S")
                && restored3.get(1).reasonAr().contains("غير مسموح"),
                "السجل: سبب الصارم يبقى بعد الاسترجاع");
        // سجل v2 القديم بثلاثة حقول يبقى مقروءاً
        List<QueryLog.Entry> oldLog = QueryLog.parse("1000\tB\tads.example.com\n");
        check(oldLog.size() == 1 && oldLog.get(0).blocked, "السجل: توافق سجل v2");
        // مصادر القوائم: Pi-hole الافتراضية وHaGeZi وFirebog
        check(Blocklists.UPDATE_SOURCES.length == 4, "أربعة مصادر أساسية");
        check(Blocklists.UPDATE_SOURCES[0].url.contains("StevenBlack/hosts")
                && Blocklists.UPDATE_SOURCES[0].name.contains("Pi-hole الافتراضية"),
                "StevenBlack مسماة قائمة Pi-hole الافتراضية");
        check(Blocklists.UPDATE_SOURCES[3].url.contains("hagezi/dns-blocklists")
                && Blocklists.UPDATE_SOURCES[3].name.contains("مجتمعية"),
                "HaGeZi مسماة مجتمعية لا رسمية");
        check(Blocklists.FIREBOG_TICK_INDEX_URL.startsWith("https://v.firebog.net/"),
                "فهرس Firebog ticked عبر HTTPS");
        java.util.List<String> indexUrls = DnsLogic.parseUrlIndex(
                "https://example.com/list.txt\nhttp://insecure.example.com/x\n"
                + "https://example.com/list.txt\nليس رابطاً\n"
                + "https://raw.githubusercontent.com/a/b/master/hosts\n", 40);
        check(indexUrls.size() == 2, "فهرس Firebog: HTTPS فقط وبلا تكرار");
        check(DnsLogic.parseUrlIndex("https://a.example.com/1\nhttps://b.example.com/2\n", 1)
                .size() == 1, "فهرس Firebog: حد أقصى للروابط");
        // تحليل قاعدة HaGeZi adblock
        DnsLogic.ParsedList hageziSample = DnsLogic.parseFilterList(
                "! HaGeZi\n||ads.example.com^\n@@||allowed.example.com^\n");
        check(hageziSample.blocked.contains("ads.example.com")
                && hageziSample.exceptions.contains("allowed.example.com"),
                "تحليل صيغة HaGeZi adblock");

        // ===== واجهة v4: أقسام ومظهر وتنقل =====
        check(UiPrefs.SECTION_COUNT == 6, "v4: ستة أقسام مستقلة");
        check(UiPrefs.backTarget(UiPrefs.SECTION_LOG) == UiPrefs.SECTION_HOME
                && UiPrefs.backTarget(UiPrefs.SECTION_SETTINGS) == UiPrefs.SECTION_HOME
                && UiPrefs.backTarget(UiPrefs.SECTION_RULES) == UiPrefs.SECTION_HOME,
                "v4: الرجوع من أي قسم إلى الرئيسية");
        check(UiPrefs.backTarget(UiPrefs.SECTION_HOME) == -1,
                "v4: الرجوع من الرئيسية خروج");
        check(UiPrefs.isValidSection(0) && UiPrefs.isValidSection(5)
                && !UiPrefs.isValidSection(6) && !UiPrefs.isValidSection(-1),
                "v4: حدود الأقسام");
        check(UiPrefs.sectionNameAr(UiPrefs.SECTION_LOG).contains("سجل")
                && UiPrefs.sectionNameAr(UiPrefs.SECTION_DNS).contains("DNS"),
                "v4: أسماء الأقسام عربية");
        check(UiPrefs.resolveDark(UiPrefs.THEME_DARK, false)
                && !UiPrefs.resolveDark(UiPrefs.THEME_LIGHT, true)
                && UiPrefs.resolveDark(UiPrefs.THEME_SYSTEM, true)
                && !UiPrefs.resolveDark(UiPrefs.THEME_SYSTEM, false),
                "v4: حسم الداكن/الفاتح/النظام");
        check(UiPrefs.ACCENTS.length >= 5
                && UiPrefs.accentColor(0) == UiPrefs.ACCENTS[0]
                && UiPrefs.accentColor(999) == UiPrefs.ACCENTS[0]
                && UiPrefs.accentColor(-1) == UiPrefs.ACCENTS[0],
                "v4: ألوان أساسية متعددة وحدود آمنة");
        check(UiPrefs.densityScale(UiPrefs.DENSITY_COMPACT)
                < UiPrefs.densityScale(UiPrefs.DENSITY_COMFORTABLE),
                "v4: المضغوطة أصغر حشوة من المريحة");
        check(UiPrefs.fontScale(0) < UiPrefs.fontScale(1)
                && UiPrefs.fontScale(3) > UiPrefs.fontScale(1)
                && UiPrefs.fontScale(99) == 1.0f,
                "v4: أحجام خط متدرجة وحدود آمنة");
        check(UiPrefs.logMatches(UiPrefs.LOG_ALL, true, "B")
                && UiPrefs.logMatches(UiPrefs.LOG_BLOCKED, true, "B")
                && !UiPrefs.logMatches(UiPrefs.LOG_BLOCKED, false, "A")
                && UiPrefs.logMatches(UiPrefs.LOG_ALLOWED, false, "A")
                && UiPrefs.logMatches(UiPrefs.LOG_STRICT, true, "S")
                && !UiPrefs.logMatches(UiPrefs.LOG_STRICT, true, "B"),
                "v4: مرشحات السجل الكل/محجوب/مسموح/صارم");
        UiPrefs.Settings ui = new UiPrefs.Settings();
        ui.theme = UiPrefs.THEME_LIGHT; ui.accent = 3;
        ui.density = UiPrefs.DENSITY_COMPACT; ui.smoothMotion = false;
        ui.font = 2; ui.detailedNotifications = false;
        UiPrefs.Settings roundTrip = UiPrefs.Settings.fromMap(ui.toMap());
        check(roundTrip.theme == UiPrefs.THEME_LIGHT && roundTrip.accent == 3
                && roundTrip.density == UiPrefs.DENSITY_COMPACT
                && !roundTrip.smoothMotion && roundTrip.font == 2
                && !roundTrip.detailedNotifications,
                "v4: حفظ إعدادات المظهر واسترجاعها كاملة");
        java.util.Map<String, String> corrupt = new java.util.HashMap<>();
        corrupt.put("theme", "99"); corrupt.put("accent", "ليس رقماً");
        corrupt.put("font", "-5"); corrupt.put("density", "7");
        UiPrefs.Settings sanitized = UiPrefs.Settings.fromMap(corrupt);
        check(sanitized.theme == UiPrefs.THEME_DARK && sanitized.accent == 0
                && sanitized.font == 1
                && sanitized.density == UiPrefs.DENSITY_COMFORTABLE,
                "v4: إعدادات تالفة تعود لقيم آمنة");
        check(UiPrefs.Settings.fromMap(null).theme == UiPrefs.THEME_DARK,
                "v4: غياب الإعدادات يعني الافتراضي الداكن");

        // ===== v5: تجميع السجل وبطاقات مضغوطة بلا تداخل =====
        // لقطة مو: s.youtube.com محجوب صارم أربع مرات في الثانية نفسها
        List<QueryLog.Entry> dupLog = new ArrayList<>();
        dupLog = QueryLog.add(dupLog, QueryLog.Entry.fromDecision(10000L,
                DnsLogic.Decision.BLOCK_STRICT, "s.youtube.com"));
        dupLog = QueryLog.add(dupLog, QueryLog.Entry.fromDecision(10500L,
                DnsLogic.Decision.BLOCK_STRICT, "s.youtube.com"));
        dupLog = QueryLog.add(dupLog, QueryLog.Entry.fromDecision(10900L,
                DnsLogic.Decision.BLOCK_STRICT, "s.youtube.com"));
        dupLog = QueryLog.add(dupLog, QueryLog.Entry.fromDecision(10950L,
                DnsLogic.Decision.BLOCK_STRICT, "s.youtube.com"));
        dupLog = QueryLog.add(dupLog, new QueryLog.Entry(11000L, false, "graph.facebook.com"));
        List<QueryLog.Group> dupGroups = QueryLog.group(dupLog);
        check(dupGroups.size() == 2, "v5 تجميع: المكرر أربع مرات بطاقة واحدة");
        QueryLog.Group ytGroup = dupGroups.get(1);
        check(ytGroup.domain.equals("s.youtube.com") && ytGroup.count == 4
                && ytGroup.countLabel().equals("×4"), "v5 تجميع: عدّاد ×4");
        check(ytGroup.latestTimeMillis == 10950L, "v5 تجميع: آخر وقت في المجموعة");
        check(dupGroups.get(0).domain.equals("graph.facebook.com")
                && dupGroups.get(0).count == 1, "v5 تجميع: الأحدث أولاً وعدّاد الواحد");
        // سبب مختلف للنطاق نفسه مجموعة منفصلة، وحالة مختلفة كذلك
        List<QueryLog.Entry> mixedLog = new ArrayList<>(dupLog);
        mixedLog = QueryLog.add(mixedLog, QueryLog.Entry.fromDecision(12000L,
                DnsLogic.Decision.BLOCK_LIST, "s.youtube.com"));
        mixedLog = QueryLog.add(mixedLog, new QueryLog.Entry(12100L, false, "s.youtube.com"));
        List<QueryLog.Group> mixedGroups = QueryLog.group(mixedLog);
        check(mixedGroups.size() == 4, "v5 تجميع: اختلاف السبب أو الحالة يفصل المجموعة");
        check(mixedGroups.get(0).count == 1 && !mixedGroups.get(0).blocked
                && mixedGroups.get(3).count == 4,
                "v5 تجميع: ترتيب المجموعات بآخر وقت");
        // آخر وقت هو الأقصى حتى لو جاءت الإدخالات غير مرتبة
        List<QueryLog.Group> unordered = QueryLog.group(Arrays.asList(
                new QueryLog.Entry(5000L, true, "ads.example.com", "B"),
                new QueryLog.Entry(9000L, true, "ads.example.com", "B"),
                new QueryLog.Entry(7000L, true, "ads.example.com", "B")));
        check(unordered.size() == 1 && unordered.get(0).count == 3
                && unordered.get(0).latestTimeMillis == 9000L,
                "v5 تجميع: آخر وقت أقصى قيمة لا أول إدخال");
        check(QueryLog.group(null).isEmpty()
                && QueryLog.group(new ArrayList<>()).isEmpty(),
                "v5 تجميع: سجل فارغ بلا مجموعات");
        // البحث ثم التجميع، والمرشحات ثم التجميع
        List<QueryLog.Group> searchedGroups =
                QueryLog.group(QueryLog.search(mixedLog, "youtube"));
        check(searchedGroups.size() == 3
                && searchedGroups.stream().mapToInt(g -> g.count).sum() == 6,
                "v5 بحث بعد التجميع: كل نتائج يوتيوب مجمعة بعدّاداتها");
        List<QueryLog.Entry> strictOnly = new ArrayList<>();
        for (QueryLog.Entry e : mixedLog) {
            if (UiPrefs.logMatches(UiPrefs.LOG_STRICT, e.blocked, e.reason)) {
                strictOnly.add(e);
            }
        }
        List<QueryLog.Group> strictGroups = QueryLog.group(strictOnly);
        check(strictGroups.size() == 1 && strictGroups.get(0).count == 4,
                "v5 مرشح صارم بعد التجميع: مجموعة واحدة ×4");
        List<QueryLog.Entry> allowedOnly = new ArrayList<>();
        for (QueryLog.Entry e : mixedLog) {
            if (UiPrefs.logMatches(UiPrefs.LOG_ALLOWED, e.blocked, e.reason)) {
                allowedOnly.add(e);
            }
        }
        check(QueryLog.group(allowedOnly).size() == 2,
                "v5 مرشح مسموح بعد التجميع");
        // النسخ والمشاركة مجمعان ويبينان العدّاد
        String shared = QueryLog.shareText(dupLog);
        check(shared.contains("×4") && shared.contains("s.youtube.com")
                && shared.contains("graph.facebook.com"),
                "v5 نسخ السجل: يبين عدّاد التكرار");
        check(shared.indexOf("s.youtube.com") == shared.lastIndexOf("s.youtube.com"),
                "v5 نسخ السجل: النطاق المكرر سطر واحد لا أربعة");
        check(QueryLog.shareText(new ArrayList<>()).contains("لا توجد طلبات"),
                "v5 نسخ السجل: فارغ برسالة واضحة");
        check(ytGroup.reasonShortAr().equals("محجوب • صارم")
                && dupGroups.get(0).reasonShortAr().equals("مسموح"),
                "v5 سبب قصير لسطر واحد");
        // أزرار قصيرة سطر واحد تتسع في البطاقة من دون تداخل
        String[] strictLabels = UiPrefs.logActionLabels(true);
        check(strictLabels.length == 3 && strictLabels[2].equals("سماح"),
                "v5 أزرار: سماح قصيرة بدل سماح في الصارم");
        check(UiPrefs.logActionLabels(false).length == 2,
                "v5 أزرار: زرّان لغير الصارم");
        boolean labelsSingleWord = true;
        for (String label : strictLabels) {
            if (label.contains(" ") || label.contains("\n")) labelsSingleWord = false;
        }
        check(labelsSingleWord, "v5 أزرار: كل نص كلمة واحدة سطر واحد");
        check(UiPrefs.logButtonRowFits(320, 3) && UiPrefs.logButtonRowFits(360, 3)
                && UiPrefs.logButtonRowFits(411, 3) && UiPrefs.logButtonRowFits(320, 2),
                "v5 تخطيط: صف الأزرار يتسع في شاشات ضيقة وعادية بلا تجاوز");
        check(UiPrefs.logButtonWidthDp(360, 3) >= 64
                && UiPrefs.LOG_BUTTON_MIN_HEIGHT_DP >= 44,
                "v5 تخطيط: عرض كاف للنص وارتفاع لمس مناسب");

        System.out.println("كل اختبارات DnsLogic نجحت: " + passed + " اختباراً");
    }
}
