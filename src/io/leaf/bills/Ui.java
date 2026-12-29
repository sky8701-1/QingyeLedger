package io.leaf.bills;

import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Switch;
import android.widget.TextView;
import java.util.function.IntConsumer;

/** 统一原生组件工厂：承载卡片、按钮层级、金额排版、分段切换器、横滑芯片、圆角输入框与弹窗样式。 */
final class Ui {
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private Ui() {}

    static GradientDrawable round(Main a, int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(a.d(radiusDp));
        return g;
    }

    static GradientDrawable outlined(Main a, int fill, int strokeColor, int strokeDp, int radiusDp) {
        GradientDrawable g = round(a, fill, radiusDp);
        g.setStroke(Math.max(1, a.d(strokeDp)), strokeColor);
        return g;
    }

    static GradientDrawable gradient(Main a, int start, int end, int radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{start, end});
        g.setCornerRadius(a.d(radiusDp));
        return g;
    }

    static RippleDrawable ripple(Main a, Drawable base) {
        return new RippleDrawable(ColorStateList.valueOf(a.t.ripple), base, null);
    }

    static RippleDrawable rippleRound(Main a, int fill, int radiusDp) {
        int alpha = fill >>> 24;
        Drawable content = alpha == 0 ? null : round(a, fill, radiusDp);
        Drawable mask = alpha == 0xFF ? null : round(a, 0xFFFFFFFF, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(a.t.ripple), content, mask);
    }

    static RippleDrawable rippleOutlined(Main a, int fill, int strokeColor, int radiusDp) {
        int alpha = fill >>> 24;
        Drawable content = outlined(a, fill, strokeColor, 1, radiusDp);
        Drawable mask = alpha == 0xFF ? null : round(a, 0xFFFFFFFF, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(a.t.ripple), content, mask);
    }

    /** 卡片容器：自带 1dp 极浅描边与柔和层次。 */
    static LinearLayout card(Main a, LinearLayout parent) {
        LinearLayout p = a.box(false);
        p.setBackground(outlined(a, a.t.surface, a.t.border, 1, 20));
        if (!a.t.dark) p.setElevation(a.d(1));
        a.pad(p, 16, 16, 16, 16);
        if (parent != null) {
            a.fill(parent, p);
            a.gap(parent, 14);
        }
        return p;
    }

    /** 列表型卡片容器：缩减上下内边距供多行项目紧密排布。 */
    static LinearLayout listCard(Main a, LinearLayout parent) {
        LinearLayout p = card(a, parent);
        a.pad(p, 14, 4, 14, 4);
        return p;
    }

    /** 青叶渐变主概览卡。 */
    static LinearLayout heroCard(Main a, LinearLayout parent) {
        LinearLayout p = a.box(false);
        GradientDrawable bg = gradient(a, a.t.heroStart, a.t.heroEnd, 22);
        bg.setStroke(Math.max(1, a.d(1) / 2), 0x20FFFFFF);
        p.setBackground(bg);
        p.setElevation(a.t.dark ? a.d(2) : a.d(4));
        a.pad(p, 18, 16, 18, 16);
        if (parent != null) {
            a.fill(parent, p);
            a.gap(parent, 14);
        }
        return p;
    }

    /** 金额排版：等宽数字（tnum）+ 符号与小数位轻缩，增强财务可读性。 */
    static SpannableString moneySpan(String prefix, String amount, float prefixScale, float decimalScale) {
        String text = prefix + amount;
        SpannableString span = new SpannableString(text);
        if (!prefix.isEmpty() && prefixScale < 0.99f) {
            span.setSpan(new RelativeSizeSpan(prefixScale), 0, prefix.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        int dot = text.lastIndexOf('.');
        if (dot >= prefix.length() && decimalScale < 0.99f) {
            span.setSpan(new RelativeSizeSpan(decimalScale), dot, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return span;
    }

    static TextView moneyView(Main a, String prefix, long fen, int sizeSp, int color,
                              float prefixScale, float decimalScale, boolean autoSize) {
        TextView t = new TextView(a);
        t.setText(moneySpan(prefix, Book.money(fen), prefixScale, decimalScale));
        t.setTextColor(color);
        t.setTextSize(sizeSp);
        t.setTypeface(MEDIUM);
        t.setIncludeFontPadding(false);
        t.setFontFeatureSettings("tnum");
        t.setMaxLines(1);
        if (autoSize) {
            t.setAutoSizeTextTypeUniformWithConfiguration(11, sizeSp, 1, TypedValue.COMPLEX_UNIT_SP);
        }
        return t;
    }

    static TextView btnPrimary(Main a, String text, Runnable click) {
        return makeButton(a, text, null, a.t.primary, a.t.onPrimary, 0, 46, 14, 14, click);
    }

    static TextView btnTonal(Main a, String text, Runnable click) {
        return makeButton(a, text, null, a.t.tint, a.t.tintInk, 0, 44, 14, 14, click);
    }

    static TextView btnOutline(Main a, String text, int fg, Runnable click) {
        return makeButton(a, text, null, a.t.surface, fg, a.t.border, 44, 14, 14, click);
    }

    static TextView btnDanger(Main a, String text, Runnable click) {
        return makeButton(a, text, null, a.t.dangerBg, a.t.danger, 0, 44, 14, 14, click);
    }

    static TextView btnCompact(Main a, String text, Icons.Kind icon, int bg, int fg, int stroke, Runnable click) {
        TextView t = makeButton(a, text, icon, bg, fg, stroke, 34, 17, 13, click);
        a.pad(t, icon != null ? 10 : 12, 6, 12, 6);
        return t;
    }

    private static TextView makeButton(Main a, String text, Icons.Kind icon, int bg, int fg, int stroke,
                                       int minHeightDp, int radiusDp, int textSp, Runnable click) {
        TextView t = a.label(text, textSp, fg, true);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(a.d(minHeightDp));
        t.setBackground(stroke != 0 ? rippleOutlined(a, bg, stroke, radiusDp) : rippleRound(a, bg, radiusDp));
        a.pad(t, 12, 8, 12, 8);
        if (icon != null) {
            t.setCompoundDrawables(Icons.of(a, icon, 15, fg), null, null, null);
            t.setCompoundDrawablePadding(a.d(5));
        }
        t.setOnClickListener(v -> click.run());
        t.setFocusable(true);
        return t;
    }

    static ImageView iconButton(Main a, Icons.Kind kind, int bg, int fg, int stroke, String desc, Runnable click) {
        ImageView iv = new ImageView(a);
        iv.setImageDrawable(Icons.of(a, kind, 19, fg));
        iv.setScaleType(ImageView.ScaleType.CENTER);
        int alpha = bg >>> 24;
        Drawable content = stroke != 0 ? outlined(a, bg, stroke, 1, 19) : (alpha == 0 ? null : round(a, bg, 19));
        Drawable mask = alpha == 0xFF ? null : round(a, 0xFFFFFFFF, 19);
        iv.setBackground(new RippleDrawable(ColorStateList.valueOf(a.t.ripple), content, mask));
        iv.setContentDescription(desc);
        iv.setFocusable(true);
        iv.setOnClickListener(v -> click.run());
        iv.setLayoutParams(new LinearLayout.LayoutParams(a.d(38), a.d(38)));
        return iv;
    }

    static ImageView iconView(Main a, Icons.Kind kind, int dpSize, int color) {
        ImageView iv = new ImageView(a);
        iv.setImageDrawable(Icons.of(a, kind, dpSize, color));
        iv.setLayoutParams(new LinearLayout.LayoutParams(a.d(dpSize), a.d(dpSize)));
        return iv;
    }

    /** 图标圆角方形底托（设置项/提示条等）。 */
    static LinearLayout iconBox(Main a, Icons.Kind kind, int bg, int fg, int boxDp, int iconDp) {
        LinearLayout wrap = a.box(true);
        wrap.setGravity(Gravity.CENTER);
        wrap.setBackground(round(a, bg, 11));
        wrap.addView(iconView(a, kind, iconDp, fg));
        wrap.setLayoutParams(new LinearLayout.LayoutParams(a.d(boxDp), a.d(boxDp)));
        return wrap;
    }

    /** 首页右下角悬浮记账胶囊（FAB）。 */
    static TextView fab(Main a, String text, Runnable click) {
        TextView t = a.label(text, 15, a.t.onPrimary, true);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(a.d(50));
        GradientDrawable bg = gradient(a, a.t.primary, a.t.primaryDark, 25);
        t.setBackground(ripple(a, bg));
        t.setElevation(a.d(6));
        t.setCompoundDrawables(Icons.of(a, Icons.Kind.PLUS, 18, a.t.onPrimary), null, null, null);
        t.setCompoundDrawablePadding(a.d(6));
        a.pad(t, 18, 12, 20, 12);
        t.setOnClickListener(v -> click.run());
        t.setFocusable(true);
        return t;
    }

    static View divider(Main a, int leftMarginDp) {
        View v = new View(a);
        v.setBackgroundColor(a.t.divider);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, a.d(1)));
        if (leftMarginDp > 0) lp.leftMargin = a.d(leftMarginDp);
        v.setLayoutParams(lp);
        return v;
    }

    static TextView badge(Main a, String text, int bg, int fg) {
        TextView t = a.label(text, 11, fg, true);
        t.setBackground(round(a, bg, 8));
        a.pad(t, 7, 3, 7, 3);
        t.setMaxLines(1);
        return t;
    }

    static TextView sectionHeader(Main a, String text) {
        TextView t = a.label(text, 12, a.t.sub, true);
        a.pad(t, 4, 2, 4, 8);
        return t;
    }

    /** 统一圆角填充输入框（聚焦时自动切换青绿描边）。 */
    static EditText input(Main a, LinearLayout parent, String title, boolean secret) {
        a.gap(parent, 10);
        if (title != null && !title.isEmpty()) {
            a.txt(parent, title, 13, a.t.sub, false);
            a.gap(parent, 5);
        }
        EditText e = new EditText(a.themed);
        e.setSingleLine(true);
        e.setTextSize(15);
        e.setTextColor(a.t.ink);
        e.setHintTextColor(a.t.hint);
        e.setMinHeight(a.d(46));
        a.pad(e, 13, 10, 13, 10);
        e.setBackground(inputBackground(a));
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        e.setSaveEnabled(false);
        e.setInputType(InputType.TYPE_CLASS_TEXT | (secret
            ? InputType.TYPE_TEXT_VARIATION_PASSWORD
            : InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        a.fill(parent, e);
        return e;
    }

    private static Drawable inputBackground(Main a) {
        StateListDrawable states = new StateListDrawable();
        GradientDrawable focused = round(a, a.t.surface, 13);
        focused.setStroke(Math.max(2, a.d(2)), a.t.primary);
        GradientDrawable disabled = outlined(a, a.t.bg, a.t.divider, 1, 13);
        GradientDrawable normal = outlined(a, a.t.surfaceAlt, a.t.border, 1, 13);
        states.addState(new int[]{-android.R.attr.state_enabled}, disabled);
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{}, normal);
        return states;
    }

    /** 统一分段切换器（支持 2-3 项，支持 -1 未选态用于待核对方向核验）。 */
    static final class Segmented {
        final LinearLayout view;
        private final Main a;
        private final TextView[] items;
        private int selected;
        private IntConsumer listener;

        Segmented(Main a, String[] labels, int initial, boolean compact, boolean wrapItems, IntConsumer onChange) {
            this.a = a;
            this.selected = initial;
            this.listener = onChange;
            view = a.box(true);
            view.setBackground(outlined(a, a.t.surfaceAlt, a.t.border, 1, compact ? 12 : 14));
            a.pad(view, 3, 3, 3, 3);
            items = new TextView[labels.length];
            for (int i = 0; i < labels.length; i++) {
                final int idx = i;
                if (i > 0) a.gap(view, 2);
                TextView tab = a.label(labels[i], compact ? 13 : 14, a.t.sub, true);
                tab.setGravity(Gravity.CENTER);
                tab.setSingleLine(true);
                tab.setEllipsize(TextUtils.TruncateAt.END);
                tab.setMinHeight(a.d(compact ? 32 : 38));
                if (wrapItems) {
                    tab.setMinWidth(a.d(52));
                    a.pad(tab, 12, 5, 12, 5);
                } else {
                    a.pad(tab, compact ? 5 : 6, 5, compact ? 5 : 6, 5);
                }
                tab.setFocusable(true);
                tab.setOnClickListener(v -> select(idx, true));
                items[i] = tab;
                if (wrapItems) view.addView(tab, new LinearLayout.LayoutParams(-2, -2));
                else a.weight(view, tab);
            }
            applyVisual();
        }

        int selected() { return selected; }

        void setOnChange(IntConsumer onChange) { this.listener = onChange; }

        void select(int index, boolean notify) {
            if (index == selected) return;
            selected = index;
            applyVisual();
            if (notify && listener != null) listener.accept(index);
        }

        private void applyVisual() {
            for (int i = 0; i < items.length; i++) {
                boolean on = i == selected;
                TextView tab = items[i];
                tab.setSelected(on);
                tab.setTextColor(on ? a.t.primary : a.t.sub);
                if (on) {
                    Drawable bg = a.t.dark
                        ? outlined(a, a.t.surface, a.t.border, 1, 10)
                        : round(a, a.t.surface, 10);
                    tab.setBackground(ripple(a, bg));
                    tab.setElevation(a.t.dark ? 0 : a.d(1));
                } else {
                    tab.setBackground(rippleRound(a, 0x00000000, 10));
                    tab.setElevation(0);
                }
            }
        }
    }

    static Segmented segmented(Main a, String[] labels, int initial, boolean compact, IntConsumer onChange) {
        return new Segmented(a, labels, initial, compact, false, onChange);
    }

    static Segmented segmentedWrap(Main a, String[] labels, int initial, IntConsumer onChange) {
        return new Segmented(a, labels, initial, true, true, onChange);
    }

    /** 可横向滑动的筛选胶囊栏（解决窄屏与大字号下多标签挤压折行，并自动滚动居中选中项）。 */
    static HorizontalScrollView chips(Main a, String[] labels, int selected, IntConsumer onSelect) {
        HorizontalScrollView hsv = new HorizontalScrollView(a);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout row = a.box(true);
        a.pad(row, 1, 2, 1, 2);
        TextView activeChip = null;
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            if (i > 0) a.gap(row, 7);
            boolean on = i == selected;
            TextView chip = a.label(labels[i], 13, on ? a.t.onPrimary : a.t.sub, on);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setMinHeight(a.d(36));
            a.pad(chip, 14, 7, 14, 7);
            chip.setBackground(on
                ? rippleRound(a, a.t.primary, 18)
                : rippleOutlined(a, a.t.surface, a.t.border, 18));
            chip.setSelected(on);
            chip.setFocusable(true);
            chip.setOnClickListener(v -> onSelect.accept(idx));
            if (on) activeChip = chip;
            row.addView(chip);
        }
        hsv.addView(row);
        if (activeChip != null) {
            final TextView targetChip = activeChip;
            hsv.post(() -> {
                int target = targetChip.getLeft() - (hsv.getWidth() - targetChip.getWidth()) / 2;
                hsv.scrollTo(Math.max(0, target), 0);
            });
        }
        return hsv;
    }

    static Switch toggle(Main a, boolean checked, String desc) {
        Switch sw = new Switch(a.themed);
        sw.setChecked(checked);
        sw.setContentDescription(desc);
        ColorStateList thumb = new ColorStateList(
            new int[][]{
                new int[]{-android.R.attr.state_enabled},
                new int[]{android.R.attr.state_checked},
                new int[]{}
            },
            new int[]{a.t.hint, a.t.primary, a.t.switchThumbOff});
        ColorStateList track = new ColorStateList(
            new int[][]{
                new int[]{-android.R.attr.state_enabled},
                new int[]{android.R.attr.state_checked},
                new int[]{}
            },
            new int[]{a.t.divider, a.t.switchTrackOn, a.t.switchTrackOff});
        sw.setThumbTintList(thumb);
        sw.setTrackTintList(track);
        return sw;
    }

    static ProgressBar progress(Main a) {
        ProgressBar spinner = new ProgressBar(a.themed);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(a.t.primary));
        a.pad(spinner, 20, 18, 20, 18);
        return spinner;
    }

    static CheckBox checkBox(Main a, String text, boolean checked) {
        CheckBox cb = new CheckBox(a.themed);
        cb.setText(text);
        cb.setTextColor(a.t.ink);
        cb.setTextSize(14);
        cb.setChecked(checked);
        cb.setButtonTintList(new ColorStateList(
            new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
            new int[]{a.t.primary, a.t.sub}));
        a.pad(cb, 4, 8, 4, 8);
        return cb;
    }

    /** 结构化详情中的键值对行（左标签、右数值）。 */
    static void kvRow(Main a, LinearLayout parent, String key, String value, int valueColor, boolean bold) {
        if (parent.getChildCount() > 0) parent.addView(divider(a, 0));
        LinearLayout row = a.box(true);
        a.pad(row, 12, 10, 12, 10);
        TextView k = a.label(key, 13, a.t.sub, false);
        k.setMinWidth(a.d(72));
        row.addView(k);
        a.gap(row, 10);
        TextView v = a.label(value, 13, valueColor, bold);
        v.setGravity(Gravity.END);
        v.setFontFeatureSettings("tnum");
        a.weight(row, v);
        a.fill(parent, row);
    }

    /** 提示横幅（带左侧图标和右侧细箭头）。 */
    static LinearLayout banner(Main a, Icons.Kind icon, String text, int bg, int fg, Runnable click) {
        LinearLayout bar = a.box(true);
        bar.setBackground(rippleRound(a, bg, 15));
        a.pad(bar, 13, 11, 12, 11);
        bar.addView(iconView(a, icon, 17, fg));
        a.gap(bar, 9);
        TextView label = a.label(text, 13, fg, true);
        a.weight(bar, label);
        a.gap(bar, 6);
        bar.addView(iconView(a, Icons.Kind.CHEVRON_RIGHT, 16, fg));
        bar.setFocusable(true);
        bar.setOnClickListener(v -> click.run());
        return bar;
    }

    /** 居中空状态卡片（复用青叶品牌徽标）。 */
    static LinearLayout emptyCard(Main a, LinearLayout parent, String title, String note) {
        LinearLayout p = card(a, parent);
        p.setGravity(Gravity.CENTER_HORIZONTAL);
        a.pad(p, 20, 26, 20, 22);
        ImageView logo = new ImageView(a);
        logo.setImageDrawable(Icons.leaf(a, 46));
        p.addView(logo, new LinearLayout.LayoutParams(a.d(46), a.d(46)));
        a.gap(p, 12);
        TextView h = a.label(title, 18, a.t.ink, true);
        h.setGravity(Gravity.CENTER);
        a.fill(p, h);
        a.gap(p, 6);
        TextView d = a.label(note, 13, a.t.sub, false);
        d.setGravity(Gravity.CENTER);
        a.fill(p, d);
        return p;
    }

    /** 统一主题的 AlertDialog 构建器与圆角呈现。 */
    static AlertDialog.Builder dialogBuilder(Main a) {
        int style = a.t.dark
            ? android.R.style.Theme_Material_Dialog_Alert
            : android.R.style.Theme_Material_Light_Dialog_Alert;
        return new AlertDialog.Builder(a, style);
    }

    static AlertDialog showDialog(Main a, AlertDialog.Builder builder, boolean secure) {
        AlertDialog dialog = builder.create();
        Window w = dialog.getWindow();
        if (w != null) {
            w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            w.setBackgroundDrawable(new InsetDrawable(outlined(a, a.t.surface, a.t.border, 1, 22), a.d(18)));
        }
        dialog.show();
        tintDialogButtons(a, dialog);
        return dialog;
    }

    static void tintDialogButtons(Main a, AlertDialog dialog) {
        Button pos = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        Button neg = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        Button neu = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        if (pos != null) { pos.setTextColor(a.t.primary); pos.setTypeface(MEDIUM); }
        if (neg != null) neg.setTextColor(a.t.sub);
        if (neu != null) neu.setTextColor(a.t.tintInk);
    }
}
