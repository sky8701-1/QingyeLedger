package io.leaf.bills;

import static io.leaf.bills.Check.ok;
import java.nio.charset.StandardCharsets;

final class CaptureCheck {
    static void run() throws Exception {
        long now = 1798100000123L, start = now - 200;
        Rules.Config rules = new Rules.Config();
        ok(CapturePolicy.recoverable(rules, Book.ALIPAY, start, 0, start, now)
            && !CapturePolicy.recoverable(rules, Book.WECHAT, start, 0, start - 1, now)
            && !CapturePolicy.recoverable(rules, Book.WECHAT, start, 0, now + 1, now)
            && !CapturePolicy.recoverable(rules, Book.WECHAT, 0, 0, now, now),
            "ledger recovery respects the active window, pause and clock");
        ok(!CapturePolicy.recoverable(rules, "io.leaf.bills", start, 0, now, now)
            && !CapturePolicy.recoverable(rules, "other.app", start, 0, now, now)
            && !CapturePolicy.recoverable(rules, "cmb.pb", start, 0, now, now),
            "ledger recovery excludes self, unknown and disabled banks");
        rules.banks.add("cmb.pb");
        Rules.Config changed = new Rules.Config();
        ok(!CapturePolicy.filtersChanged(rules, changed), "bank selection leaves other recovery windows intact");
        changed.loose = false;
        ok(CapturePolicy.filtersChanged(rules, changed), "strictness change prevents retroactive capture");
        changed.loose = true;
        changed.disabled.add("测试过滤");
        ok(CapturePolicy.filtersChanged(rules, changed), "filter changes start a new recovery boundary");
        ok(CapturePolicy.sourceCurrent(start, start, now)
            && !CapturePolicy.sourceCurrent(start, now, now) && !CapturePolicy.sourceCurrent(now, now, now - 1),
            "a new bank grant invalidates previously queued and delayed notifications");
        ok(CapturePolicy.window(start, false, now) == start && CapturePolicy.window(0, false, now) == now
            && CapturePolicy.window(start, true, now) == now,
            "ledger recovery preserves ordinary reconnects but resets after reviewing access");
        ok(!CapturePolicy.recoverable(rules, "cmb.pb", start, now, now - 1, now)
            && CapturePolicy.recoverable(rules, "cmb.pb", start, now, now, now),
            "ledger recovery ignores notices predating bank consent");
        ok(CapturePolicy.current(start, start) && !CapturePolicy.current(start, now)
            && !CapturePolicy.current(0, 0) && !CapturePolicy.current(start, 0),
            "capture queued before a pause cannot enter a later session");

        CapturePolicy.Recent recent = new CapturePolicy.Recent(null);
        String uid = CapturePolicy.identity("temporary-key", now);
        ok(!recent.contains(uid) && recent.add(uid) && !recent.add(uid),
            "ledger recovery marks each successful delivery once");
        byte[] persisted = recent.encode();
        recent = new CapturePolicy.Recent(persisted);
        ok(recent.contains(uid) && !new String(persisted, StandardCharsets.UTF_8).contains("temporary-key")
            && !recent.contains(CapturePolicy.identity("temporary-key", now + 1))
            && !recent.contains(CapturePolicy.identity("another-key", now)),
            "ledger recovery remembers opaque identities across restarts and permits updates");
        for (int i = 1; i <= CapturePolicy.Recent.LIMIT; i++)
            recent.add(CapturePolicy.identity("temporary-key", now + i));
        ok(!recent.contains(uid) && recent.contains(CapturePolicy.identity("temporary-key", now + 1)),
            "ledger recovery bounds the encrypted history");

        CapturePolicy.Session session = new CapturePolicy.Session();
        session.received(now);
        session.received(now + 1);
        session.committed(session, true, now + 2);
        session.committed(new CapturePolicy.Session(), false, now + 3);
        ok(session.live == 2 && session.last == now + 1 && session.saved == 0,
            "capture receipts exclude recovered and previous-session writes");
        session.committed(session, false, now + 4);
        ok(session.saved == 1 && session.lastSave == now + 4, "capture foreground save count follows successful writes");
    }
}
