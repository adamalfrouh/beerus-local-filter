package com.beerus.localfilter;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/** تخزين محلي فقط: إعدادات وإحصاءات وقوائم على الهاتف نفسه. */
public final class Store {
    private Store() {}

    public static final String PREFS = "beerus_local_filter";
    public static final String KEY_UPSTREAM = "upstream_dns";
    public static final String KEY_AUTOSTART = "autostart";
    public static final String KEY_ALLOW = "allowlist";
    public static final String KEY_MANUAL_BLOCK = "manual_blocklist";
    public static final String KEY_BLOCKED_COUNT = "blocked_count";
    public static final String KEY_ALLOWED_COUNT = "allowed_count";
    public static final String KEY_RECENT_BLOCKED = "recent_blocked";
    public static final String KEY_QUERY_LOG = "query_log";
    public static final String KEY_DOWNLOADED_EXCEPTIONS_COUNT = "downloaded_exceptions_count";
    public static final String KEY_SOURCES_SUMMARY = "sources_summary";
    public static final String KEY_DOWNLOADED_COUNT = "downloaded_count";
    public static final String KEY_UPDATED_AT = "updated_at";
    public static final String KEY_CONFIG_VERSION = "config_version";
    public static final String KEY_LAST_ERROR = "last_error";
    public static final String KEY_MODE = "filter_mode";
    public static final String KEY_STRICT_ALLOW = "strict_allowlist";
    public static final String KEY_LEARNED_ALLOW = "learned_allowlist";
    public static final String KEY_LEARNED_CANDIDATES = "learned_candidates";
    public static final String KEY_FIREBOG = "firebog_ticked_enabled";
    // مفاتيح واجهة v4 (جديدة، لا تمس مفاتيح v3)
    public static final String KEY_UI_THEME = "ui_theme";
    public static final String KEY_UI_ACCENT = "ui_accent";
    public static final String KEY_UI_DENSITY = "ui_density";
    public static final String KEY_UI_MOTION = "ui_smooth_motion";
    public static final String KEY_UI_FONT = "ui_font";
    public static final String KEY_UI_NOTIF_DETAILED = "ui_notif_detailed";

    public static final String DEFAULT_UPSTREAM = "1.1.1.1";
    private static final String DOWNLOADED_FILE = "downloaded_domains.txt";
    private static final String DOWNLOADED_V2_FILE = "downloaded_lists_v2.txt";
    public static final int MAX_RECENT = 50;
    public static final int MAX_LOG = QueryLog.MAX_ENTRIES;

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String upstream(Context ctx) {
        String up = prefs(ctx).getString(KEY_UPSTREAM, DEFAULT_UPSTREAM);
        if (up == null || !DnsLogic.isIpLiteral(up)) return DEFAULT_UPSTREAM;
        return up.trim();
    }

    public static void bumpConfigVersion(Context ctx) {
        SharedPreferences p = prefs(ctx);
        p.edit().putLong(KEY_CONFIG_VERSION, p.getLong(KEY_CONFIG_VERSION, 0) + 1).apply();
    }

    public static Set<String> allowlist(Context ctx) {
        return DnsLogic.parseDomainLines(prefs(ctx).getString(KEY_ALLOW, ""));
    }

    /** وضع التصفية الحالي: عادي أو تعلم أو صارم. الافتراضي العادي كما في v2. */
    public static int mode(Context ctx) {
        int m = prefs(ctx).getInt(KEY_MODE, DnsLogic.MODE_NORMAL);
        if (m != DnsLogic.MODE_LEARN && m != DnsLogic.MODE_STRICT) {
            return DnsLogic.MODE_NORMAL;
        }
        return m;
    }

    public static void saveMode(Context ctx, int mode) {
        prefs(ctx).edit().putInt(KEY_MODE, mode).apply();
        bumpConfigVersion(ctx);
    }

    /** سماح صريح في الوضع الصارم، مع علامة = للنطاق نفسه فقط. */
    public static Set<String> strictAllowlist(Context ctx) {
        return DnsLogic.parseStrictAllowLines(prefs(ctx).getString(KEY_STRICT_ALLOW, ""));
    }

    /** نطاقات اعتمدها المستخدم من وضع التعلم لتمر في الصارم. */
    public static Set<String> learnedAllowlist(Context ctx) {
        return DnsLogic.parseDomainLines(prefs(ctx).getString(KEY_LEARNED_ALLOW, ""));
    }

    /** نطاقات مسموحة جُمعت أثناء التعلم وبانتظار مراجعة المستخدم. */
    public static Set<String> learnedCandidates(Context ctx) {
        return DnsLogic.parseDomainLines(prefs(ctx).getString(KEY_LEARNED_CANDIDATES, ""));
    }

    public static Set<String> manualBlocklist(Context ctx) {
        return DnsLogic.parseDomainLines(prefs(ctx).getString(KEY_MANUAL_BLOCK, ""));
    }

    public static void saveDomainSet(Context ctx, String key, Set<String> set) {
        StringBuilder sb = new StringBuilder();
        for (String d : DnsLogic.sorted(set)) sb.append(d).append('\n');
        prefs(ctx).edit().putString(key, sb.toString()).apply();
        bumpConfigVersion(ctx);
    }

    /** توافق خلفي: حفظ نطاقات حجب فقط. */
    public static boolean saveDownloaded(Context ctx, Set<String> domains) {
        DnsLogic.ParsedList parsed = new DnsLogic.ParsedList();
        parsed.blocked.addAll(domains);
        return saveDownloaded(ctx, parsed, "");
    }

    /**
     * حفظ ذري لقوائم الحجب والاستثناءات المنزلة في ملف واحد:
     * يُكتب ملف مؤقت كاملاً ثم يُستبدل دفعة واحدة، فلا تفسد القائمة
     * القديمة إن انقطع الحفظ في المنتصف.
     */
    public static boolean saveDownloaded(Context ctx, DnsLogic.ParsedList parsed,
                                         String sourcesSummary) {
        File tmp = new File(ctx.getFilesDir(), DOWNLOADED_V2_FILE + ".tmp");
        File dst = new File(ctx.getFilesDir(), DOWNLOADED_V2_FILE);
        try (OutputStreamWriter w = new OutputStreamWriter(
                new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            for (String d : DnsLogic.sorted(parsed.blocked)) {
                w.write("B\t"); w.write(d); w.write('\n');
            }
            for (String d : DnsLogic.sorted(parsed.exceptions)) {
                w.write("A\t"); w.write(d); w.write('\n');
            }
        } catch (Exception e) {
            tmp.delete();
            return false;
        }
        if (!tmp.renameTo(dst)) {
            File backup = new File(ctx.getFilesDir(), DOWNLOADED_V2_FILE + ".bak");
            backup.delete();
            boolean hadOld = dst.exists();
            if (hadOld && !dst.renameTo(backup)) { tmp.delete(); return false; }
            if (!tmp.renameTo(dst)) {
                if (hadOld) backup.renameTo(dst);
                tmp.delete();
                return false;
            }
            backup.delete();
        }
        prefs(ctx).edit()
                .putInt(KEY_DOWNLOADED_COUNT, parsed.blocked.size())
                .putInt(KEY_DOWNLOADED_EXCEPTIONS_COUNT, parsed.exceptions.size())
                .putString(KEY_SOURCES_SUMMARY, sourcesSummary == null ? "" : sourcesSummary)
                .putLong(KEY_UPDATED_AT, System.currentTimeMillis())
                .apply();
        bumpConfigVersion(ctx);
        return true;
    }

    /** قراءة القوائم المنزلة، مع دعم ملف v1 القديم (نطاقات حجب فقط). */
    public static DnsLogic.ParsedList loadDownloadedParsed(Context ctx) {
        DnsLogic.ParsedList out = new DnsLogic.ParsedList();
        File v2 = new File(ctx.getFilesDir(), DOWNLOADED_V2_FILE);
        File file = v2.exists() ? v2 : new File(ctx.getFilesDir(), DOWNLOADED_FILE);
        if (!file.exists()) return out;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String t = line.trim();
                if (t.isEmpty()) continue;
                if (t.startsWith("B\t") || t.startsWith("A\t")) {
                    String d = DnsLogic.normalize(t.substring(2));
                    if (!DnsLogic.isValidDomain(d)) continue;
                    if (t.charAt(0) == 'B') out.blocked.add(d);
                    else out.exceptions.add(d);
                } else {
                    String d = DnsLogic.normalize(t);
                    if (DnsLogic.isValidDomain(d)) out.blocked.add(d);
                }
            }
        } catch (Exception ignored) {
            // قائمة تالفة: نرجع ما قُرئ، والمدمجة تبقى تعمل
        }
        out.blocked.removeAll(out.exceptions);
        return out;
    }

    public static Set<String> loadDownloaded(Context ctx) {
        return loadDownloadedParsed(ctx).blocked;
    }

    public static Set<String> loadDownloadedExceptions(Context ctx) {
        return loadDownloadedParsed(ctx).exceptions;
    }

    /** إعدادات واجهة v4 من التفضيلات نفسها، بقيم افتراضية آمنة. */
    public static UiPrefs.Settings uiSettings(Context ctx) {
        SharedPreferences p = prefs(ctx);
        UiPrefs.Settings s = new UiPrefs.Settings();
        s.theme = p.getInt(KEY_UI_THEME, s.theme);
        s.accent = p.getInt(KEY_UI_ACCENT, s.accent);
        s.density = p.getInt(KEY_UI_DENSITY, s.density);
        s.smoothMotion = p.getBoolean(KEY_UI_MOTION, s.smoothMotion);
        s.font = p.getInt(KEY_UI_FONT, s.font);
        s.detailedNotifications = p.getBoolean(KEY_UI_NOTIF_DETAILED,
                s.detailedNotifications);
        return s.sanitized();
    }

    public static void saveUiSettings(Context ctx, UiPrefs.Settings s) {
        UiPrefs.Settings v = s.sanitized();
        prefs(ctx).edit()
                .putInt(KEY_UI_THEME, v.theme)
                .putInt(KEY_UI_ACCENT, v.accent)
                .putInt(KEY_UI_DENSITY, v.density)
                .putBoolean(KEY_UI_MOTION, v.smoothMotion)
                .putInt(KEY_UI_FONT, v.font)
                .putBoolean(KEY_UI_NOTIF_DETAILED, v.detailedNotifications)
                .apply();
    }
}
