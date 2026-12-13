package com.beerus.localfilter;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * واجهة v5 (إصلاح سجل v4: تجميع المكررات وبطاقات مضغوطة بلا تداخل)،
 * مبنية على واجهة v4: كل قسم نافذة مستقلة، بأسلوب عصري داكن مستوحى من صور مو:
 * بطاقات كبيرة مستديرة ملونة بأشكال عضوية شفافة، أيقونات صغيرة داخل
 * أشكال مميزة، شرائح وأزرار مستديرة، وشريط تنقل سفلي عائم.
 * أصول أصلية بالكامل، عربية RTL، ومن دون ازدحام.
 */
public class MainActivity extends Activity {
    private static final int REQ_VPN = 1001;
    private static final int REQ_NOTIF = 1002;
    private static final int MAX_SOURCE_BYTES = 10 * 1024 * 1024;
    private static final int MAX_TOTAL_BYTES = 56 * 1024 * 1024;

    // ألوان البطاقات الملونة كما في الصور المرجعية
    private static final int C_BLUE = Color.rgb(29, 58, 122);
    private static final int C_TEAL = Color.rgb(21, 94, 107);
    private static final int C_PURPLE = Color.rgb(75, 29, 143);
    private static final int C_BROWN = Color.rgb(122, 62, 18);
    private static final int C_MAGENTA = Color.rgb(109, 27, 122);
    private static final int C_GREEN = Color.rgb(20, 83, 45);
    private static final int C_PINK = Color.rgb(122, 30, 74);
    private static final int C_RED = Color.rgb(122, 30, 43);
    private static final int ON_COLOR = Color.rgb(245, 247, 255);
    private static final int ON_COLOR_MUTED = Color.argb(205, 245, 247, 255);

    private UiPrefs.Settings ui;
    private boolean dark;
    private int bg, surface, surface2, textColor, mutedColor, accent, onAccent;

    private int section = UiPrefs.SECTION_HOME;
    private ScrollView scrollView;
    private LinearLayout contentRoot;
    private LinearLayout navBar;

    // مراجع ديناميكية للقسم الحالي فقط
    private TextView statusView, statsView, errorView, blockedNum, allowedNum;
    private Button toggleButton, quickNormalButton;
    private final Button[] modeChips = new Button[3];
    private LinearLayout logContainer;
    private EditText logSearchInput;
    private String logQuery = "";
    private int logFilter = UiPrefs.LOG_ALL;
    private final Button[] logFilterChips = new Button[4];
    private String lastLogSerialized = null;
    private String lastLogKey = null;
    private TextView listsSummaryView;
    private Button updateListsButton;
    private TextView dnsCurrentView;
    private final List<Button> dnsOptionButtons = new ArrayList<>();
    private final List<String> dnsOptionIps = new ArrayList<>();
    private TextView learnSummaryView;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresher = new Runnable() {
        @Override public void run() {
            refresh();
            handler.postDelayed(this, 2000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = Store.uiSettings(this);
        applyPalette();
        buildRoot();
        showSection(UiPrefs.SECTION_HOME, false);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
        handler.postDelayed(refresher, 2000);
    }

    @Override protected void onPause() {
        super.onPause();
        handler.removeCallbacks(refresher);
    }

    @Override public void onBackPressed() {
        int target = UiPrefs.backTarget(section);
        if (target >= 0) showSection(target, true);
        else super.onBackPressed();
    }

    // ---------- لوحة الألوان والمظهر ----------

    private void applyPalette() {
        boolean systemDark = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        dark = UiPrefs.resolveDark(ui.theme, systemDark);
        accent = UiPrefs.accentColor(ui.accent);
        onAccent = Color.rgb(18, 24, 40);
        if (dark) {
            bg = Color.rgb(7, 8, 12);
            surface = Color.rgb(23, 25, 35);
            surface2 = Color.rgb(32, 35, 47);
            textColor = Color.rgb(242, 243, 247);
            mutedColor = Color.rgb(167, 171, 186);
        } else {
            bg = Color.rgb(244, 245, 250);
            surface = Color.WHITE;
            surface2 = Color.rgb(232, 234, 243);
            textColor = Color.rgb(23, 25, 35);
            mutedColor = Color.rgb(95, 101, 118);
        }
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
    }

    private void saveUiAndRebuild() {
        Store.saveUiSettings(this, ui);
        applyPalette();
        int keep = section;
        int scrollY = scrollView == null ? 0 : scrollView.getScrollY();
        buildRoot();
        showSection(keep, false);
        if (scrollView != null) scrollView.post(() -> scrollView.scrollTo(0, scrollY));
    }

    // ---------- الهيكل والتنقل ----------

    private void buildRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(bg);

        scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        contentRoot = new LinearLayout(this);
        contentRoot.setOrientation(LinearLayout.VERTICAL);
        contentRoot.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        contentRoot.setPadding(dp(16), dp(18), dp(16), dp(18));
        scrollView.addView(contentRoot);
        root.addView(scrollView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // شريط تنقل سفلي عائم مستدير كما في الصور
        FrameLayout navWrap = new FrameLayout(this);
        navWrap.setPadding(dp(18), dp(4), dp(18), dp(14));
        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        navBar.setGravity(Gravity.CENTER);
        GradientDrawable navBg = new GradientDrawable();
        navBg.setColor(dark ? Color.rgb(24, 26, 36) : Color.WHITE);
        navBg.setCornerRadius(dp(32));
        navBar.setBackground(navBg);
        navBar.setPadding(dp(8), dp(8), dp(8), dp(8));
        navBar.setElevation(dp(6));
        navWrap.addView(navBar);
        root.addView(navWrap);
        setContentView(root);
        buildNav();
    }

    private void buildNav() {
        navBar.removeAllViews();
        int[] sections = {UiPrefs.SECTION_HOME, UiPrefs.SECTION_LOG,
                UiPrefs.SECTION_DNS, UiPrefs.SECTION_LISTS, UiPrefs.SECTION_SETTINGS};
        int[] icons = {IconView.HOME, IconView.LIST, IconView.GLOBE,
                IconView.LAYERS, IconView.GEAR};
        String[] labels = {"الرئيسية", "السجل", "DNS", "القوائم", "الإعدادات"};
        for (int i = 0; i < sections.length; i++) {
            final int target = sections[i];
            boolean selected = section == target
                    || (target == UiPrefs.SECTION_SETTINGS
                            && section == UiPrefs.SECTION_RULES);
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(selected ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(10), dp(8), dp(10), dp(8));
            if (selected) {
                GradientDrawable sel = new GradientDrawable();
                sel.setColor(surface2);
                sel.setCornerRadius(dp(24));
                item.setBackground(sel);
                TextView label = text(labels[i], 14, textColor, true);
                label.setSingleLine(true);
                label.setEllipsize(TextUtils.TruncateAt.END);
                label.setPadding(dp(6), 0, 0, 0);
                item.addView(label);
            }
            item.addView(new IconView(this, icons[i],
                    selected ? textColor : mutedColor, dp(22)));
            item.setContentDescription(labels[i]);
            item.setOnClickListener(v -> showSection(target, true));
            item.setMinimumWidth(0);
            navBar.addView(item, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
    }

    private void showSection(int target, boolean animate) {
        if (!UiPrefs.isValidSection(target)) target = UiPrefs.SECTION_HOME;
        section = target;
        // تصفير المراجع الديناميكية
        statusView = statsView = errorView = blockedNum = allowedNum = null;
        toggleButton = quickNormalButton = null;
        logContainer = null; logSearchInput = null;
        listsSummaryView = null; updateListsButton = null;
        dnsCurrentView = null; dnsOptionButtons.clear(); dnsOptionIps.clear();
        learnSummaryView = null;
        lastLogSerialized = null; lastLogKey = null;

        contentRoot.removeAllViews();
        switch (section) {
            case UiPrefs.SECTION_LOG: buildLogSection(); break;
            case UiPrefs.SECTION_DNS: buildDnsSection(); break;
            case UiPrefs.SECTION_LISTS: buildListsSection(); break;
            case UiPrefs.SECTION_RULES: buildRulesSection(); break;
            case UiPrefs.SECTION_SETTINGS: buildSettingsSection(); break;
            default: buildHomeSection();
        }
        buildNav();
        scrollView.scrollTo(0, 0);
        if (animate && ui.smoothMotion) {
            contentRoot.setAlpha(0f);
            contentRoot.setTranslationY(dp(14));
            contentRoot.animate().alpha(1f).translationY(0f).setDuration(220).start();
        } else {
            contentRoot.setAlpha(1f);
            contentRoot.setTranslationY(0f);
        }
        refresh();
    }

    // ---------- الرئيسية ----------

    private void buildHomeSection() {
        // شريط علوي مستدير كما في الصور
        LinearLayout topPill = pillBar();
        topPill.addView(iconBadge(IconView.SHIELD, accent, onAccent));
        TextView pillTitle = text("مصفاة بيروس المحلية", 17, textColor, true);
        pillTitle.setPadding(dp(10), 0, 0, 0);
        topPill.addView(pillTitle, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        topPill.addView(chipLabel("v5", surface2, mutedColor));
        contentRoot.addView(topPill);

        // بطاقة مميزة كبيرة: حالة الحماية
        BlobCard hero = colorCard(C_GREEN, 30);
        LinearLayout heroBody = hero.body;
        heroBody.addView(iconBadge(IconView.SHIELD,
                Color.argb(70, 255, 255, 255), ON_COLOR));
        statusView = text("", 24, ON_COLOR, true);
        statusView.setPadding(0, pad(14), 0, 0);
        heroBody.addView(statusView);
        statsView = text("", 15, ON_COLOR_MUTED, false);
        statsView.setPadding(0, pad(6), 0, pad(14));
        heroBody.addView(statsView);
        toggleButton = pillButton("", true);
        toggleButton.setOnClickListener(v -> toggleProtection());
        heroBody.addView(toggleButton);
        errorView = text("", 14, Color.rgb(255, 200, 200), false);
        errorView.setPadding(0, pad(10), 0, 0);
        heroBody.addView(errorView);
        addCard(hero);

        // أوضاع التصفية شرائح مستديرة
        contentRoot.addView(sectionTitle("وضع التصفية"));
        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] modeLabels = {"العادي", "التعلم", "الصارم"};
        for (int i = 0; i < 3; i++) {
            final int mode = i;
            Button b = chip(modeLabels[i], false);
            b.setOnClickListener(v -> requestMode(mode));
            modeChips[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.setMarginStart(dp(8));
            modeRow.addView(b, lp);
        }
        contentRoot.addView(modeRow);
        TextView modeNote = text(
                "العادي: قوائم الحجب فقط. التعلم: يجمع النطاقات المستعملة لمراجعتها واعتمادها. "
                + "الصارم: منع افتراضي، لا يمر إلا المسموح صراحة أو الأساسي الحذر، فيحجب حتى "
                + "شبكات إعلانات جديدة، لكن تطبيقات ستتعطل أولاً وتحتاج سماحاً من السجل.",
                13, mutedColor, false);
        modeNote.setPadding(0, pad(10), 0, 0);
        contentRoot.addView(modeNote);
        quickNormalButton = pillButton("عودة سريعة إلى الوضع العادي", false);
        quickNormalButton.setOnClickListener(v -> setMode(DnsLogic.MODE_NORMAL));
        LinearLayout.LayoutParams qLp = matchWrap();
        qLp.topMargin = pad(10);
        contentRoot.addView(quickNormalButton, qLp);

        // عدّادات
        LinearLayout counters = twoColRow();
        BlobCard blockedCard = colorCard(C_RED, 28);
        blockedCard.body.addView(iconBadge(IconView.BAN,
                Color.argb(70, 255, 255, 255), ON_COLOR));
        blockedNum = text("0", 30, ON_COLOR, true);
        blockedNum.setPadding(0, pad(10), 0, 0);
        blockedCard.body.addView(blockedNum);
        blockedCard.body.addView(text("طلبات محجوبة", 14, ON_COLOR_MUTED, false));
        BlobCard allowedCard = colorCard(C_TEAL, 28);
        allowedCard.body.addView(iconBadge(IconView.CHECK,
                Color.argb(70, 255, 255, 255), ON_COLOR));
        allowedNum = text("0", 30, ON_COLOR, true);
        allowedNum.setPadding(0, pad(10), 0, 0);
        allowedCard.body.addView(allowedNum);
        allowedCard.body.addView(text("طلبات مسموحة", 14, ON_COLOR_MUTED, false));
        addToRow(counters, blockedCard, true);
        addToRow(counters, allowedCard, false);
        addCardRow(counters);

        // بطاقات ملونة للأقسام كما في الصور
        contentRoot.addView(sectionTitle("الأقسام"));
        LinearLayout row1 = twoColRow();
        addToRow(row1, navColorCard(C_PURPLE, IconView.LIST, "سجل الطلبات",
                "تشخيص المسموح والمحجوب", UiPrefs.SECTION_LOG), true);
        addToRow(row1, navColorCard(C_TEAL, IconView.WIFI, "خادم DNS",
                "العلوي والرازبيري المحلي", UiPrefs.SECTION_DNS), false);
        addCardRow(row1);
        LinearLayout row2 = twoColRow();
        addToRow(row2, navColorCard(C_BLUE, IconView.LAYERS, "قوائم الحجب",
                "مصادر Pi-hole وغيرها", UiPrefs.SECTION_LISTS), true);
        addToRow(row2, navColorCard(C_BROWN, IconView.SLIDERS, "السماح والحجب",
                "استثناءات وحجب يدوي", UiPrefs.SECTION_RULES), false);
        addCardRow(row2);

        BlobCard appearance = colorCard(C_MAGENTA, 30);
        appearance.body.addView(iconBadge(IconView.PALETTE,
                Color.argb(70, 255, 255, 255), ON_COLOR));
        TextView apTitle = text("الشكل والمظهر", 21, ON_COLOR, true);
        apTitle.setPadding(0, pad(14), 0, 0);
        appearance.body.addView(apTitle);
        appearance.body.addView(text("المظهر، اللون، الحركة والكثافة وحجم الخط",
                14, ON_COLOR_MUTED, false));
        LinearLayout dots = new LinearLayout(this);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setPadding(0, pad(12), 0, 0);
        for (int c : UiPrefs.ACCENTS) {
            View dot = new View(this);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(c);
            d.setStroke(dp(2), Color.argb(120, 0, 0, 0));
            dot.setBackground(d);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(30), dp(30));
            dlp.setMarginEnd(dp(-8));
            dots.addView(dot, dlp);
        }
        appearance.body.addView(dots);
        appearance.setOnClickListener(v -> showSection(UiPrefs.SECTION_SETTINGS, true));
        addCard(appearance);

        BlobCard info = surfaceCard();
        info.body.addView(text("ماذا تفعل هذه المصفاة؟", 17, textColor, true));
        info.body.addView(text(
                "تعترض طلبات DNS فقط داخل VPN محلي على هاتفك، وتحجب نطاقات الإعلانات والتتبع، "
                + "وتمرر بقية الطلبات إلى خادم DNS الذي تختاره. بقية حركة الإنترنت لا تمر داخل النفق أصلاً.\n\n"
                + "لا شهادة CA، لا فك لتشفير HTTPS، لا قراءة لمحتوى اتصالاتك.\n\n"
                + "بصراحة: لا تحجب إعلانات يوتيوب ولا إعلانات نطاق الموقع نفسه، وبعض التطبيقات "
                + "تستعمل DNS مشفراً خاصاً بها فتتجاوزها. قبل التشغيل أوقف AdGuard القديم أو أي VPN "
                + "آخر، لأن أندرويد يسمح بـVPN واحد فقط.",
                14, mutedColor, false));
        addCard(info);
    }

    private BlobCard navColorCard(int color, int icon, String title, String subtitle,
                                  int target) {
        BlobCard card = colorCard(color, 28);
        card.body.addView(iconBadge(icon, Color.argb(70, 255, 255, 255), ON_COLOR));
        TextView t = text(title, 19, ON_COLOR, true);
        t.setPadding(0, pad(26), 0, 0);
        card.body.addView(t);
        card.body.addView(text(subtitle, 13, ON_COLOR_MUTED, false));
        card.setOnClickListener(v -> showSection(target, true));
        return card;
    }

    // ---------- سجل الطلبات ----------

    private void buildLogSection() {
        contentRoot.addView(bigTitle("سجل الطلبات", "تشخيص المسموح والمحجوب محلياً على هاتفك فقط"));

        // شريط بحث علوي مستدير كما في الصور
        LinearLayout searchBar = pillBar();
        searchBar.addView(iconBadge(IconView.SEARCH, accent, onAccent));
        logSearchInput = new EditText(this);
        logSearchInput.setHint("ابحث في السجل عن نطاق…");
        logSearchInput.setHintTextColor(mutedColor);
        logSearchInput.setTextColor(textColor);
        logSearchInput.setTextSize(16 * UiPrefs.fontScale(ui.font));
        logSearchInput.setSingleLine(true);
        logSearchInput.setBackgroundColor(Color.TRANSPARENT);
        logSearchInput.setText(logQuery);
        logSearchInput.setSelection(logQuery.length());
        logSearchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence c, int a, int b, int d) {
                logQuery = c.toString();
                lastLogSerialized = null;
                refreshLog();
            }
            @Override public void afterTextChanged(Editable e) {}
        });
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        sLp.setMarginStart(dp(10));
        searchBar.addView(logSearchInput, sLp);
        contentRoot.addView(searchBar);

        LinearLayout filters = new LinearLayout(this);
        filters.setOrientation(LinearLayout.HORIZONTAL);
        filters.setPadding(0, pad(14), 0, pad(6));
        String[] labels = {"الكل", "محجوب", "مسموح", "صارم"};
        for (int i = 0; i < labels.length; i++) {
            final int f = i;
            Button b = chip(labels[i], logFilter == f);
            b.setOnClickListener(v -> {
                logFilter = f;
                for (int j = 0; j < logFilterChips.length; j++) {
                    if (logFilterChips[j] != null) styleChip(logFilterChips[j], logFilter == j);
                }
                lastLogSerialized = null;
                refreshLog();
            });
            logFilterChips[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.setMarginStart(dp(8));
            filters.addView(b, lp);
        }
        contentRoot.addView(filters);

        TextView hint = text(
                "لتشخيص إعلان IPTV: امسح السجل، افتح تطبيق IPTV حتى يظهر الإعلان، "
                + "ثم انسخ السجل أو شاركه لنا. الطلبات المكررة تُجمع في بطاقة واحدة "
                + "بعدّاد مثل ×4 وآخر وقت. من كل بطاقة تستطيع الحجب أو الاستثناء، "
                + "وزر «سماح» يعني السماح بالنطاق في الوضع الصارم.",
                13, mutedColor, false);
        hint.setPadding(0, pad(6), 0, pad(12));
        contentRoot.addView(hint);

        logContainer = new LinearLayout(this);
        logContainer.setOrientation(LinearLayout.VERTICAL);
        contentRoot.addView(logContainer);

        LinearLayout actions = twoColRow();
        Button copy = pillButton("نسخ السجل", false);
        copy.setOnClickListener(v -> copyLog());
        Button share = pillButton("مشاركة كنص", false);
        share.setOnClickListener(v -> shareLog());
        addToRow(actions, copy, true);
        addToRow(actions, share, false);
        addCardRow(actions);
        Button clear = pillButton("مسح السجل والإحصاءات", false);
        clear.setOnClickListener(v -> {
            Store.prefs(this).edit()
                    .putString(Store.KEY_RECENT_BLOCKED, "")
                    .putString(Store.KEY_QUERY_LOG, "")
                    .putLong(Store.KEY_BLOCKED_COUNT, 0)
                    .putLong(Store.KEY_ALLOWED_COUNT, 0)
                    .apply();
            lastLogSerialized = null;
            toast("مُسح السجل");
            refresh();
        });
        contentRoot.addView(clear);
    }

    // ---------- خادم DNS ----------

    private void buildDnsSection() {
        contentRoot.addView(bigTitle("خادم DNS", "الطلبات المسموحة تُمرَّر إلى هذا الخادم"));

        BlobCard current = colorCard(C_TEAL, 30);
        current.body.addView(iconBadge(IconView.WIFI,
                Color.argb(70, 255, 255, 255), ON_COLOR));
        TextView curTitle = text("الخادم الحالي", 15, ON_COLOR_MUTED, false);
        curTitle.setPadding(0, pad(14), 0, 0);
        current.body.addView(curTitle);
        dnsCurrentView = text("", 26, ON_COLOR, true);
        dnsCurrentView.setTextDirection(View.TEXT_DIRECTION_LTR);
        dnsCurrentView.setGravity(Gravity.START);
        current.body.addView(dnsCurrentView);
        addCard(current);

        contentRoot.addView(sectionTitle("خوادم جاهزة"));
        String[][] options = {
                {"1.1.1.1", "Cloudflare", "افتراضي سريع"},
                {"9.9.9.9", "Quad9", "يحجب النطاقات الضارة"},
                {"94.140.14.14", "AdGuard DNS", "تصفية إعلانات إضافية"},
                {"8.8.8.8", "Google", "خادم جوجل العام"},
        };
        for (String[] opt : options) {
            Button b = pillButton(opt[1] + "  •  " + opt[0] + "\n" + opt[2], false);
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setOnClickListener(v -> setUpstream(opt[0]));
            dnsOptionButtons.add(b);
            dnsOptionIps.add(opt[0]);
            LinearLayout.LayoutParams lp = matchWrap();
            lp.bottomMargin = pad(10);
            contentRoot.addView(b, lp);
        }

        BlobCard pi = colorCard(C_BROWN, 30);
        pi.body.addView(iconBadge(IconView.GLOBE,
                Color.argb(70, 255, 255, 255), ON_COLOR));
        TextView piTitle = text("سيرفرك المحلي على الرازبيري", 20, ON_COLOR, true);
        piTitle.setPadding(0, pad(14), 0, 0);
        pi.body.addView(piTitle);
        pi.body.addView(text(
                "إن شغّلت Pi-hole أو AdGuard Home على Raspberry Pi في بيتك، اكتب عنوانه المحلي "
                + "هنا مثل 192.168.178.50، وستمرر المصفاة الطلبات إليه ليتولى هو التصفية. "
                + "خارج البيت لن يصل الهاتف إليه، فارجع عندها إلى أحد الخوادم أعلاه.",
                14, ON_COLOR_MUTED, false));
        EditText custom = inputOnColor("عنوان IP محلي، مثال 192.168.178.50");
        LinearLayout.LayoutParams cLp = matchWrap();
        cLp.topMargin = pad(12);
        cLp.bottomMargin = pad(10);
        pi.body.addView(custom, cLp);
        Button saveCustom = pillButton("استعمال هذا العنوان", true);
        saveCustom.setOnClickListener(v -> {
            String ip = custom.getText().toString().trim();
            if (!DnsLogic.isIpLiteral(ip)) {
                toast("اكتب عنوان IP صحيحاً، مثال 192.168.178.50");
                return;
            }
            setUpstream(ip);
        });
        pi.body.addView(saveCustom);
        addCard(pi);
    }

    // ---------- قوائم الحجب ----------

    private void buildListsSection() {
        contentRoot.addView(bigTitle("قوائم الحجب", "مصادر جاهزة تتجدد عبر HTTPS وتُدمج على هاتفك"));

        BlobCard summary = colorCard(C_BLUE, 30);
        summary.body.addView(iconBadge(IconView.LAYERS,
                Color.argb(70, 255, 255, 255), ON_COLOR));
        listsSummaryView = text("", 16, ON_COLOR, false);
        listsSummaryView.setPadding(0, pad(14), 0, 0);
        summary.body.addView(listsSummaryView);
        addCard(summary);

        contentRoot.addView(sectionTitle("المصادر"));
        SharedPreferences p = Store.prefs(this);
        String sourcesSummary = p.getString(Store.KEY_SOURCES_SUMMARY, "");
        for (Blocklists.Source source : Blocklists.UPDATE_SOURCES) {
            contentRoot.addView(sourceRow(source.name,
                    countFromSummary(sourcesSummary, source.name)));
        }
        contentRoot.addView(sourceRow(Blocklists.FIREBOG_NAME,
                p.getBoolean(Store.KEY_FIREBOG, false)
                        ? countFromSummary(sourcesSummary, "Firebog:")
                        : "اختيارية، مطفأة"));

        updateListsButton = pillButton("تحديث قوائم الحجب من الإنترنت", true);
        updateListsButton.setOnClickListener(v -> updateBlocklists(updateListsButton));
        LinearLayout.LayoutParams uLp = matchWrap();
        uLp.topMargin = pad(8);
        uLp.bottomMargin = pad(12);
        contentRoot.addView(updateListsButton, uLp);

        boolean firebogOn = p.getBoolean(Store.KEY_FIREBOG, false);
        Button firebogTile = quickTile("قوائم Firebog الموصى بها",
                firebogOn ? "تشغيل" : "إيقاف", firebogOn);
        firebogTile.setOnClickListener(v -> {
            boolean next = !Store.prefs(this).getBoolean(Store.KEY_FIREBOG, false);
            Store.prefs(this).edit().putBoolean(Store.KEY_FIREBOG, next).apply();
            toast(next
                    ? "ستُضمَّن قوائم Firebog في التحديث التالي. حدّث القوائم لتفعيلها."
                    : "لن تُضمَّن قوائم Firebog. حدّث القوائم لإزالتها من المدمجة.");
            showSection(UiPrefs.SECTION_LISTS, false);
        });
        contentRoot.addView(firebogTile);

        BlobCard note = surfaceCard();
        note.body.addView(text(
                "قائمة StevenBlack هي قائمة Pi-hole الافتراضية وتتجدد من GitHub. "
                + "أما HaGeZi وFirebog فمشاريع مجتمعية مشهورة مع Pi-hole وليست قوائم Pi-hole "
                + "الرسمية. قوائم Firebog كثيرة وقد تكسر خدمات، لذلك هي اختيارية ومطفأة افتراضياً.\n\n"
                + "كل المصادر عبر HTTPS فقط، بحدود حجم آمنة، وتُحفظ على هاتفك فقط. "
                + "إن فشل أي مصدر أساسي تبقى القائمة القديمة كما هي.",
                14, mutedColor, false));
        LinearLayout.LayoutParams nLp = matchWrap();
        nLp.topMargin = pad(14);
        contentRoot.addView(note, nLp);
    }

    private View sourceRow(String name, String count) {
        BlobCard row = surfaceCard();
        row.body.setPadding(pad(18), pad(14), pad(18), pad(14));
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView nameView = text(name, 15, textColor, true);
        line.addView(nameView, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        line.addView(chipLabel(count, surface2, mutedColor));
        row.body.addView(line);
        LinearLayout.LayoutParams lp = matchWrap();
        lp.bottomMargin = pad(10);
        row.setLayoutParams(lp);
        return row;
    }

    private static String countFromSummary(String summary, String prefix) {
        if (summary == null || summary.isEmpty()) return "لم تُحدَّث بعد";
        long total = 0;
        boolean found = false;
        for (String line : summary.split("\n")) {
            if (line.startsWith(prefix)) {
                found = true;
                for (String token : line.split("[^0-9]+")) {
                    if (!token.isEmpty()) {
                        try { total += Long.parseLong(token); } catch (Exception ignored) {}
                        break;
                    }
                }
            }
        }
        return found ? total + " نطاقاً" : "—";
    }

    // ---------- السماح والحجب ----------

    private void buildRulesSection() {
        contentRoot.addView(bigTitle("السماح والحجب",
                "قوائمك اليدوية واعتماد النطاقات المتعلمة"));

        BlobCard learn = colorCard(C_MAGENTA, 30);
        learn.body.addView(iconBadge(IconView.CHECK,
                Color.argb(70, 255, 255, 255), ON_COLOR));
        TextView learnTitle = text("النطاقات المتعلمة", 20, ON_COLOR, true);
        learnTitle.setPadding(0, pad(14), 0, 0);
        learn.body.addView(learnTitle);
        learnSummaryView = text("", 15, ON_COLOR_MUTED, false);
        learn.body.addView(learnSummaryView);
        Button approve = pillButton("اعتماد النطاقات المتعلمة", true);
        approve.setOnClickListener(v -> reviewLearned());
        LinearLayout.LayoutParams aLp = matchWrap();
        aLp.topMargin = pad(12);
        aLp.bottomMargin = pad(10);
        learn.body.addView(approve, aLp);
        Button clearCandidates = pillButton("مسح المتعلمة غير المعتمدة", false);
        clearCandidates.setOnClickListener(v -> {
            Store.saveDomainSet(this, Store.KEY_LEARNED_CANDIDATES, new HashSet<>());
            reloadService();
            toast("مُسحت النطاقات المتعلمة غير المعتمدة");
            showSection(UiPrefs.SECTION_RULES, false);
        });
        learn.body.addView(clearCandidates);
        addCard(learn);

        domainListCard("سماح صريح في الوضع الصارم", C_GREEN,
                Store.strictAllowlist(this), Store.KEY_STRICT_ALLOW,
                "لا سماح صريح بعد. اسمح بنطاق من السجل عند تعطل قناة أو تطبيق.",
                false);
        domainListCard("معتمدة من التعلم للصارم", C_TEAL,
                Store.learnedAllowlist(this), Store.KEY_LEARNED_ALLOW,
                "لا نطاقات معتمدة بعد. فعّل وضع التعلم ثم اعتمد من البطاقة أعلاه.",
                false);
        domainListCard("استثناءات لا تُحجب أبداً", C_BLUE,
                Store.allowlist(this), Store.KEY_ALLOW,
                "لا استثناءات.", true);
        domainListCard("حجب يدوي", C_RED,
                Store.manualBlocklist(this), Store.KEY_MANUAL_BLOCK,
                "لا حجب يدوي.", true);
    }

    private void domainListCard(String title, int color, Set<String> domains,
                                String key, String emptyText, boolean canAdd) {
        BlobCard card = surfaceCard();
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(iconBadge(IconView.SLIDERS, color, ON_COLOR));
        TextView t = text(title, 17, textColor, true);
        t.setPadding(dp(10), 0, 0, 0);
        head.addView(t, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(chipLabel(Integer.toString(domains.size()), surface2, mutedColor));
        card.body.addView(head);

        if (canAdd) {
            boolean isAllow = Store.KEY_ALLOW.equals(key);
            EditText input = input(isAllow ? "مثال example.com" : "مثال ads.example.com");
            LinearLayout.LayoutParams iLp = matchWrap();
            iLp.topMargin = pad(12);
            iLp.bottomMargin = pad(10);
            card.body.addView(input, iLp);
            Button add = pillButton(isAllow ? "إضافة إلى الاستثناءات" : "إضافة إلى الحجب اليدوي",
                    false);
            add.setOnClickListener(v -> {
                String domain = DnsLogic.normalize(input.getText().toString());
                if (!DnsLogic.isValidDomain(domain)) {
                    toast("اكتب اسم نطاق صحيحاً، مثال example.com");
                    return;
                }
                Set<String> set = isAllow ? Store.allowlist(this)
                        : Store.manualBlocklist(this);
                set.add(domain);
                Store.saveDomainSet(this, key, set);
                reloadService();
                toast(isAllow ? "أُضيف إلى الاستثناءات: " + domain : "سيُحجب: " + domain);
                showSection(UiPrefs.SECTION_RULES, false);
            });
            card.body.addView(add);
        }

        List<String> sorted = DnsLogic.sorted(domains);
        if (sorted.isEmpty()) {
            TextView empty = text(emptyText, 14, mutedColor, false);
            empty.setPadding(0, pad(12), 0, 0);
            card.body.addView(empty);
        } else {
            int shown = Math.min(sorted.size(), 100);
            for (int i = 0; i < shown; i++) {
                String entry = sorted.get(i);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                GradientDrawable rowBg = new GradientDrawable();
                rowBg.setColor(surface2);
                rowBg.setCornerRadius(dp(18));
                row.setBackground(rowBg);
                row.setPadding(dp(14), pad(8), dp(8), pad(8));
                String label = entry.startsWith("=")
                        ? entry.substring(1) + "  (نفسه فقط)" : entry;
                TextView domainView = text(label, 14, textColor, false);
                domainView.setSingleLine(true);
                domainView.setEllipsize(TextUtils.TruncateAt.END);
                domainView.setTextDirection(View.TEXT_DIRECTION_LTR);
                domainView.setGravity(Gravity.START);
                row.addView(domainView, new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                Button del = chip("حذف", false);
                del.setTextSize(13 * UiPrefs.fontScale(ui.font));
                del.setOnClickListener(v -> {
                    Set<String> set = new HashSet<>(domains);
                    set.remove(entry);
                    Store.saveDomainSet(this, key, set);
                    reloadService();
                    toast("حُذف: " + entry.replace("=", ""));
                    showSection(UiPrefs.SECTION_RULES, false);
                });
                row.addView(del);
                LinearLayout.LayoutParams rLp = matchWrap();
                rLp.topMargin = pad(8);
                card.body.addView(row, rLp);
            }
            if (sorted.size() > shown) {
                TextView more = text("يُعرض " + shown + " من " + sorted.size() + " نطاقاً.",
                        13, mutedColor, false);
                more.setPadding(0, pad(10), 0, 0);
                card.body.addView(more);
            }
            Button clearAll = pillButton("مسح الكل", false);
            clearAll.setOnClickListener(v -> {
                Store.saveDomainSet(this, key, new HashSet<>());
                reloadService();
                toast("مُسحت القائمة");
                showSection(UiPrefs.SECTION_RULES, false);
            });
            LinearLayout.LayoutParams clLp = matchWrap();
            clLp.topMargin = pad(12);
            card.body.addView(clearAll, clLp);
        }
        addCard(card);
    }

    // ---------- الإعدادات والمظهر ----------

    private void buildSettingsSection() {
        contentRoot.addView(bigTitle("الإعدادات", "مصفاة بيروس المحلية v5 • المظهر والتحكم"));

        contentRoot.addView(sectionTitle("المفاتيح السريعة"));
        boolean autostart = Store.prefs(this).getBoolean(Store.KEY_AUTOSTART, false);
        LinearLayout r1 = twoColRow();
        Button themeTile = quickTile("المظهر", UiPrefs.themeNameAr(ui.theme), false);
        themeTile.setOnClickListener(v -> {
            ui.theme = (ui.theme + 1) % 3;
            saveUiAndRebuild();
        });
        Button motionTile = quickTile("حركة سلسة",
                ui.smoothMotion ? "تشغيل" : "إيقاف", ui.smoothMotion);
        motionTile.setOnClickListener(v -> {
            ui.smoothMotion = !ui.smoothMotion;
            saveUiAndRebuild();
        });
        addToRow(r1, themeTile, true);
        addToRow(r1, motionTile, false);
        addCardRow(r1);

        LinearLayout r2 = twoColRow();
        Button compactTile = quickTile("مضغوط",
                ui.density == UiPrefs.DENSITY_COMPACT ? "تشغيل" : "إيقاف",
                ui.density == UiPrefs.DENSITY_COMPACT);
        compactTile.setOnClickListener(v -> {
            ui.density = ui.density == UiPrefs.DENSITY_COMPACT
                    ? UiPrefs.DENSITY_COMFORTABLE : UiPrefs.DENSITY_COMPACT;
            saveUiAndRebuild();
        });
        Button fontTile = quickTile("حجم الخط", UiPrefs.FONT_NAMES[ui.font], false);
        fontTile.setOnClickListener(v -> {
            ui.font = (ui.font + 1) % UiPrefs.FONT_SCALES.length;
            saveUiAndRebuild();
        });
        addToRow(r2, compactTile, true);
        addToRow(r2, fontTile, false);
        addCardRow(r2);

        LinearLayout r3 = twoColRow();
        Button bootTile = quickTile("التشغيل التلقائي",
                autostart ? "تشغيل" : "إيقاف", autostart);
        bootTile.setOnClickListener(v -> {
            boolean next = !Store.prefs(this).getBoolean(Store.KEY_AUTOSTART, false);
            Store.prefs(this).edit().putBoolean(Store.KEY_AUTOSTART, next).apply();
            toast(next
                    ? "ستعمل الحماية بعد الإقلاع إن منحتها إذن VPN مرة واحدة"
                    : "أُوقف التشغيل التلقائي بعد الإقلاع");
            saveUiAndRebuild();
        });
        Button notifTile = quickTile("إشعارات مفصلة",
                ui.detailedNotifications ? "تشغيل" : "إيقاف", ui.detailedNotifications);
        notifTile.setOnClickListener(v -> {
            ui.detailedNotifications = !ui.detailedNotifications;
            Store.saveUiSettings(this, ui);
            reloadService();
            toast(ui.detailedNotifications
                    ? "إشعار الحماية سيبين الوضع والتفاصيل"
                    : "إشعار الحماية سيكون مختصراً");
            saveUiAndRebuild();
        });
        addToRow(r3, bootTile, true);
        addToRow(r3, notifTile, false);
        addCardRow(r3);

        // بطاقة الشكل والمظهر الملونة كما في الصور
        BlobCard appearance = colorCard(C_PURPLE, 30);
        appearance.body.addView(iconBadge(IconView.PALETTE,
                Color.argb(70, 255, 255, 255), ON_COLOR));
        TextView apTitle = text("الشكل والمظهر", 22, ON_COLOR, true);
        apTitle.setPadding(0, pad(14), 0, 0);
        appearance.body.addView(apTitle);
        appearance.body.addView(text("المظهر، اللون الأساسي، الخط، الحركة والكثافة",
                14, ON_COLOR_MUTED, false));

        appearance.body.addView(colorLabel("المظهر"));
        LinearLayout themeRow = new LinearLayout(this);
        themeRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            final int theme = i;
            Button b = chip(UiPrefs.themeNameAr(i), ui.theme == i);
            b.setOnClickListener(v -> { ui.theme = theme; saveUiAndRebuild(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.setMarginStart(dp(8));
            themeRow.addView(b, lp);
        }
        appearance.body.addView(themeRow);

        appearance.body.addView(colorLabel("اللون الأساسي: "
                + UiPrefs.ACCENT_NAMES[ui.accent]));
        LinearLayout dots = new LinearLayout(this);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < UiPrefs.ACCENTS.length; i++) {
            final int index = i;
            View dot = new View(this);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(UiPrefs.ACCENTS[i]);
            d.setStroke(dp(ui.accent == i ? 3 : 1),
                    ui.accent == i ? Color.WHITE : Color.argb(120, 0, 0, 0));
            dot.setBackground(d);
            dot.setContentDescription(UiPrefs.ACCENT_NAMES[i]);
            dot.setOnClickListener(v -> { ui.accent = index; saveUiAndRebuild(); });
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(36), dp(36));
            if (i < UiPrefs.ACCENTS.length - 1) dlp.setMarginEnd(dp(8));
            dots.addView(dot, dlp);
        }
        appearance.body.addView(dots);

        appearance.body.addView(colorLabel("الكثافة"));
        LinearLayout densityRow = new LinearLayout(this);
        densityRow.setOrientation(LinearLayout.HORIZONTAL);
        Button comfy = chip("مريحة", ui.density == UiPrefs.DENSITY_COMFORTABLE);
        comfy.setOnClickListener(v -> {
            ui.density = UiPrefs.DENSITY_COMFORTABLE; saveUiAndRebuild();
        });
        Button compact = chip("مضغوطة", ui.density == UiPrefs.DENSITY_COMPACT);
        compact.setOnClickListener(v -> {
            ui.density = UiPrefs.DENSITY_COMPACT; saveUiAndRebuild();
        });
        densityRow.addView(comfy, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams compLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        compLp.setMarginStart(dp(8));
        densityRow.addView(compact, compLp);
        appearance.body.addView(densityRow);

        appearance.body.addView(colorLabel("حجم الخط"));
        LinearLayout fontRow = new LinearLayout(this);
        fontRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < UiPrefs.FONT_NAMES.length; i++) {
            final int index = i;
            Button b = chip(UiPrefs.FONT_NAMES[i], ui.font == i);
            b.setOnClickListener(v -> { ui.font = index; saveUiAndRebuild(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.setMarginStart(dp(8));
            fontRow.addView(b, lp);
        }
        appearance.body.addView(fontRow);
        addCard(appearance);

        contentRoot.addView(sectionTitle("كل شيء آخر"));
        LinearLayout row1 = twoColRow();
        addToRow(row1, navColorCard(C_TEAL, IconView.WIFI, "خادم DNS",
                "العلوي والرازبيري", UiPrefs.SECTION_DNS), true);
        addToRow(row1, navColorCard(C_PURPLE, IconView.LIST, "سجل الطلبات",
                "تشخيص ونسخ ومشاركة", UiPrefs.SECTION_LOG), false);
        addCardRow(row1);
        LinearLayout row2 = twoColRow();
        addToRow(row2, navColorCard(C_BLUE, IconView.LAYERS, "قوائم الحجب",
                "مصادر وتحديث", UiPrefs.SECTION_LISTS), true);
        addToRow(row2, navColorCard(C_BROWN, IconView.SLIDERS, "السماح والحجب",
                "استثناءات وحجب يدوي", UiPrefs.SECTION_RULES), false);
        addCardRow(row2);

        BlobCard about = surfaceCard();
        about.body.addView(text("عن المصفاة وحدودها", 17, textColor, true));
        about.body.addView(text(
                "تصفية DNS محلية فقط: لا شهادة CA، لا فك HTTPS، لا قراءة محتوى، "
                + "ولا إعلانات ولا تتبع داخل هذا التطبيق.\n\n"
                + "لا تحجب إعلانات يوتيوب ولا إعلانات نطاق الموقع نفسه، وبعض التطبيقات "
                + "تستعمل DNS مشفراً خاصاً بها فتتجاوزها. التشغيل التلقائي يعمل فقط بعد "
                + "منح إذن VPN مرة واحدة، وقد يمنعه النظام أحياناً.\n\n"
                + "الإصدار 5.0 التجريبي • صُنع من الصفر لمو",
                14, mutedColor, false));
        addCard(about);
    }

    private TextView colorLabel(String label) {
        TextView t = text(label, 14, ON_COLOR_MUTED, true);
        t.setPadding(0, pad(16), 0, pad(8));
        return t;
    }

    // ---------- الأفعال ----------

    private void toggleProtection() {
        if (FilterVpnService.running) {
            startService(new Intent(this, FilterVpnService.class)
                    .setAction(FilterVpnService.ACTION_STOP));
            handler.postDelayed(this::refresh, 400);
            return;
        }
        Intent prepare = VpnService.prepare(this);
        if (prepare != null) {
            startActivityForResult(prepare, REQ_VPN);
        } else {
            startFilterService();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VPN) {
            if (resultCode == RESULT_OK) startFilterService();
            else toast("لم يُمنح إذن VPN، فلا تستطيع المصفاة العمل");
        }
    }

    private void startFilterService() {
        Intent svc = new Intent(this, FilterVpnService.class)
                .setAction(FilterVpnService.ACTION_START);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc);
        else startService(svc);
        handler.postDelayed(this::refresh, 600);
    }

    private void requestMode(int mode) {
        if (mode == Store.mode(this)) {
            toast("أنت في " + DnsLogic.modeNameAr(mode) + " أصلاً");
            return;
        }
        if (mode == DnsLogic.MODE_STRICT) {
            new AlertDialog.Builder(this)
                    .setTitle("تفعيل الوضع الصارم؟")
                    .setMessage("تحذير صريح قبل التفعيل:\n\n"
                            + "• سيُمنع كل نطاق افتراضياً، ولا يمر إلا ما اعتمدته من التعلم "
                            + "أو سمحت به صراحة، إضافة إلى استثناءات أساسية حذرة ونطاقات "
                            + "الشبكة المحلية مثل fritz.box و.local.\n"
                            + "• مواقع وتطبيقات ستتعطل أولاً، وستحتاج السماح بنطاقاتها من السجل.\n"
                            + "• نطاقات قنوات IPTV قد تتغير، فتحتاج سماحاً جديداً من السجل.\n"
                            + "• بعض التطبيقات تستعمل DNS مشفراً خاصاً بها (DoH) فتتجاوز "
                            + "المصفاة أصلاً.\n\n"
                            + "إن انقطع الإنترنت ارجع فوراً إلى الوضع العادي من زر العودة "
                            + "السريعة أو من إشعار الحماية.\n\n"
                            + "الأفضل: شغّل وضع التعلم أولاً، استعمل هاتفك وتطبيق IPTV، "
                            + "اعتمد النطاقات المتعلمة من قسم السماح والحجب، ثم فعّل الصارم.")
                    .setPositiveButton("تفعيل الصارم", (d, w) -> setMode(DnsLogic.MODE_STRICT))
                    .setNegativeButton("إلغاء", null)
                    .show();
            return;
        }
        setMode(mode);
    }

    private void setMode(int mode) {
        Store.saveMode(this, mode);
        reloadService();
        toast("الوضع الآن: " + DnsLogic.modeNameAr(mode)
                + (FilterVpnService.running ? "" : " (سيعمل عند تشغيل الحماية)"));
        refresh();
    }

    private void reviewLearned() {
        Set<String> candidates = Store.learnedCandidates(this);
        if (candidates.isEmpty()) {
            toast("لا نطاقات متعلمة بعد. فعّل وضع التعلم واستعمل هاتفك وتطبيق IPTV أولاً.");
            return;
        }
        toast("جارٍ فحص النطاقات المتعلمة ضد قوائم الحجب…");
        new Thread(() -> {
            Set<String> blocklist = Blocklists.builtin();
            blocklist.addAll(Store.loadDownloaded(this));
            List<String> approvable = DnsLogic.approvableLearned(
                    candidates, blocklist, Store.manualBlocklist(this),
                    Blocklists.defaultAllowlist());
            int excluded = candidates.size() - approvable.size();
            handler.post(() -> showLearnedReview(approvable, excluded));
        }, "beerus-learn-review").start();
    }

    private void showLearnedReview(List<String> approvable, int excluded) {
        if (approvable.isEmpty()) {
            toast("كل النطاقات المتعلمة إما في قوائم الحجب أو أساسية، فلا شيء لاعتماده.");
            return;
        }
        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(18), dp(8), dp(18), dp(8));
        scroll.addView(list);
        CheckBox[] boxes = new CheckBox[approvable.size()];
        for (int i = 0; i < approvable.size(); i++) {
            CheckBox cb = new CheckBox(this);
            cb.setText(approvable.get(i));
            cb.setTextDirection(View.TEXT_DIRECTION_LTR);
            cb.setChecked(true);
            boxes[i] = cb;
            list.addView(cb);
        }
        String msg = "راجع القائمة وألغِ تحديد أي نطاق لا تعرفه.\n"
                + "تنبيه: اعتماد كل شيء قد يعتمد شبكة إعلان مرت أثناء التعلم ولم تكن "
                + "في قوائم الحجب. النطاقات الموجودة في قوائم الحجب لا تُعتمد أبداً"
                + (excluded > 0 ? " (استُبعد " + excluded + " نطاقاً)." : ".");
        new AlertDialog.Builder(this)
                .setTitle("اعتماد النطاقات المتعلمة (" + approvable.size() + ")")
                .setMessage(msg)
                .setView(scroll)
                .setPositiveButton("اعتماد المحدد", (d, w) -> {
                    Set<String> learnedAllow = Store.learnedAllowlist(this);
                    Set<String> candidates = Store.learnedCandidates(this);
                    int approved = 0;
                    for (int i = 0; i < approvable.size(); i++) {
                        if (boxes[i].isChecked()) {
                            learnedAllow.add(approvable.get(i));
                            candidates.remove(approvable.get(i));
                            approved++;
                        }
                    }
                    Store.saveDomainSet(this, Store.KEY_LEARNED_ALLOW, learnedAllow);
                    Store.saveDomainSet(this, Store.KEY_LEARNED_CANDIDATES, candidates);
                    reloadService();
                    toast("اعتُمد " + approved + " نطاقاً لتمر في الوضع الصارم");
                    if (section == UiPrefs.SECTION_RULES) {
                        showSection(UiPrefs.SECTION_RULES, false);
                    } else refresh();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void allowStrictDialog(String domain) {
        String base = DnsLogic.baseDomain(domain);
        new AlertDialog.Builder(this)
                .setTitle("السماح بهذا النطاق في الوضع الصارم")
                .setMessage(domain + "\n\nاختر نطاق السماح:")
                .setPositiveButton("النطاق الأساسي وكل فروعه (" + base + ")",
                        (d, w) -> addStrictAllow(base))
                .setNeutralButton("هذا النطاق نفسه فقط",
                        (d, w) -> addStrictAllow("=" + domain))
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void addStrictAllow(String entry) {
        Set<String> set = Store.strictAllowlist(this);
        set.add(entry);
        Store.saveDomainSet(this, Store.KEY_STRICT_ALLOW, set);
        reloadService();
        toast("سُمح في الوضع الصارم بـ: " + entry.replace("=", ""));
        refresh();
    }

    private void reloadService() {
        if (FilterVpnService.running) {
            startService(new Intent(this, FilterVpnService.class)
                    .setAction(FilterVpnService.ACTION_RELOAD));
        }
    }

    private void setUpstream(String ip) {
        Store.prefs(this).edit().putString(Store.KEY_UPSTREAM, ip).apply();
        Store.bumpConfigVersion(this);
        toast("خادم DNS العلوي الآن: " + ip);
        refresh();
    }

    private void addDomainValue(String domain, String key, boolean isAllow) {
        Set<String> set = isAllow ? Store.allowlist(this) : Store.manualBlocklist(this);
        set.add(domain);
        Store.saveDomainSet(this, key, set);
        reloadService();
        toast(isAllow ? "استُثني النطاق: " + domain : "سيُحجب النطاق: " + domain);
        refresh();
    }

    private List<QueryLog.Entry> currentLog() {
        return QueryLog.parse(Store.prefs(this).getString(Store.KEY_QUERY_LOG, ""));
    }

    private void copyLog() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("سجل مصفاة بيروس",
                    QueryLog.shareText(currentLog())));
            toast("نُسخ السجل، الصقه لنا في المحادثة");
        }
    }

    private void shareLog() {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "سجل مصفاة بيروس المحلية");
        send.putExtra(Intent.EXTRA_TEXT, QueryLog.shareText(currentLog()));
        startActivity(Intent.createChooser(send, "مشاركة السجل"));
    }

    private String fetchText(String url, int maxBytes, long[] totalBytes) throws Exception {
        if (!url.startsWith("https://")) throw new Exception("مصدر غير آمن: " + url);
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "BeerusLocalFilter/5.0");
        int code = conn.getResponseCode();
        if (code != 200) throw new Exception("رد برمز " + code + " من " + url);
        if (!"https".equalsIgnoreCase(conn.getURL().getProtocol())) {
            throw new Exception("تحويل إلى اتصال غير مشفر من " + url);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = conn.getInputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                totalBytes[0] += n;
                if (out.size() > maxBytes) {
                    throw new Exception("مصدر أكبر من الحد المسموح: " + url);
                }
                if (totalBytes[0] > MAX_TOTAL_BYTES) {
                    throw new Exception("مجموع القوائم أكبر من الحد المسموح");
                }
            }
        }
        return out.toString("UTF-8");
    }

    private static String shortSourceName(String url) {
        try {
            URL u = new URL(url);
            String path = u.getPath();
            int slash = path.lastIndexOf('/');
            String tail = slash >= 0 ? path.substring(slash + 1) : path;
            return u.getHost() + (tail.isEmpty() ? "" : "/" + tail);
        } catch (Exception e) {
            return url;
        }
    }

    private void updateBlocklists(Button button) {
        button.setEnabled(false);
        button.setText("جارٍ تنزيل القوائم…");
        boolean firebogEnabled =
                Store.prefs(this).getBoolean(Store.KEY_FIREBOG, false);
        new Thread(() -> {
            String result;
            try {
                List<DnsLogic.ParsedList> parsedLists = new ArrayList<>();
                StringBuilder summary = new StringBuilder();
                long[] totalBytes = {0};
                for (Blocklists.Source source : Blocklists.UPDATE_SOURCES) {
                    String text = fetchText(source.url, MAX_SOURCE_BYTES, totalBytes);
                    DnsLogic.ParsedList parsed = DnsLogic.parseFilterList(text);
                    if (parsed.blocked.size() < 1000) {
                        throw new Exception(source.name + " صغيرة بشكل مريب، لم تُعتمد");
                    }
                    parsedLists.add(parsed);
                    if (summary.length() > 0) summary.append("\n");
                    summary.append(source.name).append(": ")
                            .append(parsed.blocked.size()).append(" نطاقاً");
                }
                int firebogOk = 0;
                int firebogTotal = 0;
                if (firebogEnabled) {
                    String index = fetchText(Blocklists.FIREBOG_TICK_INDEX_URL,
                            64 * 1024, totalBytes);
                    List<String> urls = DnsLogic.parseUrlIndex(index, 40);
                    if (urls.size() < 5) {
                        throw new Exception("فهرس Firebog صغير بشكل مريب، لم يُعتمد");
                    }
                    firebogTotal = urls.size();
                    for (String url : urls) {
                        if (url.contains("firebog.net/hosts/AdguardDNS")) {
                            firebogOk++;
                            continue;
                        }
                        try {
                            String text = fetchText(url, MAX_SOURCE_BYTES, totalBytes);
                            DnsLogic.ParsedList parsed = DnsLogic.parseFilterList(text);
                            if (parsed.blocked.isEmpty()) continue;
                            parsedLists.add(parsed);
                            firebogOk++;
                            summary.append("\nFirebog: ").append(shortSourceName(url))
                                    .append(": ").append(parsed.blocked.size())
                                    .append(" نطاقاً");
                        } catch (Exception skipped) {
                            summary.append("\nFirebog تخطي: ")
                                    .append(shortSourceName(url));
                        }
                    }
                    if (firebogOk < Math.max(5, firebogTotal * 2 / 3)) {
                        throw new Exception("فشل أغلب قوائم Firebog، لم تُعتمد");
                    }
                }
                DnsLogic.ParsedList merged = DnsLogic.mergeParsedLists(parsedLists);
                if (merged.blocked.size() < 50000) {
                    throw new Exception("القائمة المدمجة صغيرة بشكل مريب، لم تُعتمد");
                }
                if (!Store.saveDownloaded(this, merged, summary.toString())) {
                    throw new Exception("تعذر حفظ القوائم على الهاتف");
                }
                result = "حُدثت القوائم: " + merged.blocked.size() + " نطاقاً محجوباً من "
                        + Blocklists.UPDATE_SOURCES.length + " مصادر أساسية"
                        + (firebogEnabled
                                ? " و" + firebogOk + " من " + firebogTotal
                                        + " قائمة Firebog موصى بها" : "")
                        + ".\nالآن امسح الذاكرة المؤقتة لتطبيق IPTV وأغلقه وأعد فتحه لاختبار الإعلانات.";
            } catch (Exception e) {
                result = "فشل التحديث: " + e.getMessage()
                        + "\nبقيت القائمة القديمة كما هي، والمدمجة تعمل.";
            }
            final String msg = result;
            handler.post(() -> {
                toast(msg);
                reloadService();
                if (section == UiPrefs.SECTION_LISTS) {
                    showSection(UiPrefs.SECTION_LISTS, false);
                } else refresh();
            });
        }, "beerus-update").start();
    }

    // ---------- تحديث العرض ----------

    private void refresh() {
        SharedPreferences p = Store.prefs(this);
        boolean running = FilterVpnService.running;
        int currentMode = Store.mode(this);
        long blocked = p.getLong(Store.KEY_BLOCKED_COUNT, 0);
        long allowed = p.getLong(Store.KEY_ALLOWED_COUNT, 0);

        if (statusView != null) {
            statusView.setText(running
                    ? "●  الحماية تعمل" : "○  الحماية متوقفة");
            statsView.setText(DnsLogic.modeNameAr(currentMode)
                    + "  •  خادم DNS: " + Store.upstream(this));
            toggleButton.setText(running ? "إيقاف الحماية" : "تشغيل الحماية");
            String err = p.getString(Store.KEY_LAST_ERROR, "");
            errorView.setText(err == null ? "" : err);
            errorView.setVisibility(err == null || err.isEmpty() ? View.GONE : View.VISIBLE);
            blockedNum.setText(Long.toString(blocked));
            allowedNum.setText(Long.toString(allowed));
            for (int i = 0; i < modeChips.length; i++) {
                if (modeChips[i] != null) styleChip(modeChips[i], i == currentMode);
            }
            if (quickNormalButton != null) {
                quickNormalButton.setVisibility(
                        currentMode == DnsLogic.MODE_NORMAL ? View.GONE : View.VISIBLE);
            }
        }
        if (dnsCurrentView != null) {
            dnsCurrentView.setText(Store.upstream(this));
            for (int i = 0; i < dnsOptionButtons.size(); i++) {
                stylePill(dnsOptionButtons.get(i),
                        dnsOptionIps.get(i).equals(Store.upstream(this)));
            }
        }
        if (listsSummaryView != null) {
            int downloaded = p.getInt(Store.KEY_DOWNLOADED_COUNT, 0);
            int exceptions = p.getInt(Store.KEY_DOWNLOADED_EXCEPTIONS_COUNT, 0);
            long updatedAt = p.getLong(Store.KEY_UPDATED_AT, 0);
            String when = updatedAt > 0
                    ? new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT)
                            .format(new Date(updatedAt))
                    : "لم تُحدَّث بعد";
            listsSummaryView.setText("القائمة المدمجة: " + Blocklists.builtinCount()
                    + " نطاقاً\nالقوائم المنزلة المدمجة: " + downloaded + " نطاقاً"
                    + (exceptions > 0 ? " (و" + exceptions + " استثناء داخلها)" : "")
                    + "\nآخر تحديث: " + when);
        }
        if (learnSummaryView != null) {
            learnSummaryView.setText("بانتظار المراجعة: "
                    + Store.learnedCandidates(this).size()
                    + "\nمعتمدة للصارم: " + Store.learnedAllowlist(this).size()
                    + "  •  سماح صريح: " + Store.strictAllowlist(this).size());
        }
        refreshLog();
    }

    private void refreshLog() {
        if (logContainer == null) return;
        String serialized = Store.prefs(this).getString(Store.KEY_QUERY_LOG, "");
        String key = logFilter + "|" + logQuery.trim();
        if (serialized != null && serialized.equals(lastLogSerialized)
                && key.equals(lastLogKey)) return;
        lastLogSerialized = serialized;
        lastLogKey = key;
        logContainer.removeAllViews();
        List<QueryLog.Entry> searched = QueryLog.search(
                QueryLog.parse(serialized), logQuery);
        List<QueryLog.Entry> entries = new ArrayList<>();
        for (QueryLog.Entry e : searched) {
            if (UiPrefs.logMatches(logFilter, e.blocked, e.reason)) entries.add(e);
        }
        // تجميع المكررات: نطاق وحالة وسبب واحد = بطاقة واحدة بعدّاد وآخر وقت
        List<QueryLog.Group> groups = QueryLog.group(entries);
        if (groups.isEmpty()) {
            LinearLayout empty = plainCard();
            empty.addView(text(logQuery.trim().isEmpty()
                    && logFilter == UiPrefs.LOG_ALL
                    ? "لا طلبات بعد. شغّل الحماية وافتح تطبيق IPTV، وستظهر هنا الطلبات المسموحة والمحجوبة."
                    : "لا نتائج مطابقة في السجل.", 14, mutedColor, false));
            LinearLayout.LayoutParams lp = matchWrap();
            lp.bottomMargin = pad(12);
            logContainer.addView(empty, lp);
            return;
        }
        int shown = Math.min(groups.size(), 60);
        for (int i = 0; i < shown; i++) {
            QueryLog.Group g = groups.get(i);
            // بطاقة مضغوطة عادية بلا أشكال عضوية مشوشة
            LinearLayout row = plainCard();
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.addView(smallIconBadge(g.blocked ? IconView.BAN : IconView.CHECK,
                    g.blocked ? C_RED : C_GREEN, ON_COLOR));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(10), 0, 0, 0);
            TextView domain = text(g.domain, 14, textColor, true);
            domain.setSingleLine(true);
            domain.setEllipsize(TextUtils.TruncateAt.END);
            domain.setTextDirection(View.TEXT_DIRECTION_LTR);
            domain.setGravity(Gravity.START);
            texts.addView(domain);
            String time = new SimpleDateFormat("HH:mm:ss", Locale.ROOT)
                    .format(new Date(g.latestTimeMillis));
            String meta = time + "  •  " + g.reasonShortAr()
                    + (g.count > 1 ? "  •  " + g.countLabel() : "");
            TextView metaView = text(meta, 12, mutedColor, false);
            metaView.setSingleLine(true);
            metaView.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(metaView);
            head.addView(texts, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            if (g.count > 1) {
                TextView countBadge = chipLabel(g.countLabel(), surface2, textColor);
                LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                cbLp.setMarginStart(dp(8));
                head.addView(countBadge, cbLp);
            }
            row.addView(head);

            // صف أزرار مضغوط: حصص متساوية بالوزن، نص قصير سطر واحد،
            // عرض أدنى صفري حتى لا تتجاوز الأزرار البطاقة أو تتداخل أبداً
            boolean strictBlocked = g.reason.equals("S");
            String[] labels = UiPrefs.logActionLabels(strictBlocked);
            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setPadding(0, pad(8), 0, 0);
            for (int b = 0; b < labels.length; b++) {
                final String label = labels[b];
                Button btn = logActionButton(label, label.equals("سماح"));
                if (label.equals("حجب")) {
                    btn.setOnClickListener(v ->
                            addDomainValue(g.domain, Store.KEY_MANUAL_BLOCK, false));
                } else if (label.equals("استثناء")) {
                    btn.setOnClickListener(v ->
                            addDomainValue(g.domain, Store.KEY_ALLOW, true));
                } else {
                    btn.setContentDescription("السماح بهذا النطاق في الوضع الصارم");
                    btn.setOnClickListener(v -> allowStrictDialog(g.domain));
                }
                LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                if (b > 0) bLp.setMarginStart(dp(UiPrefs.LOG_BUTTON_GAP_DP));
                actions.addView(btn, bLp);
            }
            row.addView(actions);
            LinearLayout.LayoutParams lp = matchWrap();
            lp.bottomMargin = pad(8);
            logContainer.addView(row, lp);
        }
        if (groups.size() > shown) {
            TextView more = text("يُعرض أحدث " + shown + " مجموعة من " + groups.size()
                    + " مجموعة مجمعة. ابحث أو انسخ السجل كاملاً.", 13, mutedColor, false);
            more.setPadding(0, pad(4), 0, pad(12));
            logContainer.addView(more);
        }
    }

    /** بطاقة سطح عادية مستديرة بلا أشكال عضوية، للسجل والقوائم المقروءة. */
    private LinearLayout plainCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        GradientDrawable bgd = new GradientDrawable();
        bgd.setColor(surface);
        bgd.setCornerRadius(dp(20));
        card.setBackground(bgd);
        int p = dp(UiPrefs.LOG_CARD_PADDING_DP);
        card.setPadding(p, pad(10), p, pad(10));
        return card;
    }

    /** زر إجراء سجل: قصير، سطر واحد، بلا عرض أدنى يسبب التداخل. */
    private Button logActionButton(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setGravity(Gravity.CENTER);
        b.setTextSize(14 * UiPrefs.fontScale(ui.font));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(UiPrefs.LOG_BUTTON_MIN_HEIGHT_DP));
        b.setMinimumHeight(dp(UiPrefs.LOG_BUTTON_MIN_HEIGHT_DP));
        b.setPadding(dp(4), pad(8), dp(4), pad(8));
        GradientDrawable bgd = new GradientDrawable();
        bgd.setCornerRadius(dp(22));
        if (primary) {
            bgd.setColor(accent);
            b.setTextColor(onAccent);
        } else {
            bgd.setColor(surface2);
            b.setTextColor(textColor);
        }
        b.setBackground(bgd);
        return b;
    }

    /** أيقونة حالة صغيرة للسجل، أصغر من شارة البطاقات الملونة. */
    private View smallIconBadge(int icon, int bgColor, int fgColor) {
        FrameLayout badge = new FrameLayout(this);
        GradientDrawable bgd = new GradientDrawable();
        bgd.setShape(GradientDrawable.OVAL);
        bgd.setColor(bgColor);
        badge.setBackground(bgd);
        IconView iv = new IconView(this, icon, fgColor, dp(16));
        badge.addView(iv, new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
        badge.setLayoutParams(new LinearLayout.LayoutParams(dp(32), dp(32)));
        return badge;
    }

    // ---------- أدوات واجهة ----------

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    /** حشوة تتأثر بإعداد الكثافة. */
    private int pad(int v) {
        return dp(Math.round(v * UiPrefs.densityScale(ui.density)));
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams weightLp(boolean marginStart) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        if (marginStart) lp.setMarginStart(dp(8));
        return lp;
    }

    private TextView text(String s, int sizeSp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sizeSp * UiPrefs.fontScale(ui.font));
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(0, 1.25f);
        return t;
    }

    private View bigTitle(String title, String subtitle) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, pad(6), 0, pad(16));
        wrap.addView(text(title, 30, textColor, true));
        TextView sub = text(subtitle, 14, mutedColor, false);
        sub.setPadding(0, pad(4), 0, 0);
        wrap.addView(sub);
        return wrap;
    }

    private TextView sectionTitle(String title) {
        TextView t = text(title, 17, accent, true);
        t.setPadding(0, pad(16), 0, pad(10));
        return t;
    }

    private LinearLayout pillBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bgd = new GradientDrawable();
        bgd.setColor(surface);
        bgd.setCornerRadius(dp(32));
        bar.setBackground(bgd);
        bar.setPadding(dp(10), pad(8), dp(16), pad(8));
        LinearLayout.LayoutParams lp = matchWrap();
        lp.bottomMargin = pad(14);
        bar.setLayoutParams(lp);
        return bar;
    }

    private TextView chipLabel(String label, int bgColor, int fgColor) {
        TextView t = text(label, 13, fgColor, true);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        GradientDrawable bgd = new GradientDrawable();
        bgd.setColor(bgColor);
        bgd.setCornerRadius(dp(16));
        t.setBackground(bgd);
        t.setPadding(dp(12), pad(5), dp(12), pad(5));
        return t;
    }

    private Button chip(String label, boolean selected) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setGravity(Gravity.CENTER);
        b.setTextSize(15 * UiPrefs.fontScale(ui.font));
        b.setPadding(dp(10), pad(9), dp(10), pad(9));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(46));
        styleChip(b, selected);
        return b;
    }

    private void styleChip(Button b, boolean selected) {
        GradientDrawable bgd = new GradientDrawable();
        bgd.setCornerRadius(dp(24));
        if (selected) {
            bgd.setColor(accent);
            b.setTextColor(onAccent);
        } else {
            bgd.setColor(surface);
            b.setTextColor(textColor);
        }
        b.setBackground(bgd);
    }

    private Button pillButton(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(16 * UiPrefs.fontScale(ui.font));
        b.setPadding(dp(14), pad(12), dp(14), pad(12));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(56));
        stylePill(b, primary);
        return b;
    }

    private void stylePill(Button b, boolean primary) {
        GradientDrawable bgd = new GradientDrawable();
        bgd.setCornerRadius(dp(28));
        if (primary) {
            bgd.setColor(accent);
            b.setTextColor(onAccent);
        } else {
            bgd.setColor(surface);
            b.setTextColor(textColor);
        }
        b.setBackground(bgd);
    }

    /** بطاقة مفتاح سريع كما في صفحة إعدادات الصور. */
    private Button quickTile(String title, String state, boolean on) {
        Button b = new Button(this);
        b.setText(title + "\n" + state);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setTextSize(16 * UiPrefs.fontScale(ui.font));
        b.setPadding(dp(18), pad(14), dp(18), pad(14));
        b.setMinHeight(dp(84));
        GradientDrawable bgd = new GradientDrawable();
        bgd.setCornerRadius(dp(on ? 42 : 28));
        if (on) {
            bgd.setColor(accent);
            b.setTextColor(onAccent);
        } else {
            bgd.setColor(surface);
            b.setTextColor(textColor);
        }
        b.setBackground(bgd);
        return b;
    }

    private EditText input(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(mutedColor);
        e.setTextColor(textColor);
        e.setTextSize(16 * UiPrefs.fontScale(ui.font));
        e.setSingleLine(true);
        e.setTextDirection(View.TEXT_DIRECTION_LTR);
        GradientDrawable bgd = new GradientDrawable();
        bgd.setColor(surface2);
        bgd.setCornerRadius(dp(22));
        e.setBackground(bgd);
        e.setPadding(dp(16), pad(12), dp(16), pad(12));
        return e;
    }

    private EditText inputOnColor(String hint) {
        EditText e = input(hint);
        e.setHintTextColor(ON_COLOR_MUTED);
        e.setTextColor(ON_COLOR);
        GradientDrawable bgd = new GradientDrawable();
        bgd.setColor(Color.argb(60, 255, 255, 255));
        bgd.setCornerRadius(dp(22));
        e.setBackground(bgd);
        return e;
    }

    /** أيقونة صغيرة داخل شكل عضوي مميز كما في الصور. */
    private View iconBadge(int icon, int bgColor, int fgColor) {
        FrameLayout badge = new FrameLayout(this) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                paint.setColor(bgColor);
                float w = getWidth(), h = getHeight();
                Path p = new Path();
                // شكل عضوي متموج أصلي
                p.moveTo(w * 0.50f, h * 0.02f);
                p.cubicTo(w * 0.72f, h * 0.10f, w * 0.98f, h * 0.24f, w * 0.94f, h * 0.48f);
                p.cubicTo(w * 0.90f, h * 0.74f, w * 0.74f, h * 0.98f, w * 0.50f, h * 0.96f);
                p.cubicTo(w * 0.26f, h * 0.94f, w * 0.04f, h * 0.78f, w * 0.06f, h * 0.50f);
                p.cubicTo(w * 0.08f, h * 0.24f, w * 0.28f, h * 0.06f, w * 0.50f, h * 0.02f);
                p.close();
                canvas.drawPath(p, paint);
            }
        };
        badge.setWillNotDraw(false);
        IconView iv = new IconView(this, icon, fgColor, dp(24));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(24), dp(24),
                Gravity.CENTER);
        badge.addView(iv, lp);
        badge.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        return badge;
    }

    private BlobCard colorCard(int color, int radiusDp) {
        return new BlobCard(this, color, dp(radiusDp), pad(20), true);
    }

    private BlobCard surfaceCard() {
        // بطاقات السطح عادية بلا أشكال عضوية حتى تبقى النصوص مقروءة
        return new BlobCard(this, surface, dp(28), pad(18), false);
    }

    private void addCard(View card) {
        LinearLayout.LayoutParams lp = matchWrap();
        lp.bottomMargin = pad(14);
        contentRoot.addView(card, lp);
    }

    private LinearLayout twoColRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    private void addToRow(LinearLayout row, View child, boolean first) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        if (!first) lp.setMarginStart(dp(12));
        row.addView(child, lp);
    }

    private void addCardRow(LinearLayout row) {
        LinearLayout.LayoutParams lp = matchWrap();
        lp.bottomMargin = pad(14);
        contentRoot.addView(row, lp);
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }

    /** بطاقة مستديرة كبيرة بأشكال عضوية شفافة داخلها كما في الصور. */
    static final class BlobCard extends FrameLayout {
        final LinearLayout body;
        private final int color;
        private final int radius;
        private final boolean blobs;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        BlobCard(Context ctx, int color, int radiusPx, int paddingPx, boolean blobs) {
            super(ctx);
            this.color = color;
            this.radius = radiusPx;
            this.blobs = blobs;
            setWillNotDraw(false);
            body = new LinearLayout(ctx);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            body.setPadding(paddingPx, paddingPx, paddingPx, paddingPx);
            addView(body, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT));
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            RectF rect = new RectF(0, 0, w, h);
            paint.setColor(color);
            canvas.drawRoundRect(rect, radius, radius, paint);
            if (!blobs) {
                super.onDraw(canvas);
                return;
            }
            canvas.save();
            Path clip = new Path();
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
            canvas.clipPath(clip);
            // أشكال عضوية شفافة أصلية في الزوايا
            paint.setColor(Color.argb(36, 255, 255, 255));
            canvas.drawCircle(w * 0.08f, h * 1.02f, w * 0.34f, paint);
            canvas.drawCircle(w * 0.30f, h * 1.10f, w * 0.26f, paint);
            paint.setColor(Color.argb(24, 0, 0, 0));
            canvas.drawCircle(w * 1.02f, h * -0.06f, w * 0.30f, paint);
            canvas.restore();
            super.onDraw(canvas);
        }
    }

    /** أيقونات خطية صغيرة مرسومة أصلاً بالكود. */
    static final class IconView extends View {
        static final int HOME = 0, LIST = 1, GLOBE = 2, LAYERS = 3, GEAR = 4,
                SHIELD = 5, WIFI = 6, CHECK = 7, BAN = 8, SEARCH = 9,
                PALETTE = 10, SLIDERS = 11;
        private final int type;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        IconView(Context ctx, int type, int color, int sizePx) {
            super(ctx);
            this.type = type;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2f, sizePx * 0.09f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            setLayoutParams(new LinearLayout.LayoutParams(sizePx, sizePx));
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            int size = getLayoutParams() != null ? getLayoutParams().width : dpFallback();
            setMeasuredDimension(size, size);
        }

        private int dpFallback() {
            return (int) (24 * getResources().getDisplayMetrics().density);
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f, r = w * 0.36f;
            Path p = new Path();
            switch (type) {
                case HOME:
                    p.moveTo(cx - r, cy + r * 0.1f);
                    p.lineTo(cx, cy - r);
                    p.lineTo(cx + r, cy + r * 0.1f);
                    p.moveTo(cx - r * 0.7f, cy - r * 0.25f);
                    p.lineTo(cx - r * 0.7f, cy + r);
                    p.lineTo(cx + r * 0.7f, cy + r);
                    p.lineTo(cx + r * 0.7f, cy - r * 0.25f);
                    canvas.drawPath(p, paint);
                    break;
                case LIST:
                    for (int i = -1; i <= 1; i++) {
                        float y = cy + i * r * 0.75f;
                        canvas.drawCircle(cx - r, y, paint.getStrokeWidth() * 0.7f, paint);
                        canvas.drawLine(cx - r * 0.45f, y, cx + r, y, paint);
                    }
                    break;
                case GLOBE:
                    canvas.drawCircle(cx, cy, r, paint);
                    canvas.drawLine(cx - r, cy, cx + r, cy, paint);
                    canvas.drawOval(new RectF(cx - r * 0.45f, cy - r,
                            cx + r * 0.45f, cy + r), paint);
                    break;
                case LAYERS:
                    for (int i = 0; i < 3; i++) {
                        float y = cy - r * 0.7f + i * r * 0.7f;
                        p.reset();
                        p.moveTo(cx - r, y);
                        p.lineTo(cx, y - r * 0.45f);
                        p.lineTo(cx + r, y);
                        p.lineTo(cx, y + r * 0.45f);
                        p.close();
                        canvas.drawPath(p, paint);
                    }
                    break;
                case GEAR:
                    canvas.drawCircle(cx, cy, r * 0.45f, paint);
                    for (int i = 0; i < 8; i++) {
                        double a = i * Math.PI / 4;
                        canvas.drawLine(cx + (float) Math.cos(a) * r * 0.68f,
                                cy + (float) Math.sin(a) * r * 0.68f,
                                cx + (float) Math.cos(a) * r,
                                cy + (float) Math.sin(a) * r, paint);
                    }
                    break;
                case SHIELD:
                    p.moveTo(cx, cy - r);
                    p.lineTo(cx + r * 0.85f, cy - r * 0.65f);
                    p.lineTo(cx + r * 0.85f, cy + r * 0.15f);
                    p.cubicTo(cx + r * 0.85f, cy + r * 0.7f,
                            cx + r * 0.4f, cy + r * 0.95f, cx, cy + r);
                    p.cubicTo(cx - r * 0.4f, cy + r * 0.95f,
                            cx - r * 0.85f, cy + r * 0.7f,
                            cx - r * 0.85f, cy + r * 0.15f);
                    p.lineTo(cx - r * 0.85f, cy - r * 0.65f);
                    p.close();
                    canvas.drawPath(p, paint);
                    break;
                case WIFI:
                    for (int i = 1; i <= 3; i++) {
                        float rr = r * i / 3f;
                        canvas.drawArc(new RectF(cx - rr, cy + r * 0.55f - rr,
                                cx + rr, cy + r * 0.55f + rr), 215, 110, false, paint);
                    }
                    canvas.drawCircle(cx, cy + r * 0.55f,
                            paint.getStrokeWidth() * 0.8f, paint);
                    break;
                case CHECK:
                    p.moveTo(cx - r * 0.8f, cy);
                    p.lineTo(cx - r * 0.2f, cy + r * 0.65f);
                    p.lineTo(cx + r * 0.85f, cy - r * 0.7f);
                    canvas.drawPath(p, paint);
                    break;
                case BAN:
                    canvas.drawCircle(cx, cy, r, paint);
                    canvas.drawLine(cx - r * 0.7f, cy + r * 0.7f,
                            cx + r * 0.7f, cy - r * 0.7f, paint);
                    break;
                case SEARCH:
                    canvas.drawCircle(cx - r * 0.2f, cy - r * 0.2f, r * 0.65f, paint);
                    canvas.drawLine(cx + r * 0.3f, cy + r * 0.3f,
                            cx + r * 0.9f, cy + r * 0.9f, paint);
                    break;
                case PALETTE:
                    canvas.drawCircle(cx, cy, r, paint);
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(cx - r * 0.4f, cy - r * 0.3f, r * 0.14f, paint);
                    canvas.drawCircle(cx + r * 0.35f, cy - r * 0.45f, r * 0.14f, paint);
                    canvas.drawCircle(cx + r * 0.5f, cy + r * 0.25f, r * 0.14f, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    break;
                case SLIDERS:
                    for (int i = -1; i <= 1; i++) {
                        float y = cy + i * r * 0.75f;
                        canvas.drawLine(cx - r, y, cx + r, y, paint);
                        canvas.drawCircle(cx + (i == 0 ? -r * 0.35f : r * 0.35f), y,
                                r * 0.22f, paint);
                    }
                    break;
                default:
                    canvas.drawCircle(cx, cy, r, paint);
            }
        }
    }
}
