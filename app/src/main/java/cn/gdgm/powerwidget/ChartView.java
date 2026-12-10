package cn.gdgm.powerwidget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import java.util.Locale;

/**
 * 用电曲线：三种模式
 *   MODE_HOUR  今日分时（横轴 0–24 点，纵轴累计用量）
 *   MODE_DAY   近 N 天（每天一个点，折线）
 *   MODE_BAR   周/月/年柱状（每天或每月一根）
 *
 * 纯 Canvas 画，不依赖第三方绘图库，深色/浅色只换三个颜色。
 */
public class ChartView extends View {

    public static final int MODE_HOUR = 0;
    public static final int MODE_DAY = 1;
    public static final int MODE_BAR = 2;

    private final Paint pLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pGrid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pInner = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path area = new Path();

    private int mode = MODE_HOUR;
    private float[] vals = new float[0];
    private String[] labels = new String[0];
    private String hint = "还没有数据";

    private int accent = 0xFFFF6900;
    private int cGrid = 0x14000000;
    private int cText = 0x99000000;
    private int cBg = 0xFFFFFFFF;

    private final float dp;

    public ChartView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        init();
    }

    public ChartView(Context c, AttributeSet a) {
        super(c, a);
        dp = c.getResources().getDisplayMetrics().density;
        init();
    }

    public ChartView(Context c, AttributeSet a, int s) {
        super(c, a, s);
        dp = c.getResources().getDisplayMetrics().density;
        init();
    }

    private void init() {
        pLine.setStyle(Paint.Style.STROKE);
        pLine.setStrokeWidth(d(2f));
        pLine.setStrokeCap(Paint.Cap.ROUND);
        pLine.setStrokeJoin(Paint.Join.ROUND);
        pFill.setStyle(Paint.Style.FILL);
        pGrid.setStyle(Paint.Style.STROKE);
        pGrid.setStrokeWidth(d(1f));
        pText.setTextSize(d(10f));
        pDot.setStyle(Paint.Style.FILL);
        pInner.setStyle(Paint.Style.FILL);
    }

    private float d(float v) {
        return v * dp;
    }

    // ==================== 数据 ====================

    /** 今日分时：hourly[i] 是第 i 小时结束时的累计用量，-1 表示还没到 */
    public void setHourly(float[] hourly) {
        mode = MODE_HOUR;
        int n = 0;
        for (int i = 0; i < hourly.length; i++) {
            if (hourly[i] >= 0) n = i;
        }
        float[] v = new float[n + 1];
        for (int i = 0; i <= n; i++) v[i] = Math.max(0, hourly[i] < 0 ? 0 : hourly[i]);
        vals = v;
        labels = null;
        invalidate();
    }

    /** 近 N 天：每天一个用量 */
    public void setDays(float[] perDay, String[] dayLabels) {
        mode = MODE_DAY;
        vals = perDay == null ? new float[0] : perDay;
        labels = dayLabels;
        invalidate();
    }

    /** 柱状：周/月/年视图，每格一根柱子 */
    public void setBars(float[] perSlot, String[] slotLabels) {
        mode = MODE_BAR;
        vals = perSlot == null ? new float[0] : perSlot;
        labels = slotLabels;
        invalidate();
    }

    public void setHint(String h) {
        hint = h;
        invalidate();
    }

    public void setColors(int accent, int grid, int text, int bg) {
        this.accent = accent;
        this.cGrid = grid;
        this.cText = text;
        this.cBg = bg;
        pLine.setColor(accent);
        pDot.setColor(accent);
        pGrid.setColor(grid);
        pText.setColor(text);
        pInner.setColor(bg);
        invalidate();
    }

    // ==================== 绘制 ====================

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        float pl = d(32f), pr = d(10f), pt = d(12f), pb = d(20f);
        float plotW = w - pl - pr;
        float plotH = h - pt - pb;

        if (plotW <= 0 || plotH <= 0) return;

        if (vals.length == 0) {
            drawEmpty(canvas, w, h);
            return;
        }

        float maxV = 0.2f;
        for (float v : vals) maxV = Math.max(maxV, v);
        maxV = niceMax(maxV);

        // 横向网格 + 纵轴刻度
        for (int i = 0; i <= 3; i++) {
            float y = pt + plotH * (1 - i / 3f);
            canvas.drawLine(pl, y, w - pr, y, pGrid);
            String s = fmt(maxV * i / 3f);
            canvas.drawText(s, pl - d(6f) - pText.measureText(s), y + d(3.5f), pText);
        }

        // 柱状模式：周/月/年，每格一根
        if (mode == MODE_BAR) {
            drawBars(canvas, w, pl, pr, pt, plotW, plotH, maxV);
            return;
        }

        // 折线路径
        int n = vals.length;
        path.reset();
        area.reset();
        float[] xs = new float[n];
        for (int i = 0; i < n; i++) {
            xs[i] = xFor(i, n, pl, plotW);
        }
        if (n >= 2) {
            for (int i = 0; i < n; i++) {
                float y = pt + plotH * (1 - vals[i] / maxV);
                if (i == 0) {
                    path.moveTo(xs[i], y);
                    area.moveTo(xs[i], pt + plotH);
                    area.lineTo(xs[i], y);
                } else {
                    // 用直线即可：采样点稀疏，曲线平滑反而误导
                    path.lineTo(xs[i], y);
                    area.lineTo(xs[i], y);
                }
            }
            area.lineTo(xs[n - 1], pt + plotH);
            area.close();

            pFill.setShader(new LinearGradient(0, pt, 0, pt + plotH,
                    withAlpha(accent, 0.28f), withAlpha(accent, 0.02f), Shader.TileMode.CLAMP));
            canvas.drawPath(area, pFill);
            pFill.setShader(null);
            canvas.drawPath(path, pLine);
        }

        // 末点：画个实心点，一眼看到「现在多少」
        canvas.drawCircle(xs[n - 1], pt + plotH * (1 - vals[n - 1] / maxV), d(3.4f), pDot);
        canvas.drawCircle(xs[n - 1], pt + plotH * (1 - vals[n - 1] / maxV), d(1.6f), pInner);

        drawXLabels(canvas, xs, n, pl, w - pr, pt + plotH);
    }

    /**
     * 柱状图：周 / 月 / 年视图。
     * 每个 slot 等宽，柱宽取 slot 的 56%（上限 18dp），顶边圆角 2dp。
     * slot 少（≤12）时把数值标在柱顶，多了就只靠纵轴刻度，不然字会糊成一片。
     */
    private void drawBars(Canvas canvas, int w, float pl, float pr, float pt,
                          float plotW, float plotH, float maxV) {
        int n = vals.length;
        float baseY = pt + plotH;
        float slot = plotW / n;
        float barW = Math.min(slot * 0.56f, d(18f));
        if (barW < d(3f)) barW = d(3f);

        boolean withValue = n <= 7;   // 只在周视图标数值，月/年格子太窄，标了会糊
        for (int i = 0; i < n; i++) {
            float v = Math.max(0, vals[i]);
            float cx = pl + slot * i + slot / 2f;
            float h = plotH * (v / maxV);
            if (h < d(1.2f) && v > 0) h = d(1.2f);   // 极小值也留一条，不然看不出有数据
            float left = cx - barW / 2f;
            float top = baseY - h;

            if (v <= 0) {
                // 零值画一条淡淡的底线，表示"这天没数据"而不是"图坏了"
                pFill.setShader(null);
                pFill.setColor(withAlpha(cText, 0.18f));
                canvas.drawRect(left, baseY - d(1f), left + barW, baseY, pFill);
            } else {
                pFill.setShader(new LinearGradient(0, top, 0, baseY,
                        withAlpha(accent, 0.95f), withAlpha(accent, 0.45f),
                        Shader.TileMode.CLAMP));
                canvas.drawRoundRect(left, top, left + barW, baseY, d(2f), d(2f), pFill);
                pFill.setShader(null);
            }

            if (withValue && v > 0.005f) {
                String s = fmt(v);
                float tw = pText.measureText(s);
                float tx = cx - tw / 2f;
                if (tx < d(1f)) tx = d(1f);
                if (tx > w - pr - tw) tx = w - pr - tw;
                float ty = top - d(2.5f);
                if (ty < pt + d(9f)) ty = top + d(9f);   // 柱子高得顶到天花板时，把字挪进柱子里
                canvas.drawText(s, tx, ty, pText);
            }
        }

        // 横轴标签：格数多的时候等分取 4 个，首尾一定在里面
        if (labels == null || labels.length != n) return;
        float ly = baseY + d(13f);
        if (n <= 7) {
            for (int i = 0; i < n; i++) {
                drawXLabel(canvas, pl + slot * i + slot / 2f, labels[i], pl, w - pr, ly);
            }
        } else {
            for (int k = 0; k < 4; k++) {
                int i = Math.round(k * (n - 1) / 3f);
                if (i < 0) i = 0;
                if (i >= n) i = n - 1;
                drawXLabel(canvas, pl + slot * i + slot / 2f, labels[i], pl, w - pr, ly);
            }
        }
    }

    private float xFor(int i, int n, float pl, float plotW) {
        if (mode == MODE_HOUR) {
            return pl + plotW * (i / 24f);
        }
        return n <= 1 ? pl : pl + plotW * (i / (n - 1f));
    }

    private void drawXLabels(Canvas canvas, float[] xs, int n, float left, float right, float baseY) {
        float y = baseY + d(13f);
        if (mode == MODE_HOUR) {
            int[] marks = {0, 6, 12, 18, 24};
            for (int m : marks) {
                float x = left + (right - left) * (m / 24f);
                String s = String.valueOf(m);
                float tx = x - pText.measureText(s) / 2f;
                if (m == 0) tx = left;
                if (m == 24) tx = right - pText.measureText(s);
                canvas.drawText(s, tx, y, pText);
            }
            return;
        }
        if (labels == null || labels.length != n) return;

        if (n <= 7) {
            // 一周以内每个点都标，7 个「一…日」刚好排得开
            for (int i = 0; i < n; i++) drawXLabel(canvas, xs[i], labels[i], left, right, y);
        } else {
            // 点多了固定标 4 个，下标按等分取，首尾一定在里面
            for (int k = 0; k < 4; k++) {
                int i = Math.round(k * (n - 1) / 3f);
                if (i < 0) i = 0;
                if (i > n - 1) i = n - 1;
                drawXLabel(canvas, xs[i], labels[i], left, right, y);
            }
        }
    }

    /** 标签居中压在刻度下，左右两边夹住，避免被画布裁掉 */
    private void drawXLabel(Canvas canvas, float x, String s, float left, float right, float y) {
        if (s == null) return;
        float tw = pText.measureText(s);
        float tx = x - tw / 2f;
        if (tx < left) tx = left;
        if (tx > right - tw) tx = right - tw;
        canvas.drawText(s, tx, y, pText);
    }

    private void drawEmpty(Canvas canvas, int w, int h) {
        float pl = d(32f), pr = d(10f), pt = d(12f), pb = d(20f);
        for (int i = 0; i <= 3; i++) {
            float y = pt + (h - pt - pb) * (1 - i / 3f);
            canvas.drawLine(pl, y, w - pr, y, pGrid);
        }
        float cx = w / 2f;
        float tw = pText.measureText(hint);
        canvas.drawText(hint, cx - tw / 2f, h / 2f, pText);
    }

    private static final float[] NICE = {0.1f, 0.2f, 0.25f, 0.5f, 1f, 2f, 2.5f, 5f, 10f,
            15f, 20f, 25f, 30f, 40f, 50f, 80f, 100f, 150f, 200f, 250f, 300f,
            400f, 500f, 800f, 1000f, 1500f, 2000f};

    /**
     * 纵轴上界：先按 3 条网格线倒推每格该多大，再把每格取成 0.1/0.2/0.5 这类整数步长，
     * 这样刻度是 0 / 1 / 2 / 3，不会出现 0.83 这种读数。
     */
    private float niceMax(float v) {
        float unit = v * 1.12f / 3f;
        for (float n : NICE) {
            if (n >= unit) return n * 3f;
        }
        return unit * 3f;
    }

    private String fmt(float v) {
        if (Math.abs(v) < 1e-4) return "0";
        if (v >= 10) return String.valueOf(Math.round(v));
        if (v >= 1) return String.format(Locale.US, "%.1f", v);
        return String.format(Locale.US, "%.2f", v);
    }

    private static int withAlpha(int color, float f) {
        int a = Math.round(255 * Math.max(0f, Math.min(1f, f)));
        return (a << 24) | (color & 0x00FFFFFF);
    }
}
