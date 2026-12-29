package io.leaf.bills;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** 纯原生 Canvas 矢量图标绘制器，基于 24x24 逻辑网格，零外部资源依赖。 */
final class Icons {
    enum Kind {
        LEDGER, LEDGER_FILL,
        STATS, STATS_FILL,
        SPACE, SPACE_FILL,
        SETTINGS, SETTINGS_FILL,
        PLUS, IMPORT, EXPORT,
        CHEVRON_LEFT, CHEVRON_RIGHT, CHEVRON_DOWN,
        BACK, REFRESH, SLIDERS,
        BELL, CLOUD, TAG, SPARKLE, BANK, PULSE,
        MOON, SUN, TRASH, INFO
    }

    private Icons() {}

    static Drawable of(Main a, Kind kind, int dpSize, int color) {
        int px = a.d(dpSize);
        VectorIcon icon = new VectorIcon(kind, px, color);
        icon.setBounds(0, 0, px, px);
        return icon;
    }

    /** 复用 res/drawable/leaf.xml 作为应用内品牌徽标，缺失时兜底绘制圆点。 */
    static Drawable leaf(Main a, int dpSize) {
        int px = a.d(dpSize);
        int id = a.getResources().getIdentifier("leaf", "drawable", a.getPackageName());
        if (id != 0) {
            Drawable d = a.getDrawable(id);
            if (d != null) {
                Drawable copy = d.mutate();
                copy.setBounds(0, 0, px, px);
                return copy;
            }
        }
        return of(a, Kind.LEDGER_FILL, dpSize, a.t.primary);
    }

    private static final class VectorIcon extends Drawable {
        private final Kind kind;
        private final int size;
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();
        private final int color;

        VectorIcon(Kind kind, int size, int color) {
            this.kind = kind;
            this.size = size;
            this.color = color;
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setColor(color);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(color);
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void setAlpha(int alpha) { stroke.setAlpha(alpha); fill.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { stroke.setColorFilter(filter); fill.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

        private int duotone() {
            return (color & 0x00FFFFFF) | 0x36000000;
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            float w = b.width() > 0 ? b.width() : size;
            float h = b.height() > 0 ? b.height() : size;
            float scale = Math.min(w, h) / 24f;
            c.save();
            c.translate(b.left + (w - 24f * scale) * 0.5f, b.top + (h - 24f * scale) * 0.5f);
            c.scale(scale, scale);
            stroke.setStrokeWidth(1.9f);
            fill.setColor(color);
            path.reset();
            switch (kind) {
                case LEDGER:
                case LEDGER_FILL:
                    rect.set(5f, 3.2f, 19f, 20.8f);
                    if (kind == Kind.LEDGER_FILL) {
                        fill.setColor(duotone());
                        c.drawRoundRect(rect, 2.8f, 2.8f, fill);
                    }
                    c.drawRoundRect(rect, 2.8f, 2.8f, stroke);
                    c.drawLine(8.5f, 8.6f, 15.5f, 8.6f, stroke);
                    c.drawLine(8.5f, 12.2f, 15.5f, 12.2f, stroke);
                    c.drawLine(8.5f, 15.8f, 12.6f, 15.8f, stroke);
                    break;
                case STATS:
                case STATS_FILL:
                    if (kind == Kind.STATS_FILL) {
                        fill.setColor(duotone());
                        rect.set(4.5f, 13.5f, 8.1f, 19.8f); c.drawRoundRect(rect, 1.2f, 1.2f, fill);
                        rect.set(10.2f, 8.8f, 13.8f, 19.8f); c.drawRoundRect(rect, 1.2f, 1.2f, fill);
                        rect.set(15.9f, 4.5f, 19.5f, 19.8f); c.drawRoundRect(rect, 1.2f, 1.2f, fill);
                    }
                    rect.set(4.5f, 13.5f, 8.1f, 19.8f); c.drawRoundRect(rect, 1.2f, 1.2f, stroke);
                    rect.set(10.2f, 8.8f, 13.8f, 19.8f); c.drawRoundRect(rect, 1.2f, 1.2f, stroke);
                    rect.set(15.9f, 4.5f, 19.5f, 19.8f); c.drawRoundRect(rect, 1.2f, 1.2f, stroke);
                    c.drawLine(3.2f, 19.8f, 20.8f, 19.8f, stroke);
                    break;
                case SPACE:
                case SPACE_FILL:
                    if (kind == Kind.SPACE_FILL) {
                        fill.setColor(duotone());
                        c.drawCircle(12f, 12f, 8.5f, fill);
                    }
                    c.drawCircle(12f, 12f, 8.5f, stroke);
                    c.drawLine(3.7f, 12f, 20.3f, 12f, stroke);
                    rect.set(8.2f, 3.6f, 15.8f, 20.4f);
                    c.drawOval(rect, stroke);
                    break;
                case SETTINGS:
                case SETTINGS_FILL:
                    if (kind == Kind.SETTINGS_FILL) {
                        fill.setColor(duotone());
                        c.drawCircle(12f, 12f, 6.2f, fill);
                    }
                    c.drawCircle(12f, 12f, 3.0f, stroke);
                    c.drawCircle(12f, 12f, 6.2f, stroke);
                    for (int i = 0; i < 8; i++) {
                        double rad = Math.toRadians(i * 45);
                        float cos = (float) Math.cos(rad), sin = (float) Math.sin(rad);
                        c.drawLine(12f + cos * 6.5f, 12f + sin * 6.5f, 12f + cos * 8.9f, 12f + sin * 8.9f, stroke);
                    }
                    break;
                case PLUS:
                    stroke.setStrokeWidth(2.2f);
                    c.drawLine(12f, 5.2f, 12f, 18.8f, stroke);
                    c.drawLine(5.2f, 12f, 18.8f, 12f, stroke);
                    break;
                case IMPORT:
                    path.moveTo(4.5f, 14.8f); path.lineTo(4.5f, 18.2f);
                    path.quadTo(4.5f, 19.5f, 5.8f, 19.5f); path.lineTo(18.2f, 19.5f);
                    path.quadTo(19.5f, 19.5f, 19.5f, 18.2f); path.lineTo(19.5f, 14.8f);
                    c.drawPath(path, stroke);
                    c.drawLine(12f, 4.5f, 12f, 14.5f, stroke);
                    path.reset(); path.moveTo(8.3f, 10.8f); path.lineTo(12f, 14.6f); path.lineTo(15.7f, 10.8f);
                    c.drawPath(path, stroke);
                    break;
                case EXPORT:
                    path.moveTo(4.5f, 14.8f); path.lineTo(4.5f, 18.2f);
                    path.quadTo(4.5f, 19.5f, 5.8f, 19.5f); path.lineTo(18.2f, 19.5f);
                    path.quadTo(19.5f, 19.5f, 19.5f, 18.2f); path.lineTo(19.5f, 14.8f);
                    c.drawPath(path, stroke);
                    c.drawLine(12f, 14.5f, 12f, 4.5f, stroke);
                    path.reset(); path.moveTo(8.3f, 8.2f); path.lineTo(12f, 4.4f); path.lineTo(15.7f, 8.2f);
                    c.drawPath(path, stroke);
                    break;
                case CHEVRON_LEFT:
                    path.moveTo(14.6f, 6.2f); path.lineTo(8.8f, 12f); path.lineTo(14.6f, 17.8f);
                    c.drawPath(path, stroke);
                    break;
                case CHEVRON_RIGHT:
                    path.moveTo(9.4f, 6.2f); path.lineTo(15.2f, 12f); path.lineTo(9.4f, 17.8f);
                    c.drawPath(path, stroke);
                    break;
                case CHEVRON_DOWN:
                    path.moveTo(6.4f, 9.4f); path.lineTo(12f, 15.0f); path.lineTo(17.6f, 9.4f);
                    c.drawPath(path, stroke);
                    break;
                case BACK:
                    c.drawLine(19f, 12f, 5.5f, 12f, stroke);
                    path.moveTo(11.2f, 6.3f); path.lineTo(5.5f, 12f); path.lineTo(11.2f, 17.7f);
                    c.drawPath(path, stroke);
                    break;
                case REFRESH:
                    rect.set(4.8f, 4.8f, 19.2f, 19.2f);
                    c.drawArc(rect, 30f, 290f, false, stroke);
                    path.moveTo(15.8f, 4.5f); path.lineTo(18.9f, 7.6f); path.lineTo(14.8f, 8.8f);
                    c.drawPath(path, stroke);
                    break;
                case SLIDERS:
                    c.drawLine(4f, 7f, 20f, 7f, stroke);
                    c.drawLine(4f, 12f, 20f, 12f, stroke);
                    c.drawLine(4f, 17f, 20f, 17f, stroke);
                    c.drawCircle(9f, 7f, 2.0f, fill);
                    c.drawCircle(15.2f, 12f, 2.0f, fill);
                    c.drawCircle(10.5f, 17f, 2.0f, fill);
                    break;
                case BELL:
                    path.moveTo(6.5f, 16.5f); path.lineTo(17.5f, 16.5f);
                    path.lineTo(16.6f, 14.5f); path.lineTo(16.6f, 10.2f);
                    path.cubicTo(16.6f, 6.8f, 14.6f, 4.8f, 12f, 4.8f);
                    path.cubicTo(9.4f, 4.8f, 7.4f, 6.8f, 7.4f, 10.2f);
                    path.lineTo(7.4f, 14.5f); path.close();
                    c.drawPath(path, stroke);
                    rect.set(9.8f, 17.2f, 14.2f, 20.0f);
                    c.drawArc(rect, 10f, 160f, false, stroke);
                    break;
                case CLOUD:
                    path.moveTo(7.6f, 18.2f); path.lineTo(17.2f, 18.2f);
                    path.cubicTo(19.8f, 18.2f, 21f, 16.2f, 21f, 14.2f);
                    path.cubicTo(21f, 12.1f, 19.4f, 10.6f, 17.4f, 10.4f);
                    path.cubicTo(16.8f, 7.4f, 14.3f, 5.5f, 11.4f, 5.8f);
                    path.cubicTo(8.8f, 6.0f, 6.9f, 8.0f, 6.7f, 10.6f);
                    path.cubicTo(4.5f, 11.0f, 3.2f, 12.6f, 3.2f, 14.6f);
                    path.cubicTo(3.2f, 16.7f, 5.0f, 18.2f, 7.6f, 18.2f);
                    c.drawPath(path, stroke);
                    break;
                case TAG:
                    path.moveTo(4.5f, 11.4f); path.lineTo(4.5f, 5.6f);
                    path.quadTo(4.5f, 4.5f, 5.6f, 4.5f); path.lineTo(11.4f, 4.5f);
                    path.lineTo(19.6f, 12.7f); path.quadTo(20.4f, 13.5f, 19.6f, 14.3f);
                    path.lineTo(14.3f, 19.6f); path.quadTo(13.5f, 20.4f, 12.7f, 19.6f);
                    path.close();
                    c.drawPath(path, stroke);
                    c.drawCircle(8.6f, 8.6f, 1.3f, fill);
                    break;
                case SPARKLE:
                    path.moveTo(11f, 3.8f); path.lineTo(12.9f, 9.1f); path.lineTo(18.2f, 11f);
                    path.lineTo(12.9f, 12.9f); path.lineTo(11f, 18.2f); path.lineTo(9.1f, 12.9f);
                    path.lineTo(3.8f, 11f); path.lineTo(9.1f, 9.1f); path.close();
                    c.drawPath(path, stroke);
                    c.drawLine(18.5f, 4.2f, 18.5f, 7.2f, stroke);
                    c.drawLine(17f, 5.7f, 20f, 5.7f, stroke);
                    break;
                case BANK:
                    path.moveTo(3.8f, 9.2f); path.lineTo(12f, 4.2f); path.lineTo(20.2f, 9.2f); path.close();
                    c.drawPath(path, stroke);
                    c.drawLine(6.6f, 9.4f, 6.6f, 17.2f, stroke);
                    c.drawLine(12f, 9.4f, 12f, 17.2f, stroke);
                    c.drawLine(17.4f, 9.4f, 17.4f, 17.2f, stroke);
                    c.drawLine(3.8f, 19.4f, 20.2f, 19.4f, stroke);
                    break;
                case PULSE:
                    path.moveTo(3.2f, 12f); path.lineTo(7.2f, 12f); path.lineTo(9.8f, 5.8f);
                    path.lineTo(14.0f, 18.2f); path.lineTo(16.6f, 12f); path.lineTo(20.8f, 12f);
                    c.drawPath(path, stroke);
                    break;
                case MOON:
                    path.moveTo(19.2f, 14.3f);
                    path.cubicTo(17.8f, 15.0f, 16.2f, 15.2f, 14.5f, 14.7f);
                    path.cubicTo(11.3f, 13.7f, 9.5f, 10.4f, 10.4f, 7.2f);
                    path.cubicTo(10.7f, 6.1f, 11.2f, 5.1f, 12.0f, 4.3f);
                    path.cubicTo(7.8f, 4.5f, 4.5f, 8.0f, 4.7f, 12.3f);
                    path.cubicTo(4.9f, 16.6f, 8.5f, 19.9f, 12.8f, 19.7f);
                    path.cubicTo(15.7f, 19.6f, 18.1f, 17.5f, 19.2f, 14.3f);
                    path.close();
                    c.drawPath(path, stroke);
                    break;
                case SUN:
                    c.drawCircle(12f, 12f, 4.0f, stroke);
                    for (int i = 0; i < 8; i++) {
                        double rad = Math.toRadians(i * 45);
                        float cos = (float) Math.cos(rad), sin = (float) Math.sin(rad);
                        c.drawLine(12f + cos * 6.8f, 12f + sin * 6.8f, 12f + cos * 9.0f, 12f + sin * 9.0f, stroke);
                    }
                    break;
                case TRASH:
                    c.drawLine(4.8f, 7f, 19.2f, 7f, stroke);
                    path.moveTo(9.2f, 7f); path.lineTo(9.8f, 4.6f); path.lineTo(14.2f, 4.6f); path.lineTo(14.8f, 7f);
                    c.drawPath(path, stroke);
                    path.reset(); path.moveTo(6.6f, 7f); path.lineTo(7.5f, 18.6f);
                    path.quadTo(7.6f, 19.6f, 8.6f, 19.6f); path.lineTo(15.4f, 19.6f);
                    path.quadTo(16.4f, 19.6f, 16.5f, 18.6f); path.lineTo(17.4f, 7f);
                    c.drawPath(path, stroke);
                    c.drawLine(10.2f, 10.6f, 10.2f, 16.2f, stroke);
                    c.drawLine(13.8f, 10.6f, 13.8f, 16.2f, stroke);
                    break;
                case INFO:
                    c.drawCircle(12f, 12f, 8.5f, stroke);
                    c.drawCircle(12f, 8.2f, 1.0f, fill);
                    c.drawLine(12f, 11.4f, 12f, 16.2f, stroke);
                    break;
            }
            c.restore();
        }
    }
}
