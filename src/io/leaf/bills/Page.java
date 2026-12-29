package io.leaf.bills;

/** Top-level pages appear in the bottom bar. Subpages return to their parent. */
enum Page {
    HOME("月度账本"),
    CAPTURE("自动记账"),
    CLOUD("云端同步"),
    SETTINGS("设置"),
    WORDS("通知过滤词", SETTINGS),
    BANKS("银行通知", SETTINGS),
    DIAGNOSTICS("通知诊断", SETTINGS),
    SYNC_SETTINGS("同步设置", SETTINGS);

    final String title;
    final Page parent;

    Page(String title){this(title,null);}
    Page(String title,Page parent){this.title=title;this.parent=parent;}

    Page tab(){return parent==null?this:parent;}

    // Local notification settings stay available even if the ledger or WebDAV config failed to load.
    boolean needsLedger(){return tab()!=SETTINGS||this==SYNC_SETTINGS;}
}
