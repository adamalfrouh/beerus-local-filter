package com.beerus.localfilter;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * VPN محلي لتصفية DNS فقط.
 *
 * الفكرة الآمنة: نوجّه إلى نفق VPN طلبات DNS وحدها (إلى خادم DNS افتراضي
 * داخل النفق)، وبقية حركة الإنترنت تمر خارج النفق كالمعتاد فلا تنكسر
 * ولا نراها أصلاً. لا شهادة CA، لا فك HTTPS، لا قراءة محتوى.
 *
 * طلب DNS لنطاق محجوب يُرد عليه NXDOMAIN، وبقية الطلبات تُمرَّر إلى
 * خادم DNS العلوي الذي اختاره المستخدم (أو سيرفره المحلي على الرازبيري).
 */
public class FilterVpnService extends VpnService {
    private static final String TAG = "BeerusFilter";
    public static final String ACTION_START = "com.beerus.localfilter.START";
    public static final String ACTION_STOP = "com.beerus.localfilter.STOP";
    public static final String ACTION_RELOAD = "com.beerus.localfilter.RELOAD";
    public static final String ACTION_NORMAL = "com.beerus.localfilter.NORMAL";

    private static final String TUN_DNS_V4 = "10.111.222.2";
    private static final String TUN_ADDR_V4 = "10.111.222.1";
    private static final String TUN_DNS_V6 = "fd00:111:222::2";
    private static final String TUN_ADDR_V6 = "fd00:111:222::1";
    private static final int NOTIF_ID = 4211;
    private static final String CHANNEL_ID = "beerus_filter";

    public static volatile boolean running = false;

    private ParcelFileDescriptor tun;
    private FileOutputStream tunOut;
    private Thread readerThread;
    private ExecutorService workers;
    private volatile boolean active = false;

    private volatile Set<String> blocklist = Blocklists.builtin();
    private volatile Set<String> manualBlock;
    private volatile Set<String> allowlist;
    private volatile Set<String> listExceptions;
    private volatile int mode = DnsLogic.MODE_NORMAL;
    private volatile Set<String> essentialAllow;
    private volatile Set<String> strictAllow;
    private volatile Set<String> learnedAllow;
    private final java.util.Set<String> learnedCandidates =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private volatile long loadedConfigVersion = -1;
    private volatile long lastConfigCheck = 0;

    private final AtomicLong blockedCount = new AtomicLong();
    private final AtomicLong allowedCount = new AtomicLong();
    private final Deque<String> recentBlocked = new ArrayDeque<>();
    private volatile List<QueryLog.Entry> queryLog = new java.util.ArrayList<>();

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;
        if (ACTION_STOP.equals(action)) {
            stopFilter();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_RELOAD.equals(action)) {
            loadConfig(true);
            if (active) startForegroundWithNotification();
            return START_STICKY;
        }
        if (ACTION_NORMAL.equals(action)) {
            // عودة سريعة للوضع العادي من الإشعار إن انقطع الإنترنت في الصارم
            Store.saveMode(this, DnsLogic.MODE_NORMAL);
            loadConfig(true);
            if (active) startForegroundWithNotification();
            return START_STICKY;
        }
        startForegroundWithNotification();
        if (!active) {
            if (startFilter()) {
                running = true;
            } else {
                running = false;
                stopSelf();
                return START_NOT_STICKY;
            }
        }
        return START_STICKY;
    }

    @Override
    public void onRevoke() {
        // النظام سحب إذن VPN (مثلاً شغّل المستخدم VPN آخر كـAdGuard القديم)
        stopFilter();
        stopSelf();
        super.onRevoke();
    }

    @Override
    public void onDestroy() {
        stopFilter();
        super.onDestroy();
    }

    private boolean startFilter() {
        loadConfig(true);
        SharedPreferences p = Store.prefs(this);
        blockedCount.set(p.getLong(Store.KEY_BLOCKED_COUNT, 0));
        allowedCount.set(p.getLong(Store.KEY_ALLOWED_COUNT, 0));
        synchronized (recentBlocked) {
            recentBlocked.clear();
            String saved = p.getString(Store.KEY_RECENT_BLOCKED, "");
            if (saved != null && !saved.isEmpty()) {
                for (String line : saved.split("\\n")) {
                    if (!line.trim().isEmpty()) recentBlocked.addLast(line.trim());
                }
            }
        }
        queryLog = QueryLog.parse(p.getString(Store.KEY_QUERY_LOG, ""));
        synchronized (learnedCandidates) {
            learnedCandidates.clear();
            learnedCandidates.addAll(Store.learnedCandidates(this));
        }
        tun = establishTun(true);
        if (tun == null) tun = establishTun(false);
        if (tun == null) {
            saveError("تعذر إنشاء نفق VPN. تأكد أن VPN آخر (مثل AdGuard القديم) لا يعمل، ثم حاول مجدداً.");
            return false;
        }
        tunOut = new FileOutputStream(tun.getFileDescriptor());
        active = true;
        workers = Executors.newFixedThreadPool(16);
        final ParcelFileDescriptor fd = tun;
        readerThread = new Thread(() -> readLoop(fd), "beerus-dns-reader");
        readerThread.setDaemon(true);
        readerThread.start();
        saveError("");
        Log.i(TAG, "بدأت تصفية DNS المحلية");
        return true;
    }

    private ParcelFileDescriptor establishTun(boolean withV6) {
        try {
            Builder b = new Builder();
            b.setSession("مصفاة بيروس المحلية");
            b.setMtu(1500);
            b.setBlocking(true);
            b.addAddress(TUN_ADDR_V4, 32);
            b.addDnsServer(TUN_DNS_V4);
            b.addRoute(TUN_DNS_V4, 32);
            if (withV6) {
                b.addAddress(TUN_ADDR_V6, 128);
                b.addDnsServer(TUN_DNS_V6);
                b.addRoute(TUN_DNS_V6, 128);
            }
            // لا نمرر حركة التطبيق نفسه داخل النفق حتى لا ندور في حلقة
            try { b.addDisallowedApplication(getPackageName()); } catch (Exception ignored) {}
            return b.establish();
        } catch (Exception e) {
            Log.w(TAG, "فشل إنشاء النفق (IPv6=" + withV6 + "): " + e.getMessage());
            return null;
        }
    }

    private void stopFilter() {
        active = false;
        running = false;
        persistStats();
        if (workers != null) {
            workers.shutdownNow();
            workers = null;
        }
        if (tunOut != null) {
            try { tunOut.close(); } catch (IOException ignored) {}
            tunOut = null;
        }
        if (tun != null) {
            try { tun.close(); } catch (IOException ignored) {}
            tun = null;
        }
        if (readerThread != null) {
            readerThread.interrupt();
            readerThread = null;
        }
        try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Exception ignored) {}
    }

    private void loadConfig(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - lastConfigCheck < 5000) return;
        lastConfigCheck = now;
        long version = Store.prefs(this).getLong(Store.KEY_CONFIG_VERSION, 0);
        if (!force && version == loadedConfigVersion) return;
        loadedConfigVersion = version;
        DnsLogic.ParsedList downloaded = Store.loadDownloadedParsed(this);
        Set<String> merged = Blocklists.builtin();
        merged.addAll(downloaded.blocked);
        blocklist = merged;
        listExceptions = downloaded.exceptions;
        manualBlock = Store.manualBlocklist(this);
        essentialAllow = Blocklists.defaultAllowlist();
        Set<String> allow = Blocklists.defaultAllowlist();
        allow.addAll(Store.allowlist(this));
        allowlist = allow;
        mode = Store.mode(this);
        strictAllow = Store.strictAllowlist(this);
        learnedAllow = Store.learnedAllowlist(this);
        if (force) {
            // مزامنة المتعلم مع ما حفظته الواجهة (اعتماد أو مسح)
            synchronized (learnedCandidates) {
                learnedCandidates.clear();
                learnedCandidates.addAll(Store.learnedCandidates(this));
            }
        }
    }

    private void readLoop(ParcelFileDescriptor fd) {
        byte[] buffer = new byte[32767];
        try (FileInputStream in = new FileInputStream(fd.getFileDescriptor())) {
            while (active) {
                int len = in.read(buffer);
                if (len <= 0) {
                    if (!active) break;
                    continue;
                }
                final byte[] packet = new byte[len];
                System.arraycopy(buffer, 0, packet, 0, len);
                ExecutorService pool = workers;
                if (pool == null || pool.isShutdown()) break;
                try {
                    pool.execute(() -> handlePacket(fd, packet));
                } catch (Exception ignored) {
                    // المسبح أُغلق أثناء الإيقاف
                }
            }
        } catch (IOException e) {
            if (active) {
                Log.w(TAG, "توقف قارئ النفق: " + e.getMessage());
                saveError("توقف نفق VPN فجأة. أعد تشغيل الحماية من التطبيق.");
                running = false;
                active = false;
            }
        }
    }

    /** تحليل حزمة IP/UDP واستخراج طلب DNS إن وجد. */
    private void handlePacket(ParcelFileDescriptor fd, byte[] packet) {
        try {
            if (packet.length < 1) return;
            int version = (packet[0] >> 4) & 0xF;
            final byte[] srcAddr, dstAddr;
            final int udpOffset, ipHeaderLen;
            if (version == 4) {
                if (packet.length < 20) return;
                ipHeaderLen = (packet[0] & 0xF) * 4;
                if (ipHeaderLen < 20 || packet.length < ipHeaderLen + 8) return;
                if ((packet[9] & 0xFF) != 17) return; // UDP فقط
                int totalLen = u16(packet, 2);
                if (totalLen > packet.length) totalLen = packet.length;
                if (totalLen < ipHeaderLen + 8) return;
                srcAddr = slice(packet, 12, 4);
                dstAddr = slice(packet, 16, 4);
                udpOffset = ipHeaderLen;
                handleUdp(fd, packet, udpOffset, totalLen, srcAddr, dstAddr, false);
            } else if (version == 6) {
                if (packet.length < 40 + 8) return;
                if ((packet[6] & 0xFF) != 17) return; // بلا ترويسات امتداد
                int payloadLen = u16(packet, 4);
                int totalLen = Math.min(packet.length, 40 + payloadLen);
                if (totalLen < 40 + 8) return;
                srcAddr = slice(packet, 8, 16);
                dstAddr = slice(packet, 24, 16);
                handleUdp(fd, packet, 40, totalLen, srcAddr, dstAddr, true);
            }
            // أي شيء آخر يُسقط بهدوء؛ النفق مخصص لطلبات DNS فقط
        } catch (Exception e) {
            Log.w(TAG, "خطأ في معالجة حزمة: " + e.getMessage());
        }
    }

    private void handleUdp(ParcelFileDescriptor fd, byte[] packet, int udpOffset,
                           int totalLen, byte[] srcAddr, byte[] dstAddr, boolean v6) {
        int srcPort = u16(packet, udpOffset);
        int dstPort = u16(packet, udpOffset + 2);
        if (dstPort != 53) return;
        int udpLen = u16(packet, udpOffset + 4);
        int dnsStart = udpOffset + 8;
        int dnsLen = Math.min(udpLen - 8, totalLen - dnsStart);
        if (dnsLen < 12) return;
        byte[] query = slice(packet, dnsStart, dnsLen);

        loadConfig(false);
        DnsLogic.Question q = DnsLogic.parseQuestion(query, query.length);
        DnsLogic.Decision decision = q == null ? DnsLogic.Decision.ALLOW
                : DnsLogic.decide(mode, q.domain, blocklist, manualBlock, allowlist,
                        listExceptions, essentialAllow, strictAllow, learnedAllow);
        if (q != null && DnsLogic.isBlockDecision(decision)) {
            byte[] resp = DnsLogic.buildNxDomainResponse(query, query.length, q);
            writeResponse(fd, resp, dstAddr, srcAddr, dstPort, srcPort, v6);
            onBlocked(q.domain, decision);
            return;
        }
        // مسموح أو غير قابل للتحليل: نمرره كما هو حتى لا ينكسر شيء
        byte[] resp = forwardToUpstream(query);
        if (resp != null) {
            writeResponse(fd, resp, dstAddr, srcAddr, dstPort, srcPort, v6);
            allowedCount.incrementAndGet();
            if (q != null) {
                addLog(q.domain, decision);
                if (decision == DnsLogic.Decision.LEARN_ALLOW
                        && !DnsLogic.isEssential(q.domain, essentialAllow)
                        && learnedCandidates.size() < 2000) {
                    learnedCandidates.add(q.domain);
                }
            }
            maybePersistStats();
        }
        // إن فشل التمرير لا نرد؛ سيعيد النظام المحاولة بنفسه
    }

    /** تمرير طلب DNS إلى الخادم العلوي المختار مع مهلة وإعادة محاولة واحدة. */
    private byte[] forwardToUpstream(byte[] query) {
        String upstream = Store.upstream(this);
        for (int attempt = 0; attempt < 2; attempt++) {
            DatagramSocket socket = null;
            try {
                InetAddress addr = InetAddress.getByName(upstream);
                socket = new DatagramSocket();
                protect(socket); // خارج النفق حتى لا ندور في حلقة
                socket.setSoTimeout(2500);
                socket.connect(addr, 53);
                socket.send(new DatagramPacket(query, query.length));
                byte[] buf = new byte[4096];
                DatagramPacket respPacket = new DatagramPacket(buf, buf.length);
                socket.receive(respPacket);
                int rlen = respPacket.getLength();
                if (rlen < 12) continue;
                // التحقق أن الرد لطلبنا نفسه
                if (buf[0] != query[0] || buf[1] != query[1]) continue;
                byte[] resp = new byte[rlen];
                System.arraycopy(buf, 0, resp, 0, rlen);
                return resp;
            } catch (Exception e) {
                if (attempt == 1) {
                    Log.w(TAG, "فشل تمرير DNS إلى " + upstream + ": " + e.getMessage());
                    saveError("تعذر الوصول إلى خادم DNS العلوي (" + upstream
                            + "). تحقق من الإنترنت أو اختر خادماً آخر من الإعدادات.");
                }
            } finally {
                if (socket != null) socket.close();
            }
        }
        return null;
    }

    /** بناء حزمة IP/UDP للرد وكتابتها في النفق، بتبديل العناوين والمنافذ. */
    private void writeResponse(ParcelFileDescriptor fd, byte[] dnsResp,
                               byte[] srcAddr, byte[] dstAddr,
                               int srcPort, int dstPort, boolean v6) {
        try {
            byte[] packet;
            int udpLen = 8 + dnsResp.length;
            if (!v6) {
                int totalLen = 20 + udpLen;
                packet = new byte[totalLen];
                packet[0] = 0x45; // IPv4، ترويسة 20 بايت
                put16(packet, 2, totalLen);
                put16(packet, 4, (int) (System.nanoTime() & 0xFFFF));
                packet[8] = 64;   // TTL
                packet[9] = 17;   // UDP
                System.arraycopy(srcAddr, 0, packet, 12, 4);
                System.arraycopy(dstAddr, 0, packet, 16, 4);
                put16(packet, 10, checksum(packet, 0, 20));
                put16(packet, 20, srcPort);
                put16(packet, 22, dstPort);
                put16(packet, 24, udpLen);
                System.arraycopy(dnsResp, 0, packet, 28, dnsResp.length);
                put16(packet, 26, udpChecksum(packet, 20, udpLen, srcAddr, dstAddr, false));
            } else {
                int totalLen = 40 + udpLen;
                packet = new byte[totalLen];
                packet[0] = 0x60; // IPv6
                put16(packet, 4, udpLen);
                packet[6] = 17;   // UDP
                packet[7] = 64;   // Hop limit
                System.arraycopy(srcAddr, 0, packet, 8, 16);
                System.arraycopy(dstAddr, 0, packet, 24, 16);
                put16(packet, 40, srcPort);
                put16(packet, 42, dstPort);
                put16(packet, 44, udpLen);
                System.arraycopy(dnsResp, 0, packet, 48, dnsResp.length);
                int cs = udpChecksum(packet, 40, udpLen, srcAddr, dstAddr, true);
                put16(packet, 46, cs == 0 ? 0xFFFF : cs);
            }
            FileOutputStream out = tunOut;
            if (out == null) return;
            synchronized (out) {
                out.write(packet);
                out.flush();
            }
        } catch (Exception e) {
            Log.w(TAG, "فشل كتابة رد DNS: " + e.getMessage());
        }
    }

    private void addLog(String domain, DnsLogic.Decision decision) {
        synchronized (this) {
            queryLog = QueryLog.add(queryLog, QueryLog.Entry.fromDecision(
                    System.currentTimeMillis(), decision, domain));
        }
    }

    private void onBlocked(String domain, DnsLogic.Decision decision) {
        blockedCount.incrementAndGet();
        addLog(domain, decision);
        String time = new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date());
        synchronized (recentBlocked) {
            recentBlocked.addFirst(time + "  " + domain);
            while (recentBlocked.size() > Store.MAX_RECENT) recentBlocked.removeLast();
        }
        maybePersistStats();
    }

    private volatile long lastPersist = 0;
    private void maybePersistStats() {
        long now = System.currentTimeMillis();
        if (now - lastPersist < 3000) return;
        lastPersist = now;
        persistStats();
    }

    private void persistStats() {
        StringBuilder sb = new StringBuilder();
        synchronized (recentBlocked) {
            for (String line : recentBlocked) sb.append(line).append('\n');
        }
        Store.prefs(this).edit()
                .putLong(Store.KEY_BLOCKED_COUNT, blockedCount.get())
                .putLong(Store.KEY_ALLOWED_COUNT, allowedCount.get())
                .putString(Store.KEY_RECENT_BLOCKED, sb.toString())
                .putString(Store.KEY_QUERY_LOG, QueryLog.serialize(queryLog))
                .putString(Store.KEY_LEARNED_CANDIDATES, joinLines(learnedCandidates))
                .apply();
    }

    private static String joinLines(java.util.Set<String> set) {
        StringBuilder sb = new StringBuilder();
        synchronized (set) {
            for (String d : DnsLogic.sorted(new java.util.HashSet<>(set))) {
                sb.append(d).append('\n');
            }
        }
        return sb.toString();
    }

    private void saveError(String msg) {
        Store.prefs(this).edit().putString(Store.KEY_LAST_ERROR, msg).apply();
    }

    private void startForegroundWithNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                    "حماية مصفاة بيروس", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("إشعار بقاء تصفية DNS المحلية عاملة");
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, FilterVpnService.class).setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent normal = new Intent(this, FilterVpnService.class).setAction(ACTION_NORMAL);
        PendingIntent normalPi = PendingIntent.getService(this, 2, normal,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        int currentMode = Store.mode(this);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        boolean detailed = Store.uiSettings(this).detailedNotifications;
        Notification n = builder
                .setContentTitle(detailed
                        ? "مصفاة بيروس المحلية تعمل — " + DnsLogic.modeNameAr(currentMode)
                        : "مصفاة بيروس المحلية تعمل")
                .setContentText(!detailed ? "تصفية DNS محلية عاملة"
                        : currentMode == DnsLogic.MODE_STRICT
                        ? "الوضع الصارم: منع افتراضي، لا يمر إلا المسموح صراحة"
                        : currentMode == DnsLogic.MODE_LEARN
                        ? "وضع التعلم: يجمع النطاقات المستعملة لمراجعتها"
                        : "تصفية DNS فقط على هاتفك، من دون فك HTTPS")
                .setSmallIcon(R.drawable.ic_shield)
                .setContentIntent(openPi)
                .addAction(new Notification.Action.Builder(null, "العودة للعادي", normalPi).build())
                .addAction(new Notification.Action.Builder(null, "إيقاف", stopPi).build())
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    // أدوات حزم
    private static byte[] slice(byte[] b, int off, int len) {
        byte[] out = new byte[len];
        System.arraycopy(b, off, out, 0, len);
        return out;
    }

    private static int u16(byte[] b, int off) {
        return ((b[off] & 0xFF) << 8) | (b[off + 1] & 0xFF);
    }

    private static void put16(byte[] b, int off, int v) {
        b[off] = (byte) (v >> 8);
        b[off + 1] = (byte) v;
    }

    private static int checksum(byte[] b, int off, int len) {
        long sum = 0;
        for (int i = 0; i < len; i += 2) {
            int word = (b[off + i] & 0xFF) << 8;
            if (i + 1 < len) word |= b[off + i + 1] & 0xFF;
            sum += word;
        }
        while ((sum >> 16) != 0) sum = (sum & 0xFFFF) + (sum >> 16);
        return (int) (~sum & 0xFFFF);
    }

    private static int udpChecksum(byte[] packet, int udpOffset, int udpLen,
                                   byte[] srcAddr, byte[] dstAddr, boolean v6) {
        long sum = 0;
        for (int i = 0; i < srcAddr.length; i += 2) {
            sum += ((srcAddr[i] & 0xFF) << 8) | (srcAddr[i + 1] & 0xFF);
        }
        for (int i = 0; i < dstAddr.length; i += 2) {
            sum += ((dstAddr[i] & 0xFF) << 8) | (dstAddr[i + 1] & 0xFF);
        }
        if (v6) {
            sum += udpLen; // طول الطبقة العليا 32 بت، الجزء العالي صفر
            sum += 17;
        } else {
            sum += 17;
            sum += udpLen;
        }
        for (int i = 0; i < udpLen; i += 2) {
            int word = (packet[udpOffset + i] & 0xFF) << 8;
            if (i + 1 < udpLen) word |= packet[udpOffset + i + 1] & 0xFF;
            sum += word;
        }
        while ((sum >> 16) != 0) sum = (sum & 0xFFFF) + (sum >> 16);
        return (int) (~sum & 0xFFFF);
    }
}
