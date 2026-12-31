package io.leaf.bills;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.widget.Toast;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Started only by the visible activity. The system-bound listener still owns all collection. */
public final class SamplerForeground extends Service {
    private static final int ID = 1102;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.CHINA);
    private static SamplerForeground current;
    private final Recovery.LiveCount live = new Recovery.LiveCount();
    private final Runnable publish = this::publish;
    private final Runnable recheck = () -> SamplerHealth.check(this);
    private int retries;
    private boolean queued;

    static Recovery.LiveCount session() { return current == null ? null : current.live; }

    static void stop() {
        if (current != null) current.stopSelf();
    }

    static void saved(Recovery.LiveCount origin, String event, long committed) {
        // A queued database write may finish after the user switched sessions.
        if (origin != null && origin == session() && origin.saved(event, committed)) refresh();
    }

    // If the system never calls back, make a few additional checks only while
    // this visible session lasts. The main-thread timer does not wake the phone.
    static void afterRebind() {
        if (current == null || SamplerListener.connected()) return;
        long delay = Recovery.retryDelay(current.retries);
        if (delay < 0) return;
        current.retries++;
        SamplerStore.UI.removeCallbacks(current.recheck);
        SamplerStore.UI.postDelayed(current.recheck, delay);
    }

    static void refresh() {
        if (current != null && SamplerListener.connected() && current.retries != 0) {
            SamplerStore.UI.removeCallbacks(current.recheck);
            current.retries = 0;
        }
        if (current == null || current.queued) return;
        current.queued = true;
        SamplerStore.UI.postDelayed(current.publish, 1000);
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        SamplerStore store = SamplerStore.get(this);
        store.checkPermission();
        if (intent == null || !store.enabled() || !store.allowed() || !SamplerStatus.available(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            Notification status = notification();
            if (Build.VERSION.SDK_INT >= 34)
                startForeground(ID, status, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(ID, status);
        } catch (RuntimeException rejected) {
            Toast.makeText(this, "系统未允许前台采集，请检查通知和后台运行权限。", Toast.LENGTH_LONG).show();
            stopSelf();
            return START_NOT_STICKY;
        }
        current = this;
        SamplerHealth.check(this);
        return START_NOT_STICKY;
    }

    private Notification notification() {
        PendingIntent pause = PendingIntent.getBroadcast(this, ID, new Intent(this, Pause.class),
            PendingIntent.FLAG_IMMUTABLE);
        Notification.Action.Builder action = new Notification.Action.Builder(null, "暂停采集", pause);
        if (Build.VERSION.SDK_INT >= 31) action.setAuthenticationRequired(true);
        String text = "实时入库 " + live.count + " 条";
        if (live.count > 0)
            text += " · 最近 " + CLOCK.format(Instant.ofEpochMilli(live.last).atZone(ZoneId.systemDefault()));
        Notification.Builder builder = SamplerStatus.builder(this, ID)
            .setContentTitle(SamplerListener.connected() ? "前台采集 · 监听已连接" : "前台采集 · 等待系统连接")
            .setNumber(live.count).setContentText(text)
            .addAction(action.build());
        if (Build.VERSION.SDK_INT >= 31)
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return builder.build();
    }

    private void publish() {
        queued = false;
        if (current != this) return;
        SamplerStore store = SamplerStore.get(this);
        store.checkPermission();
        if (!store.enabled() || !SamplerStatus.available(this)) {
            stopSelf();
            return;
        }
        try {
            getSystemService(NotificationManager.class).notify(ID, notification());
        } catch (RuntimeException blocked) {
            stopSelf();
        }
    }

    @Override public void onDestroy() {
        SamplerStore.UI.removeCallbacks(publish);
        SamplerStore.UI.removeCallbacks(recheck);
        if (current == this) current = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        SamplerStatus.update(this);
        SamplerStore.get(this).changed();
        super.onDestroy();
    }

    public static final class Pause extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (current != null) SamplerStore.get(context).setEnabled(false);
        }
    }
}
