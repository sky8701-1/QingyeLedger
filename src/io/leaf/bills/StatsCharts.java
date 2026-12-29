package io.leaf.bills;

import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import java.math.BigDecimal;
import java.util.function.IntConsumer;

final class StatsCharts {
    private StatsCharts() {}

    static View trend(Main a, long[] values, boolean yearly, int selected, IntConsumer select) {
        return new Trend(a, values, yearly, selected, select);
    }

    private static float sp(Main a, int size) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, a.getResources().getDisplayMetrics());
    }

    // Keep tick values in fen until formatting, including for sub-yuan totals.
    private static String tick(double fen) {
        int scale = fen >= 100_000_000_000_000L ? 14 : fen >= 10_000_000_000L ? 10 : fen >= 1_000_000 ? 6 : 2;
        String unit = scale == 14 ? "万亿" : scale == 10 ? "亿" : scale == 6 ? "万" : "";
        return BigDecimal.valueOf(fen).movePointLeft(scale).stripTrailingZeros().toPlainString() + unit;
    }

    private static final class Trend extends View {
        final Main a;
        final long[] values;
        final String[] dates, ticks;
        final boolean yearly;
        final double ceiling;
        final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint tipText = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path barPath = new Path();
        final RectF rect = new RectF();
        final float[] topRadii = new float[8];
        final IntConsumer select;
        final int slop;
        final float left;
        float downX, downY;
        boolean dragging;
        int selected, tapped = -1;

        Trend(Main a, long[] values, boolean yearly, int selected, IntConsumer select) {
            super(a);
            this.a = a;
            this.values = values;
            this.yearly = yearly;
            this.select = select;
            this.selected = selected >= 0 && selected < values.length ? selected : -1;
            slop = ViewConfiguration.get(a).getScaledTouchSlop();

            text.setTextSize(Math.min(sp(a, 11), a.d(14)));
            text.setColor(a.t.sub);
            tipText.setTextSize(Math.min(sp(a, 11), a.d(13)));
            tipText.setTypeface(Ui.MEDIUM);
            tipText.setColor(a.t.chartTipInk);
            tipText.setTextAlign(Paint.Align.CENTER);

            gridPaint.setStyle(Paint.Style.STROKE);
            gridPaint.setStrokeWidth(Math.max(1, a.d(1) * 0.7f));
            gridPaint.setPathEffect(new DashPathEffect(new float[]{a.d(4), a.d(4)}, 0));

            dates = new String[values.length];
            long peak = 0;
            for (int i = 0; i < values.length; i++) {
                dates[i] = (i + 1) + (yearly ? "月" : "日");
                peak = Math.max(peak, values[i]);
            }
            // A 1/2/5 scale gives up to four intervals, without rounding a small bar to zero.
            double step = 1, target = peak / 4.0;
            while (step * 10 < target) step *= 10;
            if (step < target) step *= step * 2 >= target ? 2 : step * 5 >= target ? 5 : 10;
            int intervals = peak == 0 ? 4 : (int) Math.ceil(peak / step);
            ceiling = step * intervals;
            ticks = new String[intervals + 1];
            float width = 0;
            for (int i = 0; i < ticks.length; i++) {
                ticks[i] = peak == 0 && i > 0 ? "" : tick(step * i);
                width = Math.max(width, text.measureText(ticks[i]));
            }
            left = width + a.d(8);
            setClickable(values.length > 0);
            setFocusable(values.length > 0);
            describe();
        }

        private float slot() { return (getWidth() - left - a.d(4)) / Math.max(1, values.length); }

        @Override protected void onDraw(Canvas c) {
            float slot = slot(), right = left + slot * values.length;
            float textHeight = text.descent() - text.ascent();
            float tipHeight = (tipText.descent() - tipText.ascent()) + a.d(8);
            float top = tipHeight + a.d(8);
            float base = getHeight() - textHeight - a.d(10);
            if (slot <= 0 || top >= base || values.length == 0) return;
            float height = base - top;

            text.setTextAlign(Paint.Align.RIGHT);
            text.setColor(a.t.sub);
            paint.setStyle(Paint.Style.FILL);
            paint.setStrokeWidth(Math.max(1, a.d(1) * 0.7f));
            for (int i = 0; i < ticks.length; i++) {
                float y = base - height * i / (ticks.length - 1);
                if (i == 0) {
                    paint.setColor(a.t.chartBase);
                    c.drawLine(left, y, right, y, paint);
                } else {
                    gridPaint.setColor(a.t.chartGrid);
                    barPath.reset();
                    barPath.moveTo(left, y);
                    barPath.lineTo(right, y);
                    c.drawPath(barPath, gridPaint);
                }
                c.drawText(ticks[i], left - a.d(6), y - (text.ascent() + text.descent()) * 0.5f, text);
            }

            text.setTextAlign(Paint.Align.CENTER);
            float half = Math.min(slot * 0.34f, a.d(11));
            float radius = Math.min(half, a.d(5));
            float lastLeft = getWidth() - text.measureText(dates[dates.length - 1]);
            float lastRight = 0;
            float selectedX = -1, selectedTop = base;

            for (int i = 0; i < values.length; i++) {
                float x = left + (i + 0.5f) * slot;
                if (i == selected) {
                    selectedX = x;
                    paint.setColor(a.t.chartSlot);
                    rect.set(x - half - a.d(2), top, x + half + a.d(2), base);
                    c.drawRoundRect(rect, radius, radius, paint);
                }
                paint.setColor(i == selected ? a.t.chartBarSelected : a.t.chartBar);
                if (values[i] > 0) {
                    float h = Math.max(a.d(2), (float) (height * (values[i] / ceiling)));
                    float barTop = base - h;
                    if (i == selected) selectedTop = barTop;
                    float r = Math.min(radius, h);
                    topRadii[0] = r; topRadii[1] = r; topRadii[2] = r; topRadii[3] = r;
                    topRadii[4] = 0; topRadii[5] = 0; topRadii[6] = 0; topRadii[7] = 0;
                    barPath.reset();
                    rect.set(x - half, barTop, x + half, base);
                    barPath.addRoundRect(rect, topRadii, Path.Direction.CW);
                    c.drawPath(barPath, paint);
                } else if (i == selected) {
                    c.drawCircle(x, base - a.d(3), Math.min(a.d(3), half), paint);
                    selectedTop = base - a.d(6);
                }

                // Keep both end dates, thinning the interior labels for narrow displays.
                boolean last = i == values.length - 1;
                if (i != 0 && !last && (yearly ? i % 2 != 0 : (i + 1) % 5 != 0)) continue;
                float w = text.measureText(dates[i]) * 0.5f;
                float cx = Math.min(getWidth() - w, Math.max(w, x));
                if (!last && cx + w + a.d(5) > lastLeft) continue;
                if (cx - w >= lastRight || last) {
                    text.setColor(i == selected ? a.t.primary : a.t.sub);
                    c.drawText(dates[i], cx, getHeight() - text.descent(), text);
                    lastRight = cx + w + a.d(5);
                }
            }

            if (selected >= 0 && selectedX >= 0) {
                String pill = "¥" + Book.money(values[selected]);
                float pw = tipText.measureText(pill) + a.d(14);
                float halfW = pw * 0.5f;
                float cx = Math.max(left + halfW, Math.min(getWidth() - a.d(2) - halfW, selectedX));
                float bottomY = Math.max(tipHeight, selectedTop - a.d(5));
                float topY = bottomY - tipHeight;
                paint.setColor(a.t.chartTipBg);
                rect.set(cx - halfW, topY, cx + halfW, bottomY);
                c.drawRoundRect(rect, tipHeight * 0.5f, tipHeight * 0.5f, paint);
                tipText.setColor(a.t.chartTipInk);
                c.drawText(pill, cx, (topY + bottomY) * 0.5f - (tipText.ascent() + tipText.descent()) * 0.5f, tipText);
            }
        }

        private void describe() {
            String caption = yearly ? "每月金额" : "每日金额";
            if (selected >= 0) caption += "，" + dates[selected] + "，" + Book.money(values[selected]) + " 元";
            setContentDescription(caption + "，左右滑动查看");
        }

        private boolean choose(int i) {
            if (i == selected || i < 0 || i >= values.length) return false;
            selected = i;
            describe();
            invalidate();
            select.accept(i);
            return true;
        }

        private int index(float x) {
            return Math.max(0, Math.min(values.length - 1, (int) ((x - left) / slot())));
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX(), y = e.getY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (x < left || slot() <= 0 || values.length == 0) return false;
                    downX = x; downY = y; dragging = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!dragging) {
                        float dx = Math.abs(x - downX);
                        if (dx <= slop || dx <= Math.abs(y - downY)) return true;
                        getParent().requestDisallowInterceptTouchEvent(true);
                        dragging = true;
                    }
                    choose(index(x));
                    return true;
                case MotionEvent.ACTION_UP:
                    if (dragging) choose(index(x));
                    else if (Math.abs(y - downY) <= slop) { tapped = index(x); performClick(); }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    return true;
                default: return true;
            }
        }

        @Override public boolean performClick() {
            super.performClick();
            choose(tapped >= 0 ? tapped : selected + 1 < values.length ? selected + 1 : 0);
            tapped = -1;
            return true;
        }

        @Override public boolean onKeyDown(int key, KeyEvent event) {
            if (key == KeyEvent.KEYCODE_DPAD_RIGHT && choose(selected + 1)) return true;
            if (key == KeyEvent.KEYCODE_DPAD_LEFT && choose(selected - 1)) return true;
            return super.onKeyDown(key, event);
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setScrollable(values.length > 1);
            if (selected + 1 < values.length) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
            if (selected > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        }

        @Override public boolean performAccessibilityAction(int action, Bundle args) {
            if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) return choose(selected + 1);
            if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) return choose(selected - 1);
            return super.performAccessibilityAction(action, args);
        }
    }

    static View donut(Main a, long[] amounts, int[] colors, String label, String value) {
        View ring = new View(a) {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c) {
                float cx = getWidth() * 0.5f, cy = getHeight() * 0.5f;
                float size = Math.min(cx, cy), stroke = size * 0.22f, r = size - stroke * 0.5f - a.d(1);
                if (r <= 0) return;
                double total = 0;
                int count = 0;
                for (long amount : amounts) if (amount > 0) { total += amount; count++; }
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(stroke);
                if (count == 0) {
                    paint.setColor(a.t.divider);
                    c.drawCircle(cx, cy, r, paint);
                } else {
                    double angle = -90;
                    for (int i = 0; i < amounts.length; i++) {
                        if (amounts[i] <= 0) continue;
                        double sweep = 360.0 * amounts[i] / total;
                        float gap = count == 1 ? 0 : (float) Math.min(2.0, sweep * 0.16);
                        paint.setColor(i < colors.length ? colors[i] : a.t.divider);
                        c.drawArc(cx - r, cy - r, cx + r, cy + r, (float) angle + gap / 2, (float) sweep - gap, false, paint);
                        angle += sweep;
                    }
                }
                paint.setStyle(Paint.Style.FILL);
                paint.setTextAlign(Paint.Align.CENTER);
                float width = (r - stroke * 0.5f) * 1.78f;
                line(c, label, cx, cy - size * 0.16f, width, 11, a.t.sub, Typeface.DEFAULT);
                line(c, value, cx, cy + size * 0.16f, width, 18, a.t.ink, Ui.MEDIUM);
            }

            private void line(Canvas c, String s, float x, float y, float width, int size, int color, Typeface font) {
                paint.setTypeface(font);
                paint.setColor(color);
                paint.setTextSize(Math.min(sp(a, size), width * 0.20f));
                float measured = paint.measureText(s);
                if (measured > width) paint.setTextSize(paint.getTextSize() * width / measured);
                c.drawText(s, x, y - (paint.ascent() + paint.descent()) * 0.5f, paint);
            }
        };
        ring.setContentDescription(label + "，" + value);
        return ring;
    }
}
