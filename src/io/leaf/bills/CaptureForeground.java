package io.leaf.bills;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.widget.Toast;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** A user-started monitoring session. Never started by the job, boot receiver or listener. */
public final class CaptureForeground extends Service {
    private static final String CHANNEL = "payment_listener";
    private static final int ID = 1110;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.CHINA);
    private static CaptureForeground current;
    private static boolean starting;
    private final CapturePolicy.Session counters = new CapturePolicy.Session();
    private final Runnable publish = this::publish;
    private boolean queued;

    static CapturePolicy.Session session() { return current == null ? null : current.counters; }
    static boolean active() { return current != null; }

    static boolean available(Context c) {
        try {
            if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) return false;
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            if (!nm.areNotificationsEnabled()) return false;
            NotificationChannel channel = nm.getNotificationChannel(CHANNEL);
            if (channel == null) {
                channel = new NotificationChannel(CHANNEL, "前台监听", NotificationManager.IMPORTANCE_LOW);
                channel.setSound(null, null);
                channel.enableVibration(false);
                channel.enableLights(false);
                channel.setShowBadge(false);
                nm.createNotificationChannel(channel);
                channel = nm.getNotificationChannel(CHANNEL);
            }
            return channel != null && channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
        } catch (RuntimeException blocked) {
            return false;
        }
    }

    static boolean start(Main activity) {
        if (active() || starting) return true;
        if (!activity.alive() || !CaptureHealth.enabled(activity) || !available(activity)) return false;
        try {
            // Only from a user action in Main. A permission change can still cancel before promotion.
            starting = activity.startService(new Intent(activity, CaptureForeground.class)) != null;
            return starting;
        } catch (RuntimeException rejected) {
            return false;
        }
    }

    static void stop(Context c) {
        if (!starting && !active()) return;
        starting = false;
        c.stopService(new Intent(c, CaptureForeground.class));
    }

    static void refresh() {
        if (current == null || current.queued) return;
        current.queued = true;
        Diagnostics.UI.postDelayed(current.publish, 1000);
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        boolean requested = starting;
        starting = false;
        if (!requested || intent == null || !CaptureHealth.enabled(this) || !available(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            Notification notice = notification();
            if (Build.VERSION.SDK_INT >= 34)
                startForeground(ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(ID, notice);
        } catch (RuntimeException rejected) {
            Toast.makeText(this, "前台监听未启动，请检查通知和后台运行权限。", Toast.LENGTH_LONG).show();
            stopSelf();
            return START_NOT_STICKY;
        }
        current = this;
        CaptureHealth.foregroundStarted(this);
        return START_NOT_STICKY;
    }

    private static String time(long at) {
        return at == 0 ? "" : "  " + CLOCK.format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()));
    }

    private Notification notification() {
        Intent open = new Intent(this, Main.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap = PendingIntent.getActivity(this, ID, open, PendingIntent.FLAG_IMMUTABLE);
        PendingIntent pause = PendingIntent.getBroadcast(this, ID, new Intent(this, Pause.class), PendingIntent.FLAG_IMMUTABLE);
        Notification.Action.Builder action = new Notification.Action.Builder(null, "暂停识别", pause);
        if (Build.VERSION.SDK_INT >= 31) action.setAuthenticationRequired(true);
        int icon = getResources().getIdentifier("capture_status", "drawable", getPackageName());
        String live = "实时接收 " + counters.live;
        String saved = "实时保存 " + counters.saved;
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
            .setSmallIcon(icon == 0 ? getApplicationInfo().icon : icon)
            .setOnlyAlertOnce(true).setOngoing(true).setShowWhen(false)
            .setCategory(Notification.CATEGORY_STATUS).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentTitle(Capture.connected ? "前台监听 · 已连接" : "前台监听 · 等待系统连接")
            .setNumber(counters.live).setContentText(live + time(counters.last) + " · " + saved)
            .setStyle(new Notification.BigTextStyle().bigText(live + time(counters.last) + "\n" + saved + time(counters.lastSave)))
            .setContentIntent(tap).addAction(action.build());
        if (Build.VERSION.SDK_INT >= 31)
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return builder.build();
    }

    private void publish() {
        queued = false;
        if (current != this) return;
        if (!CaptureHealth.enabled(this)) {
            CaptureHealth.check(this);
            return;
        }
        if (!available(this)) {
            stopSelf();
            return;
        }
        try {
            getSystemService(NotificationManager.class).notify(ID, notification());
        } catch (RuntimeException rejected) {
            stopSelf();
        }
    }

    @Override public void onDestroy() {
        Diagnostics.UI.removeCallbacks(publish);
        if (current == this) current = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        CaptureHealth.changed();
        super.onDestroy();
    }

    public static final class Pause extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (active()) CaptureHealth.setEnabled(context, false);
        }
    }
}
