package com.beerus.localfilter;

import java.util.HashSet;
import java.util.Set;

/**
 * قائمة مدمجة أولية لنطاقات إعلانات وتتبع شائعة ومعروفة،
 * تعمل فوراً من دون تنزيل. القائمة الكاملة تأتي من تحديث hosts العام.
 * اخترنا نطاقات إعلانية/تتبعية صريحة، وتجنبنا نطاقات قد تكسر تطبيقات
 * كاملة مثل واجهات فيسبوك أو خدمات جوجل الأساسية.
 */
public final class Blocklists {
    private Blocklists() {}

    /** مصدر تحديث واحد: الاسم العربي ورابط HTTPS العام. */
    public static final class Source {
        public final String name;
        public final String url;
        public Source(String name, String url) { this.name = name; this.url = url; }
    }

    /**
     * مصادر عامة موثوقة متعددة: StevenBlack hosts، وقائمة AdGuard DNS
     * (تتضمن قائمة إعلانات الجوال)، وOISD Big. كلها عبر HTTPS فقط،
     * وتُدمج محلياً مع إزالة التكرار. لا ننسخ كود أي منها، بل نقرأ
     * قوائم النطاقات العامة التي تنشرها للاستعمال في مصفيات DNS.
     */
    public static final Source[] UPDATE_SOURCES = {
            new Source("StevenBlack hosts الموحدة (قائمة Pi-hole الافتراضية)",
                    "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts"),
            new Source("AdGuard DNS filter (مع إعلانات الجوال)",
                    "https://adguardteam.github.io/HostlistsRegistry/assets/filter_1.txt"),
            new Source("OISD Big",
                    "https://big.oisd.nl/"),
            new Source("HaGeZi Multi PRO (مجتمعية على GitHub، مشهورة مع Pi-hole)",
                    "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/pro.txt"),
    };

    /**
     * فهرس قوائم Firebog الموصى بها (ticked lists): ملف نصي فيه رابط
     * كل قائمة، لا نطاقات. مشروع مجتمعي لتنسيق قوائم Pi-hole، وليس
     * قائمة Pi-hole الرسمية. اختيارية لأنها كثيرة وقد تكسر خدمات.
     */
    public static final String FIREBOG_TICK_INDEX_URL =
            "https://v.firebog.net/hosts/lists.php?type=tick";
    public static final String FIREBOG_NAME =
            "قوائم Firebog الموصى بها ticked (مجتمعية، اختيارية)";

    // توافق خلفي مع v1
    public static final String UPDATE_URL = UPDATE_SOURCES[0].url;
    public static final String UPDATE_SOURCE_NAME = UPDATE_SOURCES[0].name;

    public static String sourceNames() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < UPDATE_SOURCES.length; i++) {
            if (i > 0) sb.append(" + ");
            sb.append(UPDATE_SOURCES[i].name);
        }
        return sb.toString();
    }

    private static final String[] BUILTIN = {
        // شبكات إعلانات كبرى
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "googletagservices.com", "adservice.google.com", "pagead2.googlesyndication.com",
        "amazon-adsystem.com", "adnxs.com", "adsrvr.org", "pubmatic.com",
        "rubiconproject.com", "openx.net", "criteo.com", "criteo.net",
        "outbrain.com", "taboola.com", "smartadserver.com", "adform.net",
        "bidswitch.net", "casalemedia.com", "indexww.com", "sharethrough.com",
        "teads.tv", "spotxchange.com", "serving-sys.com", "flashtalking.com",
        "adroll.com", "yieldmo.com", "33across.com", "lijit.com",
        "sovrn.com", "gumgum.com", "triplelift.com", "appnexus.com",
        "media.net", "contextweb.com", "districtm.ca", "emxdgt.com",
        "conversantmedia.com", "mathtag.com", "bluekai.com", "demdex.net",
        "everesttech.net", "rfihub.com", "turn.com", "tidaltv.com",
        "undertone.com", "valueclick.com", "zedo.com", "adtech.de",
        "adition.com", "bannerflow.com", "creafi.com", "mgid.com",
        "revcontent.com", "content.ad", "adblade.com", "bidvertiser.com",
        "popads.net", "popcash.net", "propellerads.com", "adcash.com",
        "exoclick.com", "trafficjunky.net", "juicyads.com", "hilltopads.net",
        // قياس وتحقق إعلاني
        "moatads.com", "doubleverify.com", "adsafeprotected.com",
        "scorecardresearch.com", "quantserve.com", "quantcast.com",
        "chartbeat.com", "chartbeat.net", "parsely.com", "comscore.com",
        // تحليلات وتتبع سلوك
        "google-analytics.com", "googletagmanager.com", "analytics.google.com",
        "hotjar.com", "mixpanel.com", "segment.io", "segment.com",
        "amplitude.com", "fullstory.com", "mouseflow.com", "crazyegg.com",
        "optimizely.com", "kissmetrics.com", "woopra.com", "heap.io",
        "loggly.com", "bugsnag.com", "sentry-cdn.com", "newrelic.com",
        "nr-data.net", "clarity.ms", "bat.bing.com", "connect.facebook.net",
        "analytics.twitter.com", "ads-twitter.com", "ads.linkedin.com",
        "px.ads.linkedin.com", "snap.licdn.com", "analytics.tiktok.com",
        "ads.tiktok.com", "business-api.tiktok.com", "tr.snapchat.com",
        "sc-static.net", "ct.pinterest.com", "ads.pinterest.com",
        "ads.reddit.com", "events.redditmedia.com", "pixel.quantserve.com",
        // إعلانات تطبيقات الهاتف
        "unityads.unity3d.com", "applovin.com", "vungle.com", "chartboost.com",
        "inmobi.com", "smaato.net", "mopub.com", "adcolony.com",
        "ironsrc.com", "tapjoy.com", "startapp.com", "airpush.com",
        "leadbolt.com", "revmob.com", "mobfox.com", "admarvel.com",
        "jumptap.com", "millennialmedia.com", "flurry.com", "data.flurry.com",
        "appsflyer.com", "adjust.com", "kochava.com", "singular.net",
        "tenjin.io", "appmetrica.yandex.ru", "mc.yandex.ru",
        "admob.com", "googleads.g.doubleclick.net", "tpc.googlesyndication.com",
        "imasdk.googleapis.com", "fundingchoicesmessages.google.com",
        // تتبع عام وروابط تسويقية
        "omtrdc.net", "2o7.net", "krxd.net", "exelator.com",
        "rlcdn.com", "agkn.com", "crwdcntrl.net", "lotame.com",
        "eyeota.net", "id5-sync.com", "adsymptotic.com", "tapad.com",
        "sharethis.com", "addthis.com", "addtoany.com", "sumo.com",
        "onesignal.com", "pushwoosh.com", "leanplum.com", "braze.com",
        "appboy.com", "iterable.com", "customer.io", "klaviyo.com",
        "mailchimp.com", "list-manage.com", "sendgrid.net", "sparkpostmail.com",
        // شبكات إعلانات تطبيقات وفيديو/IPTV شائعة إضافية
        // نطاقات إعلانية صريحة فقط؛ لا نحجب نطاقات بث أو قوائم تشغيل عامة
        "an.facebook.com", "ads.facebook.com", "audience-network.facebook.com",
        "mads.amazon.com", "aax.amazon-adsystem.com", "c.amazon-adsystem.com",
        "ads.unity3d.com", "config.unityads.unity3d.com", "auction.unityads.unity3d.com",
        "webview.unityads.unity3d.com", "cdp.cloud.unity3d.com",
        "ms.applovin.com", "d.applovin.com", "api.applovin.com", "res.applovin.com",
        "supersonicads.com", "ironsource.mobi", "outcome.supersonicads.com",
        "init.supersonicads.com", "api.ironsrc.com",
        "api.vungle.com", "cdn-lb.vungle.com", "liftoff.io", "api.liftoff.io",
        "live.chartboost.com", "api.chartboost.com",
        "inmobicdn.net", "w.inmobi.com", "api.inmobi.com",
        "mintegral.com", "mintegral.net", "mtgglobals.com", "rayjump.com",
        "pangle.io", "pangleglobal.com", "api.pangleglobal.com",
        "yandexadexchange.net", "ads.yandex.ru", "adfox.yandex.ru",
        "digitalturbine.com", "fyber.com", "inner-active.mobi",
        "bidmachine.io", "moloco.com", "rtb.moloco.com", "aarki.com",
        "adikteev.com", "remerge.io", "ogury.com", "verve.com",
        "kidoz.net", "bigoads.com", "adfit.kakao.com", "adcr.naver.com",
        "gfp.veta.naver.com", "mobads.baidu.com", "cpro.baidustatic.com",
        "gdt.qq.com", "mi.gdt.qq.com", "mytarget.ru", "ad.mail.ru",
        "app-measurement.com", "adsensecustomsearchads.com",
        "googleadsserving.cn", "adx.google.com", "imasdk.googleapis.com", "pubads.g.doubleclick.net",
        "securepubads.g.doubleclick.net", "partner.googleadservices.com",
        "www.googleadservices.com", "pagead46.l.doubleclick.net",
        // إعلانات فيديو وقياس مشاهدة شائعة في تطبيقات IPTV والبث
        "ads.vidible.tv", "vidible.tv", "spotx.tv", "spotxcdn.com",
        "springserve.com", "adswizz.com", "tritondigital.com",
        "audio.thisisdax.com", "dax.com", "ads.dax.com",
        "freewheel.tv", "fwmrm.net", "ads.freewheel.tv",
        "innovid.com", "ads.innovid.com", "extreme-reach.com",
        "viewability.ias.com", "ias.com", "pixel.adsafeprotected.com",
        "fw.adsafeprotected.com", "static.adsafeprotected.com",
        "z.moatads.com", "px.moatads.com", "geo.moatads.com",
        "cdn.doubleverify.com", "tps.doubleverify.com",
        "serving-sys.com", "bs.serving-sys.com", "ad.doubleclick.net",
        "mediavisor.doubleclick.net", "adclick.g.doubleclick.net",
        "ad.doubleclick.net", "fls.doubleclick.net", "cm.g.doubleclick.net",
        "adnxs-simple.com", "ib.adnxs.com", "secure.adnxs.com",
        "prebid.org", "prebid-server.rubiconproject.com", "fastlane.rubiconproject.com",
        "amazon-adsystem.com", "s.amazon-adsystem.com", "z-na.amazon-adsystem.com",
        "adsystem.amazon.com", "adservice.google.com", "adservice.google.de", "adservice.google.co.uk",
        "googleads.g.doubleclick.net", "tpc.googlesyndication.com",
        "s0.2mdn.net", "s1.2mdn.net", "2mdn.net",
        // إسناد تطبيقات إضافي
        "airbridge.io", "kochava.com", "control.kochava.com", "singular.net", "tenjin.io",
        "adjust.net", "app.adjust.com", "s2s.adjust.com",
        "appsflyer.com", "launches.appsflyer.com", "t.appsflyer.com",
        // تعدين وروابط مختصرة إعلانية
        "coinhive.com", "coinimp.com", "minero.cc", "crypto-loot.com",
        "adf.ly", "shorte.st", "bc.vc", "ouo.io", "za.gl"
    };

    public static Set<String> builtin() {
        Set<String> set = new HashSet<>();
        for (String d : BUILTIN) set.add(d);
        return set;
    }

    public static int builtinCount() {
        return builtin().size();
    }

    /**
     * استثناءات افتراضية حذرة لخدمات أساسية لا يجب كسرها:
     * إشعارات، حسابات، دفع، CAPTCHA، تحديثات، وفحص اتصال.
     * أسماء مضيفين محددة فقط، لا نطاقات أب واسعة قد تسمح بإعلانات.
     */
    private static final String[] DEFAULT_ALLOW = {
        "connectivitycheck.gstatic.com", "clients3.google.com",
        "play.googleapis.com", "android.googleapis.com", "mtalk.google.com",
        "fcm.googleapis.com", "firebaseinstallations.googleapis.com",
        "firebaseremoteconfig.googleapis.com", "safebrowsing.googleapis.com",
        "accounts.google.com", "oauth2.googleapis.com", "www.googleapis.com",
        "graph.facebook.com", "gateway.facebook.com",
        "web.whatsapp.com", "mmg.whatsapp.net", "chat.signal.org",
        "api.telegram.org", "captive.apple.com", "ocsp.apple.com",
        "login.microsoftonline.com", "dl.delivery.mp.microsoft.com",
        "account.samsung.com", "fota-cloud-dn.ospserver.net",
        "www.paypal.com", "api.paypal.com", "js.stripe.com", "api.stripe.com",
        "www.recaptcha.net", "recaptcha.net", "hcaptcha.com",
        "challenges.cloudflare.com", "ocsp.digicert.com", "ocsp.sectigo.com",
        "time.android.com", "pool.ntp.org", "time.google.com"
    };

    public static Set<String> defaultAllowlist() {
        Set<String> set = new HashSet<>();
        for (String d : DEFAULT_ALLOW) set.add(d);
        return set;
    }
}
