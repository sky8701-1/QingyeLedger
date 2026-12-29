package io.leaf.bills;

/** Top-level pages appear in the bottom bar. Subpages return to their parent. */
enum Page {
    HOME("月度账本"),
    STATS("统计"),
    SPACE("空间"),
    SETTINGS("设置"),
    CAPTURE("自动记账", SETTINGS),
    CLOUD("云端同步", SETTINGS),
    CATEGORIES("智能分类", SETTINGS),
    AI("AI 辅助分类", CATEGORIES),
    WORDS("通知过滤词", SETTINGS),
    BANKS("银行通知", SETTINGS),
    DIAGNOSTICS("通知诊断", SETTINGS);

    final String title;
    final Page parent;

    Page(String title){this(title,null);}
    Page(String title,Page parent){this.title=title;this.parent=parent;}

    Page tab(){return parent==null?this:parent.tab();}

    // Local notification settings stay available even if the ledger or WebDAV config failed to load.
    boolean needsLedger(){return this==HOME||this==STATS||this==CLOUD||this==CATEGORIES||this==AI;}
}
