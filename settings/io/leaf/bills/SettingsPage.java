package io.leaf.bills;

import android.content.res.ColorStateList;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.widget.LinearLayout;

/** Settings overview and shared navigation for its detail pages. */
final class SettingsPage {
    private final Main a;
    private final RuleSettings rules;
    private final SyncSettings sync;
    final CaptureSettings capture;
    final CategorySettings categories;
    final Monitor monitor;

    SettingsPage(Main owner){
        a=owner;
        capture=new CaptureSettings(a);
        categories=new CategorySettings(a);
        rules=new RuleSettings(a);
        monitor=new Monitor(a);
        sync=new SyncSettings(a);
    }

    void show(){
        if(a.page==Page.SETTINGS){
            overview();
            return;
        }
        LinearLayout head=a.box(true);
        a.fill(a.content,head);
        a.weight(head,a.label(a.page.title,24,a.ink,true));
        head.addView(a.button("返回"+a.page.parent.title,a.mint,a.green,()->a.go(a.page.parent)));
        a.gap(a.content,14);
        switch(a.page){
            case CAPTURE: capture.show();break;
            case CLOUD: sync.show();break;
            case CATEGORIES: categories.show();break;
            case AI: categories.ai.show();break;
            case WORDS: rules.words();break;
            case BANKS: rules.banks();break;
            case DIAGNOSTICS: monitor.center();break;
        }
    }

    private void overview(){
        a.txt(a.content,Page.SETTINGS.title,27,a.ink,true);
        a.gap(a.content,16);
        LinearLayout p=a.panel(a.white);
        a.pad(p,7,4,7,4);
        entry(p,Page.CAPTURE,capture.status());
        entry(p,Page.CLOUD,sync.status());
        entry(p,Page.CATEGORIES,categories.status());

        rules.section();
        monitor.section();

        a.txt(a.content,"关于青叶账本   1.7",16,a.ink,true);
        a.hint(a.content,"使用 Zip4j 2.12.0 和 Gson 2.14.0，遵循 Apache 2.0 许可。");
    }

    private void entry(LinearLayout panel,Page page,String summary){
        if(panel.getChildCount()>0){
            View line=new View(a);
            line.setBackgroundColor(a.muted);
            panel.addView(line,new LinearLayout.LayoutParams(-1,a.d(1)));
        }
        LinearLayout row=a.box(true),details=a.box(false);
        a.pad(row,10,12,10,12);
        a.weight(row,details);
        a.txt(details,page.title,18,a.ink,true);
        a.gap(details,4);
        a.txt(details,summary,13,a.sub,false);
        a.gap(row,10);
        row.addView(a.label("›",24,a.green,true));
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x19000000),a.shape(a.white,14),null));
        row.setContentDescription(page.title+"，"+summary);
        row.setFocusable(true);
        row.setOnClickListener(v->a.go(page));
        a.fill(panel,row);
    }
}
