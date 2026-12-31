package io.leaf.bills;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Shared notification channel and optional last observation outside a foreground session. */
final class SamplerStatus {
    static final int ID = 1101;
    static final String CHANNEL = "sampler_status";
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss", Locale.CHINA);
    private static final int OFF = 0, WAITING = 1, CONNECTED = 2;
    private static int lastState = -1;
    private static long lastUpdate;

    static boolean enabled(Context c) {
        return c.getSharedPreferences("sampling", Context.MODE_PRIVATE).getBoolean("show_status", false);
    }

    static void setEnabled(Context c, boolean enabled) {
        c.getSharedPreferences("sampling", Context.MODE_PRIVATE).edit().putBoolean("show_status", enabled).apply();
        update(c);
    }

    static boolean available(Context c) {
        try {
            if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return false;
            NotificationManager manager = c.getSystemService(NotificationManager.class);
            if (!manager.areNotificationsEnabled()) return false;
            NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
            if (channel == null) {
                channel = new NotificationChannel(CHANNEL, "采集状态", NotificationManager.IMPORTANCE_LOW);
                channel.setSound(null, null);
                channel.enableVibration(false);
                channel.enableLights(false);
                channel.setShowBadge(false);
                manager.createNotificationChannel(channel);
                channel = manager.getNotificationChannel(CHANNEL);
            }
            return channel != null && channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    static Notification.Builder builder(Context c, int id) {
        Intent open = new Intent(c, SamplerActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap = PendingIntent.getActivity(c, id, open, PendingIntent.FLAG_IMMUTABLE);
        int icon = c.getResources().getIdentifier("status", "drawable", c.getPackageName());
        return new Notification.Builder(c, CHANNEL)
            .setSmallIcon(icon != 0 ? icon : c.getApplicationInfo().icon)
            .setCategory(Notification.CATEGORY_STATUS)
            .setOnlyAlertOnce(true).setOngoing(true).setShowWhen(false)
            .setContentIntent(tap);
    }

    // Called on the main thread. Preserve state changes immediately, coalesce repeated observations.
    static void update(Context c) {
        try {
            SamplerStore store = SamplerStore.get(c);
            int state = OFF;
            if (SamplerForeground.session() != null) SamplerForeground.refresh();
            else if (enabled(c) && store.enabled() && store.allowed() && available(c))
                state = SamplerListener.connected() ? CONNECTED : WAITING;
            long now = SystemClock.elapsedRealtime();
            if (state == lastState && (state == OFF || now - lastUpdate < 60_000)) return;
            NotificationManager manager = c.getSystemService(NotificationManager.class);
            if (state == OFF) {
                manager.cancel(ID);
            } else {
                Notification notification = builder(c, ID)
                    .setContentTitle(state == CONNECTED ? "上次确认 · 监听已连接" : "上次确认 · 等待系统连接")
                    .setContentText(CLOCK.format(LocalDateTime.now()) + " · 状态可能延迟，点按检查")
                    .build();
                manager.notify(ID, notification);
            }
            lastState = state;
            lastUpdate = now;
        } catch (RuntimeException unavailable) {
            // A permission or channel change during posting must not interrupt sampling.
            lastState = -1;
        }
    }
}
