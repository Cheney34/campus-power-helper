package cn.gdgm.powerwidget;

import android.graphics.drawable.GradientDrawable;

/**
 * 配色表，取自 miuix 开源设计系统的默认 token：
 *
 *   浅色  background #F7F7F7 · surfaceContainer #FFFFFF · onSurface #000000
 *   深色  background #242424 · surface #000000      · onSurface #F2F2F2
 *   文本  100% / 80%(CC) / 60%(99) / 40%(66)
 *   边框  light #D9D9D9 · dark #404040
 *
 * App 界面和小部件的底色都由这里统一给出，深浅色只换这一份表。
 */
public class Palette {

    public final boolean dark;
    public final int accent;
    public final int bg;          // 页面背景
    public final int card;        // 卡片
    public final int cardAlt;     // 卡片内嵌控件底
    public final int text;        // 主文本
    public final int text2;       // 次要文本（miuix onSurfaceSecondary）
    public final int text3;       // 说明文本（onSurfaceVariantSummary）
    public final int outline;     // 描边
    public final int divider;     // 分割线

    private Palette(boolean dark, int accent) {
        this.dark = dark;
        this.accent = accent;
        if (dark) {
            bg = 0xFF000000;
            card = 0xFF242424;
            cardAlt = 0xFF2D2D2D;
            text = 0xFFF2F2F2;
            text2 = 0xCCFFFFFF;
            text3 = 0x99FFFFFF;
            outline = 0xFF404040;
            divider = 0xFF393939;
        } else {
            bg = 0xFFF7F7F7;
            card = 0xFFFFFFFF;
            cardAlt = 0xFFF0F0F0;
            text = 0xFF000000;
            text2 = 0xCC000000;
            text3 = 0x99000000;
            outline = 0xFFD9D9D9;
            divider = 0xFFE0E0E0;
        }
    }

    public static Palette of(boolean dark, int accent) {
        return new Palette(dark, accent);
    }

    public static Palette current(android.content.Context c) {
        return of(Appearance.isDark(c), Appearance.accentColor(c));
    }

    /** miuix 卡片：圆角 18dp，纯色面 */
    public GradientDrawable cardBg() {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(18));
        d.setColor(card);
        return d;
    }

    /** 内嵌控件底（输入框、按钮底） */
    public GradientDrawable fieldBg() {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(12));
        d.setColor(cardAlt);
        return d;
    }

    /** 主按钮：胶囊形，强调色 */
    public GradientDrawable accentBg() {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{lighten(accent, 0.10f), accent});
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(26));
        return d;
    }

    /** 次按钮：胶囊形，浅色底 */
    public GradientDrawable softBg() {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(26));
        d.setColor(cardAlt);
        return d;
    }

    /** 描边胶囊（未选中的分段项） */
    public GradientDrawable ghostBg() {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(20));
        d.setColor(0x00000000);
        d.setStroke(dp(1), outline);
        return d;
    }

    private static float density = 0f;

    public static void initDensity(float d) {
        density = d;
    }

    static int dp(float v) {
        if (density <= 0f) density = 2.75f;
        return Math.round(v * density);
    }

    /** 把颜色往白色方向提亮一点，做按钮的轻微渐变 */
    static int lighten(int color, float f) {
        int a = (color >>> 24) & 0xFF;
        int r = (color >> 16) & 0xFF;
        int g = (color >> 8) & 0xFF;
        int b = color & 0xFF;
        r = Math.min(255, Math.round(r + (255 - r) * f));
        g = Math.min(255, Math.round(g + (255 - g) * f));
        b = Math.min(255, Math.round(b + (255 - b) * f));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
