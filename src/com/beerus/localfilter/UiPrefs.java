package com.beerus.localfilter;

import java.util.HashMap;
import java.util.Map;

/**
 * إعدادات واجهة v4 ومنطق التنقل بين الأقسام: منطق نقي قابل للاختبار
 * على الحاسوب، يُحفظ في SharedPreferences نفسها من دون مساس ببيانات v3.
 */
public final class UiPrefs {
    private UiPrefs() {}

    // الأقسام المستقلة
    public static final int SECTION_HOME = 0;
    public static final int SECTION_LOG = 1;
    public static final int SECTION_DNS = 2;
    public static final int SECTION_LISTS = 3;
    public static final int SECTION_RULES = 4;
    public static final int SECTION_SETTINGS = 5;
    public static final int SECTION_COUNT = 6;

    public static String sectionNameAr(int section) {
        switch (section) {
            case SECTION_LOG: return "سجل الطلبات";
            case SECTION_DNS: return "خادم DNS";
            case SECTION_LISTS: return "قوائم الحجب";
            case SECTION_RULES: return "السماح والحجب";
            case SECTION_SETTINGS: return "الإعدادات والمظهر";
            default: return "الرئيسية";
        }
    }

    /** زر الرجوع: من أي قسم إلى الرئيسية، ومن الرئيسية خروج (-1). */
    public static int backTarget(int section) {
        return section == SECTION_HOME ? -1 : SECTION_HOME;
    }

    public static boolean isValidSection(int section) {
        return section >= 0 && section < SECTION_COUNT;
    }

    // المظهر: داكن/فاتح/النظام
    public static final int THEME_DARK = 0;
    public static final int THEME_LIGHT = 1;
    public static final int THEME_SYSTEM = 2;

    public static String themeNameAr(int theme) {
        switch (theme) {
            case THEME_LIGHT: return "فاتح";
            case THEME_SYSTEM: return "النظام";
            default: return "داكن";
        }
    }

    /** هل الواجهة داكنة فعلياً بحسب الاختيار ووضع النظام؟ */
    public static boolean resolveDark(int theme, boolean systemDark) {
        if (theme == THEME_LIGHT) return false;
        if (theme == THEME_SYSTEM) return systemDark;
        return true;
    }

    // الألوان الأساسية المتاحة (ARGB) وأسماؤها
    public static final int[] ACCENTS = {
            0xFFA9C6FF, // أزرق فاتح كما في الصور
            0xFFD0BCFF, // بنفسجي
            0xFF7FE3D0, // فيروزي
            0xFF9BE29B, // أخضر
            0xFFFFD98A, // كهرماني
            0xFFFFB3C7, // وردي
    };
    public static final String[] ACCENT_NAMES = {
            "أزرق", "بنفسجي", "فيروزي", "أخضر", "كهرماني", "وردي"};

    public static int accentColor(int index) {
        if (index < 0 || index >= ACCENTS.length) return ACCENTS[0];
        return ACCENTS[index];
    }

    // الكثافة وحجم الخط
    public static final int DENSITY_COMFORTABLE = 0;
    public static final int DENSITY_COMPACT = 1;

    public static float densityScale(int density) {
        return density == DENSITY_COMPACT ? 0.72f : 1.0f;
    }

    public static final float[] FONT_SCALES = {0.9f, 1.0f, 1.15f, 1.3f};
    public static final String[] FONT_NAMES = {"صغير", "عادي", "كبير", "أكبر"};

    public static float fontScale(int index) {
        if (index < 0 || index >= FONT_SCALES.length) return 1.0f;
        return FONT_SCALES[index];
    }

    // مرشحات السجل
    public static final int LOG_ALL = 0;
    public static final int LOG_BLOCKED = 1;
    public static final int LOG_ALLOWED = 2;
    public static final int LOG_STRICT = 3;

    public static boolean logMatches(int filter, boolean blocked, String reason) {
        switch (filter) {
            case LOG_BLOCKED: return blocked;
            case LOG_ALLOWED: return !blocked;
            case LOG_STRICT: return "S".equals(reason);
            default: return true;
        }
    }

    // تخطيط بطاقة السجل المضغوطة v5: أزرار قصيرة سطر واحد لا تتداخل أبداً.
    // «سماح» وحدها بدل «سماح في الصارم» التي كانت تنكسر سطرين وتزاحم جاراتها،
    // ويُشرح معناها في تلميح القسم وحوار التأكيد عند الضغط.
    public static final int LOG_BUTTON_GAP_DP = 6;
    public static final int LOG_BUTTON_MIN_HEIGHT_DP = 44;
    public static final int LOG_CARD_PADDING_DP = 12;
    public static final int SCREEN_PADDING_DP = 16;

    public static String[] logActionLabels(boolean strictBlocked) {
        return strictBlocked
                ? new String[]{"حجب", "استثناء", "سماح"}
                : new String[]{"حجب", "استثناء"};
    }

    /** عرض كل زر في صف السجل عند عرض شاشة معطى، بالتساوي مع الفجوات. */
    public static int logButtonWidthDp(int screenWidthDp, int buttonCount) {
        if (buttonCount <= 0) return 0;
        int inner = screenWidthDp - 2 * SCREEN_PADDING_DP - 2 * LOG_CARD_PADDING_DP;
        int gaps = (buttonCount - 1) * LOG_BUTTON_GAP_DP;
        return (inner - gaps) / buttonCount;
    }

    /** هل يتسع صف أزرار السجل داخل البطاقة من دون تجاوز أو تداخل؟ */
    public static boolean logButtonRowFits(int screenWidthDp, int buttonCount) {
        int each = logButtonWidthDp(screenWidthDp, buttonCount);
        int total = each * buttonCount + (buttonCount - 1) * LOG_BUTTON_GAP_DP;
        int inner = screenWidthDp - 2 * SCREEN_PADDING_DP - 2 * LOG_CARD_PADDING_DP;
        // 64dp حد أدنى عملي لنص «استثناء» سطراً واحداً، و44dp ارتفاع لمس مناسب
        return each >= 64 && total <= inner && LOG_BUTTON_MIN_HEIGHT_DP >= 44;
    }

    /** حزمة إعدادات الواجهة كاملة، مع تسلسل نصي للاختبار والحفظ. */
    public static final class Settings {
        public int theme = THEME_DARK;
        public int accent = 0;
        public int density = DENSITY_COMFORTABLE;
        public boolean smoothMotion = true;
        public int font = 1;
        public boolean detailedNotifications = true;

        public Settings copy() {
            Settings s = new Settings();
            s.theme = theme; s.accent = accent; s.density = density;
            s.smoothMotion = smoothMotion; s.font = font;
            s.detailedNotifications = detailedNotifications;
            return s;
        }

        /** تثبيت القيم داخل الحدود مهما جاء من التخزين. */
        public Settings sanitized() {
            Settings s = copy();
            if (s.theme < 0 || s.theme > 2) s.theme = THEME_DARK;
            if (s.accent < 0 || s.accent >= ACCENTS.length) s.accent = 0;
            if (s.density != DENSITY_COMPACT) s.density = DENSITY_COMFORTABLE;
            if (s.font < 0 || s.font >= FONT_SCALES.length) s.font = 1;
            return s;
        }

        public Map<String, String> toMap() {
            Map<String, String> m = new HashMap<>();
            m.put("theme", Integer.toString(theme));
            m.put("accent", Integer.toString(accent));
            m.put("density", Integer.toString(density));
            m.put("motion", smoothMotion ? "1" : "0");
            m.put("font", Integer.toString(font));
            m.put("notif", detailedNotifications ? "1" : "0");
            return m;
        }

        public static Settings fromMap(Map<String, String> m) {
            Settings s = new Settings();
            if (m == null) return s;
            s.theme = parseInt(m.get("theme"), s.theme);
            s.accent = parseInt(m.get("accent"), s.accent);
            s.density = parseInt(m.get("density"), s.density);
            if (m.containsKey("motion")) s.smoothMotion = "1".equals(m.get("motion"));
            s.font = parseInt(m.get("font"), s.font);
            if (m.containsKey("notif")) {
                s.detailedNotifications = "1".equals(m.get("notif"));
            }
            return s.sanitized();
        }

        private static int parseInt(String v, int fallback) {
            if (v == null) return fallback;
            try { return Integer.parseInt(v.trim()); }
            catch (NumberFormatException e) { return fallback; }
        }
    }
}
