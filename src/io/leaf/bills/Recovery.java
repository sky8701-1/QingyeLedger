package io.leaf.bills;

/** Timing shared by the ledger and the standalone sampler, also tested on the desktop. */
final class Recovery {
    static final long PERIOD = 15 * 60_000L;
    static final long COOLDOWN = 30_000L;

    // One instance per foreground session. Count only committed listener callbacks.
    static final class LiveCount {
        int count;
        long last;

        boolean saved(String event, long committed) {
            if (!"posted".equals(event)) return false;
            count++;
            last = committed;
            return true;
        }
    }

    // Use elapsed time, so changes to the wall clock cannot disable or flood rebinds.
    // Negative means no request, zero means request now, positive means wait.
    static long waitMillis(boolean enabled, boolean granted, boolean connected, long last, long now) {
        if (!enabled || !granted || connected) return -1;
        if (last < 0 || now < last) return 0;
        return Math.max(0, COOLDOWN - (now - last));
    }

    static long retryDelay(int attempt) {
        return attempt >= 0 && attempt < 3 ? COOLDOWN << attempt : -1;
    }

    static boolean eligible(long since, long posted, long now) {
        return since > 0 && posted >= since && posted <= now;
    }

    // A notification id alone is not unique: tags, users and updates must stay distinct.
    // Only a digest is stored. The raw system key never enters a sample or export.
    static String token(String key, long posted) {
        return Book.hash("sampler-v1|" + posted + "|" + key);
    }
}
