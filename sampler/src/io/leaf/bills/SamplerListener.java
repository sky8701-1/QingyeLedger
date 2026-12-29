package io.leaf.bills;

import android.app.Notification;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public final class SamplerListener extends NotificationListenerService {
    private static SamplerListener connection;
    private SamplerStore store;

    @Override public void onCreate() {
        super.onCreate();
        store = SamplerStore.get(this);
    }

    @Override public void onListenerConnected() {
        super.onListenerConnected();
        if (connection == this) return;
        connection = this;
        SamplerHealth.record(this, "connected", System.currentTimeMillis());
        SamplerHealth.check(this);
        if (store.enabled()) collectActive(false);
        store.changed();
    }

    private void disconnect() {
        if (connection == this) {
            connection = null;
            SamplerHealth.record(this, "disconnected", System.currentTimeMillis());
            SamplerHealth.check(this);
            store.changed();
        }
    }

    @Override public void onListenerDisconnected() {
        disconnect();
        super.onListenerDisconnected();
    }

    @Override public void onDestroy() {
        disconnect();
        super.onDestroy();
    }

    static boolean connected() { return connection != null; }

    static int snapshot() {
        SamplerListener live = connection;
        return live == null ? -1 : live.collectActive(true);
    }

    private boolean own(StatusBarNotification item) {
        return item == null || getPackageName().equals(item.getPackageName());
    }

    private int collectActive(boolean manual) {
        if (connection != this || !store.enabled() || !store.allowed()) return -1;
        try {
            long since = store.since();
            StatusBarNotification[] active = getActiveNotifications();
            if (active == null) return -1;
            // Oldest first, so a partial recovery can resume without skipping older samples.
            Arrays.sort(active, Comparator.nullsLast(Comparator.comparingLong(StatusBarNotification::getPostTime)));
            long now = System.currentTimeMillis();
            int count = 0;
            for (StatusBarNotification item : active) {
                if (own(item)) continue;
                if (!manual && !Recovery.eligible(since, item.getPostTime(), now)) continue;
                receive(item, manual, !manual);
                count++;
            }
            return count;
        } catch (RuntimeException e) {
            return -1;
        }
    }

    @Override public void onNotificationPosted(StatusBarNotification item) {
        receive(item, false, false);
    }

    private void receive(StatusBarNotification item, boolean snapshot, boolean recovered) {
        if (own(item) || !store.enabled() || connection != this) return;
        long received = System.currentTimeMillis();
        store.enqueue(item.getKey(), item.getPostTime(), snapshot, () -> {
            Sample sample = read(item, received, snapshot);
            if (recovered) sample.event = "recovered";
            return sample;
        });
    }

    private String label(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException | RuntimeException ex) {
            String name = Rules.source(pkg);
            return name == null ? pkg : name;
        }
    }

    private static String value(CharSequence s) { return s == null ? "" : s.toString(); }

    private static String latest(Bundle fields) {
        if (Build.VERSION.SDK_INT < 30) return "";
        Parcelable[] entries = fields.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (entries == null || entries.length == 0) return "";
        List<Notification.MessagingStyle.Message> messages =
            Notification.MessagingStyle.Message.getMessagesFromBundleArray(entries);
        return messages.isEmpty() ? "" : value(messages.get(messages.size() - 1).getText());
    }

    private Sample read(StatusBarNotification item, long received, boolean snapshot) {
        String pkg = item.getPackageName(), app = label(pkg);
        Notification n = item.getNotification();
        boolean summary = (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
        try {
            Bundle fields = n.extras == null ? Bundle.EMPTY : n.extras;
            List<String> aux = new ArrayList<>();
            for (String key : new String[]{Notification.EXTRA_TITLE_BIG, Notification.EXTRA_SUB_TEXT,
                                         Notification.EXTRA_SUMMARY_TEXT})
                aux.add(value(fields.getCharSequence(key)));
            CharSequence[] lines = fields.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if (lines != null) for (CharSequence line : lines) aux.add(value(line));
            return Sample.capture(pkg, app, item.getId(), item.getPostTime(), received, summary,
                item.isOngoing(), snapshot, value(fields.getCharSequence(Notification.EXTRA_TITLE)),
                value(fields.getCharSequence(Notification.EXTRA_TEXT)),
                value(fields.getCharSequence(Notification.EXTRA_BIG_TEXT)), latest(fields), aux);
        } catch (RuntimeException ex) {
            Sample result = Sample.capture(pkg, app, item.getId(), item.getPostTime(), received, summary,
                item.isOngoing(), snapshot, "", "", "", "", Collections.emptyList());
            result.unreadable = true;
            return result;
        }
    }
}
