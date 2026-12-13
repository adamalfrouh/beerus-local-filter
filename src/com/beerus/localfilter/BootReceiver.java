package com.beerus.localfilter;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;

/**
 * تشغيل تلقائي اختياري بعد الإقلاع، فقط إن فعّله المستخدم وكان إذن VPN
 * ممنوحاً من قبل. إن منع النظام البدء من الخلفية، يفتح المستخدم التطبيق
 * ويشغّل الحماية يدوياً.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        boolean autostart = Store.prefs(context).getBoolean(Store.KEY_AUTOSTART, false);
        if (!autostart) return;
        if (VpnService.prepare(context) != null) return; // الإذن غير ممنوح بعد
        Intent svc = new Intent(context, FilterVpnService.class)
                .setAction(FilterVpnService.ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(svc);
            else context.startService(svc);
        } catch (Exception ignored) {
            // قيود بدء الخدمات من الخلفية: لا نكسر شيئاً
        }
    }
}
