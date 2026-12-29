package io.leaf.bills;

import android.content.Context;
import android.content.res.Configuration;

/** 浅色（青叶纸感）与深色（深林暗色）双主题设计令牌。 */
final class Theme {
    static final int FOLLOW = 0;
    static final int LIGHT = 1;
    static final int DARK = 2;
    static final String PREF_KEY = "theme";
    static final String[] MODE_LABELS = {"跟随系统", "浅色", "深色"};

    private static final Theme LIGHT_THEME = new Theme(false);
    private static final Theme DARK_THEME = new Theme(true);

    final boolean dark;
    final int bg, surface, surfaceAlt, border, divider;
    final int ink, sub, hint;
    final int primary, primaryDark, onPrimary;
    final int heroStart, heroEnd, heroInk, heroSub, heroLime, heroPill, heroDivider;
    final int tint, tintInk;
    final int income, refund, refundBg;
    final int alipay, alipayBg, local, localBg;
    final int warn, warnBg, danger, dangerBg;
    final int ripple, switchThumbOff, switchTrackOn, switchTrackOff;
    final int chartGrid, chartBase, chartBar, chartBarSelected, chartSlot, chartTipBg, chartTipInk;
    final int[] chartColors;

    private Theme(boolean dark) {
        this.dark = dark;
        if (!dark) {
            bg = 0xFFF4F6F1;
            surface = 0xFFFFFFFF;
            surfaceAlt = 0xFFEBF0EC;
            border = 0xFFE2EAE5;
            divider = 0xFFEDF2EE;
            ink = 0xFF17392F;
            sub = 0xFF556D65;
            hint = 0xFF879C95;
            primary = 0xFF125748;
            primaryDark = 0xFF0D4337;
            onPrimary = 0xFFFFFFFF;
            heroStart = 0xFF166855;
            heroEnd = 0xFF0E473B;
            heroInk = 0xFFFFFFFF;
            heroSub = 0xFFCFEADA;
            heroLime = 0xFFE0F5AE;
            heroPill = 0x24FFFFFF;
            heroDivider = 0x26FFFFFF;
            tint = 0xFFDCEEE4;
            tintInk = 0xFF125748;
            income = 0xFF126B54;
            refund = 0xFF2E6F40;
            refundBg = 0xFFE5F4E6;
            alipay = 0xFF236298;
            alipayBg = 0xFFE4F0FB;
            local = 0xFF7A5B2E;
            localBg = 0xFFF5EDE0;
            warn = 0xFF9A5810;
            warnBg = 0xFFFFF3DF;
            danger = 0xFFB83A3A;
            dangerBg = 0xFFFDECEC;
            ripple = 0x18000000;
            switchThumbOff = 0xFFFFFFFF;
            switchTrackOn = 0x66125748;
            switchTrackOff = 0xFFD0DCD6;
            chartGrid = 0xFFE7EFEA;
            chartBase = 0xFFD2DFD8;
            chartBar = 0xFF7BBAA2;
            chartBarSelected = 0xFF125748;
            chartSlot = 0x55DCEEE4;
            chartTipBg = 0xFF125748;
            chartTipInk = 0xFFFFFFFF;
            chartColors = new int[]{
                0xFF136450, 0xFF72B6A0, 0xFFE9AD54, 0xFF5487B2, 0xFFCE7863, 0xFF8479B3, 0xFFA8B8B0
            };
        } else {
            bg = 0xFF0F1614;
            surface = 0xFF17221F;
            surfaceAlt = 0xFF202F2B;
            border = 0xFF263833;
            divider = 0xFF22312D;
            ink = 0xFFE6F0EC;
            sub = 0xFF91A9A1;
            hint = 0xFF637A73;
            primary = 0xFF39A886;
            primaryDark = 0xFF247960;
            onPrimary = 0xFF08241C;
            heroStart = 0xFF1B5E4D;
            heroEnd = 0xFF113B31;
            heroInk = 0xFFF1FAF6;
            heroSub = 0xFFB4D8C8;
            heroLime = 0xFFD3F09D;
            heroPill = 0x22FFFFFF;
            heroDivider = 0x26FFFFFF;
            tint = 0xFF1C3A31;
            tintInk = 0xFF74D4B5;
            income = 0xFF4CC89F;
            refund = 0xFF8BD99D;
            refundBg = 0xFF1D3825;
            alipay = 0xFF75B8F2;
            alipayBg = 0xFF1B2F44;
            local = 0xFFDEC08B;
            localBg = 0xFF352C1F;
            warn = 0xFFF0B566;
            warnBg = 0xFF382A18;
            danger = 0xFFF07C7C;
            dangerBg = 0xFF3A1E20;
            ripple = 0x22FFFFFF;
            switchThumbOff = 0xFFB6C8C1;
            switchTrackOn = 0x7739A886;
            switchTrackOff = 0xFF334741;
            chartGrid = 0xFF23332E;
            chartBase = 0xFF314740;
            chartBar = 0xFF357A66;
            chartBarSelected = 0xFF4AC99F;
            chartSlot = 0x441C3A31;
            chartTipBg = 0xFF39A886;
            chartTipInk = 0xFF08241C;
            chartColors = new int[]{
                0xFF39A886, 0xFF7BC7AF, 0xFFEBB866, 0xFF6FA7D6, 0xFFDF8D79, 0xFFA297D1, 0xFF7C928B
            };
        }
    }

    static boolean isDark(Context context, int mode) {
        if (mode == LIGHT) return false;
        if (mode == DARK) return true;
        int mask = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mask == Configuration.UI_MODE_NIGHT_YES;
    }

    static Theme of(boolean dark) {
        return dark ? DARK_THEME : LIGHT_THEME;
    }

    /** 为首页流水分类圆点返回稳定且协调的自然色。 */
    int categoryColor(String category) {
        if (category == null || category.isEmpty() || "其他".equals(category)) return chartColors[6];
        if ("退款".equals(category)) return refund;
        int hash = 0;
        for (int i = 0; i < category.length(); i++) hash = hash * 31 + category.charAt(i);
        return chartColors[(hash & 0x7FFFFFFF) % (chartColors.length - 1)];
    }
}
