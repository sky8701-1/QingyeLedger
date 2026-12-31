package io.leaf.bills;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;

/** Ledger-only recovery rules. No notification text, amounts or package list in the receipt cache. */
final class CapturePolicy {
    static long window(long prior, boolean reviewedAccess, long now) {
        return prior == 0 || reviewedAccess ? now : prior;
    }

    static boolean filtersChanged(Rules.Config before, Rules.Config after) {
        return before.loose != after.loose || before.useWords != after.useWords
            || !before.words.equals(after.words) || !before.disabled.equals(after.disabled);
    }

    static boolean sourceCurrent(long original, long current, long posted) {
        return original == current && (current == 0 || posted >= current);
    }

    static boolean recoverable(Rules.Config config, String pkg, long since, long ruleSince, long posted, long now) {
        return config.accepts(pkg) && Recovery.eligible(since, posted, now) && posted >= ruleSince;
    }

    static boolean current(long receivedIn, long activeSince) {
        return receivedIn > 0 && receivedIn == activeSince;
    }

    static String identity(String key, long posted) {
        return Book.hash("payment-notice-v1|" + posted + "|" + key);
    }

    // Vault.IO only. Book and Inbox still enforce their own durable deduplication.
    static final class Recent {
        static final int LIMIT = 1000;
        private final LinkedHashSet<String> ids = new LinkedHashSet<>();

        Recent(byte[] data) {
            if (data != null) for (String id : new String(data, StandardCharsets.US_ASCII).split("\n"))
                if (id.length() == 43) add(id);
        }

        boolean contains(String id) { return ids.contains(id); }

        boolean add(String id) {
            if (!ids.add(id)) return false;
            if (ids.size() > LIMIT) ids.remove(ids.iterator().next());
            return true;
        }

        byte[] encode() {
            return String.join("\n", ids).getBytes(StandardCharsets.US_ASCII);
        }
    }

    // Main thread only. A queued write must not increase the next session's counters.
    static final class Session {
        int live, saved;
        long last, lastSave;

        void received(long now) {
            live++;
            last = now;
        }

        void committed(Session origin, boolean recovered, long now) {
            if (origin != this || recovered) return;
            saved++;
            lastSave = now;
        }
    }
}
