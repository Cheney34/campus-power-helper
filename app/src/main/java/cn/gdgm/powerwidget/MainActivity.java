package cn.gdgm.powerwidget;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {

    private EditText etName, etUrl, etUnit, etCapacity, etRegex;
    private TextView tvKwh, tvUnitPre, tvMeta, tvState, tvLogin, tvAlpha, tvAlphaHint;
    private TextView btnLogin, btnRefresh, btnClear, btnDone;
    private SeekBar seekAlpha;
    private WebView web;
    private FrameLayout webwrap;
    private final Handler ui = new Handler();

    private View preview;
    private TextView pvDot, pvRoom, pvKwh, pvUnit, pvFoot;
    private ProgressBar pvBar;

    private ChartView chart;
    private TextView tvUsage, segDay, segWeek, segMonth, segYear, segTotal;
    private TextView chartBar, chartLine;
    private TextView statDay, statWeek, statMonth, statYear, statTotal;
    private LinearLayout periodBar;
    private TextView periodPrev, periodNext, periodLabel;

    private static final int[] SEGS = {R.id.seg_sys, R.id.seg_light, R.id.seg_dark};
    private static final int[] DOTS = {R.id.dot_0, R.id.dot_1, R.id.dot_2, R.id.dot_3};

    /** 本次网页会话里是否出现过登录页，用于判断「登录成功」 */
    private boolean sawLoginPage = false;
    private boolean autoOpenedWeb = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        Palette.initDensity(getResources().getDisplayMetrics().density);

        etName = (EditText) findViewById(R.id.et_name);
        etUrl = (EditText) findViewById(R.id.et_url);
        etUnit = (EditText) findViewById(R.id.et_unit);
        etCapacity = (EditText) findViewById(R.id.et_capacity);
        etRegex = (EditText) findViewById(R.id.et_regex);
        tvKwh = (TextView) findViewById(R.id.tv_kwh);
        tvUnitPre = (TextView) findViewById(R.id.tv_unit_pre);
        tvMeta = (TextView) findViewById(R.id.tv_meta);
        tvState = (TextView) findViewById(R.id.tv_state);
        tvLogin = (TextView) findViewById(R.id.tv_login);
        tvAlpha = (TextView) findViewById(R.id.tv_alpha);
        tvAlphaHint = (TextView) findViewById(R.id.tv_alpha_hint);
        btnLogin = (TextView) findViewById(R.id.btn_login);
        btnRefresh = (TextView) findViewById(R.id.btn_refresh);
        btnClear = (TextView) findViewById(R.id.btn_clear);
        btnDone = (TextView) findViewById(R.id.btn_done);
        seekAlpha = (SeekBar) findViewById(R.id.seek_alpha);
        webwrap = (FrameLayout) findViewById(R.id.webwrap);
        web = (WebView) findViewById(R.id.web);

        preview = findViewById(R.id.preview);
        pvDot = (TextView) findViewById(R.id.pv_dot);
        pvRoom = (TextView) findViewById(R.id.pv_room);
        pvKwh = (TextView) findViewById(R.id.pv_kwh);
        pvUnit = (TextView) findViewById(R.id.pv_unit);
        pvFoot = (TextView) findViewById(R.id.pv_foot);
        pvBar = (ProgressBar) findViewById(R.id.pv_bar);

        chart = (ChartView) findViewById(R.id.chart);
        tvUsage = (TextView) findViewById(R.id.tv_usage);
        segDay = (TextView) findViewById(R.id.seg_day);
        segWeek = (TextView) findViewById(R.id.seg_week);
        segMonth = (TextView) findViewById(R.id.seg_month);
        segYear = (TextView) findViewById(R.id.seg_year);
        segTotal = (TextView) findViewById(R.id.seg_total);
        chartBar = (TextView) findViewById(R.id.chart_bar);
        chartLine = (TextView) findViewById(R.id.chart_line);
        statDay = (TextView) findViewById(R.id.stat_day);
        statWeek = (TextView) findViewById(R.id.stat_week);
        statMonth = (TextView) findViewById(R.id.stat_month);
        statYear = (TextView) findViewById(R.id.stat_year);
        statTotal = (TextView) findViewById(R.id.stat_total);
        periodBar = (LinearLayout) findViewById(R.id.period_bar);
        periodPrev = (TextView) findViewById(R.id.period_prev);
        periodNext = (TextView) findViewById(R.id.period_next);
        periodLabel = (TextView) findViewById(R.id.period_label);

        loadPrefs();
        if (Prefs.get(this, "url", "").length() == 0) savePrefs();

        setupWebView();
        setupAppearanceControls();
        setupUsage();
        applyTheme();

        btnLogin.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openWeb();
            }
        });

        btnDone.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onLoginFinished();
            }
        });

        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                savePrefs();
                FetchJob.runNow(MainActivity.this);
                Toast.makeText(MainActivity.this, "正在抓取…", Toast.LENGTH_SHORT).show();
                ui.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        updateUi();
                    }
                }, 6000);
            }
        });

        btnClear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                CookieStore.clear(MainActivity.this);
                TokenStore.clear(MainActivity.this);
                Prefs.set(MainActivity.this, "need_login", "");
                try {
                    web.clearCache(false);
                } catch (Throwable ignored) {
                }
                updateLoginInfo();
                Toast.makeText(MainActivity.this, "已清除登录状态", Toast.LENGTH_SHORT).show();
            }
        });

        updateLoginInfo();

        // 上次抓取发现登录过期 → 直接弹出网页，省一次点击
        if ("1".equals(Prefs.get(this, "need_login", "")) && !autoOpenedWeb) {
            autoOpenedWeb = true;
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    openWeb();
                }
            }, 350);
        } else if (CookieStore.hasSnapshot(this)
                && (System.currentTimeMillis() - Prefs.getLong(this, "synced_at", 0L) > 300000L)) {
            FetchJob.runNow(this);
        }
    }

    // ==================== 外观 ====================

    private void setupAppearanceControls() {
        // 模式分段
        for (int i = 0; i < SEGS.length; i++) {
            final int mode = i;
            findViewById(SEGS[i]).setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Appearance.setMode(MainActivity.this, mode);
                    applyTheme();
                    PowerWidgetProvider.renderAll(MainActivity.this);
                }
            });
        }

        // 强调色
        for (int i = 0; i < DOTS.length; i++) {
            final String hex = Appearance.ACCENTS[i];
            findViewById(DOTS[i]).setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Appearance.setAccent(MainActivity.this, hex);
                    applyTheme();
                    PowerWidgetProvider.renderAll(MainActivity.this);
                }
            });
        }

        // 透明度：seek 0..100 对应不透明度 100%..0%（0 = 全透明贴壁纸）
        seekAlpha.setMax(100);
        int alpha = Appearance.alpha(this);
        seekAlpha.setProgress(100 - alpha);
        tvAlpha.setText(alphaLabel(alpha));
        updateAlphaHint(alpha);
        seekAlpha.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                tvAlpha.setText(alphaLabel(100 - p));
                updateAlphaHint(100 - p);
                updatePreview();
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                Appearance.setAlpha(MainActivity.this, 100 - sb.getProgress());
                PowerWidgetProvider.renderAll(MainActivity.this);
            }
        });

        // 两端的刻度可以直接点：一跳到全透明 / 一跳到实心
        findViewById(R.id.tag_clear).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                jumpAlpha(0);
            }
        });
        findViewById(R.id.tag_solid).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                jumpAlpha(100);
            }
        });
    }

    /** 点刻度快捷跳档，效果和松手一样 */
    private void jumpAlpha(int target) {
        seekAlpha.setProgress(100 - target);
        Appearance.setAlpha(this, target);
        PowerWidgetProvider.renderAll(this);
    }

    /** 透明度读数：0 单独给个说法，比「0%」直观 */
    private static String alphaLabel(int a) {
        return a <= 0 ? "全透明" : a + "%";
    }

    /** 说明文案跟着档位换：全透明时讲清楚「文字颜色跟着深浅模式走」 */
    private void updateAlphaHint(int a) {
        if (tvAlphaHint == null) return;
        if (Appearance.isClear(a)) {
            tvAlphaHint.setText("没有底色也没有边框，只靠文字投影压在壁纸上。"
                    + "壁纸偏深选「深色」，偏浅选「浅色」，文字会自动换成相反色。");
        } else if (a <= 30) {
            tvAlphaHint.setText("这一档已经比较透了，壁纸花纹会透进来。松手后小部件立即更新。");
        } else {
            tvAlphaHint.setText("越透明越能透出壁纸，但字会变难认。松手后小部件立即更新。");
        }
    }

    /** 把 Palette 铺到整棵视图树上，靠 tag 区分用途 */
    private void applyTheme() {
        Palette p = Palette.current(this);
        findViewById(R.id.root_bg).setBackgroundColor(p.bg);
        paint(findViewById(R.id.root_bg), p);
        updateSegments(p);
        updateDots(p);
        updateSeek(p);
        updatePreview();
        updateUsage();
        applyStatusBar(p);
    }

    /** 状态栏跟着一起变，避免深色界面顶着一条白条 */
    private void applyStatusBar(Palette p) {
        try {
            getWindow().setStatusBarColor(p.bg);
            int flags = getWindow().getDecorView().getSystemUiVisibility();
            if (p.dark) {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            } else {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            getWindow().getDecorView().setSystemUiVisibility(flags);
        } catch (Throwable ignored) {
        }
    }

    private void paint(View v, Palette p) {
        Object t = v.getTag();
        if (t instanceof String) {
            String tag = (String) t;
            switch (tag) {
                case "t1":
                    ((TextView) v).setTextColor(p.text);
                    break;
                case "t2":
                    ((TextView) v).setTextColor(p.text2);
                    break;
                case "t3":
                    ((TextView) v).setTextColor(p.text3);
                    break;
                case "accenttext":
                    ((TextView) v).setTextColor(p.accent);
                    break;
                case "card":
                    v.setBackground(p.cardBg());
                    break;
                case "field":
                    v.setBackground(p.fieldBg());
                    ((TextView) v).setTextColor(p.text);
                    ((TextView) v).setHintTextColor(p.text3);
                    break;
                case "primary":
                    v.setBackground(p.accentBg());
                    ((TextView) v).setTextColor(0xFFFFFFFF);
                    break;
                case "soft":
                    v.setBackground(p.softBg());
                    ((TextView) v).setTextColor(p.text);
                    break;
                case "ghost":
                    v.setBackground(p.ghostBg());
                    ((TextView) v).setTextColor(p.text3);
                    break;
                case "stage":
                    v.setBackground(stageBg(p));
                    break;
                default:
                    break;
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                paint(g.getChildAt(i), p);
            }
        }
    }

    /** 预览底：模拟一张壁纸，用来体现透明度效果 */
    private GradientDrawable stageBg(Palette p) {
        int[] cs = p.dark
                ? new int[]{0xFF2B3440, 0xFF3A2E28}
                : new int[]{0xFFDCE3EC, 0xFFF0E4D8};
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, cs);
        d.setCornerRadius(Palette.dp(16));
        return d;
    }

    private void updateSegments(Palette p) {
        int mode = Appearance.mode(this);
        for (int i = 0; i < SEGS.length; i++) {
            TextView v = (TextView) findViewById(SEGS[i]);
            if (i == mode) {
                v.setBackground(p.accentBg());
                v.setTextColor(0xFFFFFFFF);
            } else {
                v.setBackground(p.softBg());
                v.setTextColor(p.text2);
            }
        }
    }

    private void updateSeek(Palette p) {
        try {
            seekAlpha.setProgressTintList(ColorStateList.valueOf(p.accent));
            seekAlpha.setThumbTintList(ColorStateList.valueOf(p.accent));
            seekAlpha.setProgressBackgroundTintList(
                    ColorStateList.valueOf(p.dark ? 0x40FFFFFF : 0x1F000000));
        } catch (Throwable ignored) {
        }
    }

    private void updateDots(Palette p) {
        String cur = Appearance.accent(this);
        for (int i = 0; i < DOTS.length; i++) {
            View v = findViewById(DOTS[i]);
            int color = (int) Long.parseLong("FF" + Appearance.ACCENTS[i], 16);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(color);
            if (Appearance.ACCENTS[i].equalsIgnoreCase(cur)) {
                d.setStroke(Palette.dp(3), p.dark ? 0xFFFFFFFF : 0xFF26262A);
            } else {
                d.setStroke(Palette.dp(1), p.outline);
            }
            v.setBackground(d);
        }
    }

    /** 小部件预览：和真正的小部件用同一套参数渲染 */
    private void updatePreview() {
        if (preview == null || seekAlpha == null) return;
        Palette p = Palette.current(this);
        boolean dark = p.dark;
        int step = Appearance.snapAlpha(100 - seekAlpha.getProgress());
        boolean clear = Appearance.isClear(step);
        float f = step / 100f;

        int start = dark ? 0xFF2A2A2E : 0xFFFFFFFF;
        int end = dark ? 0xFF211812 : 0xFFFFF8F2;
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{withAlpha(start, f), withAlpha(end, f)});
        d.setCornerRadius(Palette.dp(22));
        d.setStroke(Palette.dp(1), withAlpha(dark ? 0xFFFFFFFF : 0xFF000000, dark ? 0.10f * f : 0.08f * f));
        preview.setBackground(d);

        int cMain = dark ? 0xFFFFFFFF : 0xFF141416;
        int cSub = clear ? (dark ? 0xE6FFFFFF : 0xE0000000) : (dark ? 0xA6FFFFFF : 0x99000000);
        int cNote = clear ? (dark ? 0xD9FFFFFF : 0xCC000000) : (dark ? 0x8FFFFFFF : 0x8C000000);

        pvKwh.setTextColor(cMain);
        pvUnit.setTextColor(cSub);
        pvRoom.setTextColor(cSub);
        pvFoot.setTextColor(cNote);
        pvDot.setTextColor(p.accent);
        applyPreviewShadow(clear, dark);

        String name = etName.getText().toString().trim();
        String value = Prefs.get(this, "value", "");
        String unit = etUnit.getText().toString().trim();
        pvRoom.setText(name.length() > 0 ? name : "东区2栋 2509");
        pvKwh.setText(value.length() > 0 ? value : "158.55");
        pvUnit.setText(unit.length() > 0 ? unit : "度");

        GradientDrawable track = new GradientDrawable();
        track.setCornerRadius(Palette.dp(2));
        track.setColor(dark ? 0x26FFFFFF : 0x1A000000);
        pvBar.setBackground(track);
        pvBar.setProgressTintList(ColorStateList.valueOf(p.accent));
        pvBar.setProgress(79);
    }

    /** 全透明预览时给文字补上投影，和小部件那份 layout 里写死的阴影保持一致 */
    private void applyPreviewShadow(boolean clear, boolean dark) {
        float d = getResources().getDisplayMetrics().density;
        if (!clear) {
            pvKwh.setShadowLayer(0, 0, 0, 0);
            pvUnit.setShadowLayer(0, 0, 0, 0);
            pvRoom.setShadowLayer(0, 0, 0, 0);
            pvFoot.setShadowLayer(0, 0, 0, 0);
            return;
        }
        int soft = dark ? 0xB3000000 : 0xD9FFFFFF;
        int hard = dark ? 0xCC000000 : 0xE6FFFFFF;
        pvKwh.setShadowLayer(10 * d / 2.75f, 0, 2 * d / 2.75f, hard);
        pvUnit.setShadowLayer(7 * d / 2.75f, 0, d / 2.75f, soft);
        pvRoom.setShadowLayer(7 * d / 2.75f, 0, d / 2.75f, soft);
        pvFoot.setShadowLayer(6 * d / 2.75f, 0, d / 2.75f, soft);
    }

    private static int withAlpha(int color, float f) {
        int a = Math.round(255 * Math.max(0f, Math.min(1f, f)));
        return (a << 24) | (color & 0x00FFFFFF);
    }

    // ==================== 用电趋势 ====================

    private static final int MODE_TODAY = 0;
    private static final int MODE_WEEK = 1;
    private static final int MODE_MONTH = 2;
    // 3 = 累计（沿用 4.3 里存的旧值，升级后老用户的选择不变）
    private static final int MODE_TOTAL = 3;
    private static final int MODE_YEAR = 4;
    private static final int MODE_MAX = MODE_YEAR;

    private static final String[] WEEK_CHARS = {"一", "二", "三", "四", "五", "六", "日"};

    private int usageMode() {
        try {
            int m = Integer.parseInt(Prefs.get(this, "usage_mode", "0"));
            return Math.max(MODE_TODAY, Math.min(MODE_MAX, m));
        } catch (Exception e) {
            return MODE_TODAY;
        }
    }

    private void setUsageMode(int mode) {
        Prefs.set(this, "usage_mode", String.valueOf(mode));
        updateUsage();
    }

    /**
     * 画法：一个全局偏好，没设过就按口径给默认值——
     * 本周 / 本月 / 年度本来就是「一天一根」，默认柱状；
     * 今天与累计是连续累积的，默认折线。
     */
    private int chartStyle(int mode) {
        String v = Prefs.get(this, "chart_style", "");
        if ("0".equals(v)) return ChartView.STYLE_LINE;
        if ("1".equals(v)) return ChartView.STYLE_BAR;
        return (mode == MODE_WEEK || mode == MODE_MONTH || mode == MODE_YEAR)
                ? ChartView.STYLE_BAR : ChartView.STYLE_LINE;
    }

    private void setChartStyle(int style) {
        Prefs.set(this, "chart_style", String.valueOf(style));
        updateUsage();
    }

    private void setupUsage() {
        segDay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setUsageMode(MODE_TODAY);
            }
        });
        segWeek.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setUsageMode(MODE_WEEK);
            }
        });
        segMonth.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setUsageMode(MODE_MONTH);
            }
        });
        segYear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setUsageMode(MODE_YEAR);
            }
        });
        segTotal.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setUsageMode(MODE_TOTAL);
            }
        });

        // 画法切换：柱状 / 曲线
        chartBar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setChartStyle(ChartView.STYLE_BAR);
            }
        });
        chartLine.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setChartStyle(ChartView.STYLE_LINE);
            }
        });

        periodPrev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shiftPeriod(-1);
            }
        });
        periodNext.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shiftPeriod(1);
            }
        });
        // 长按标题清空历史，省一个按钮
        findViewById(R.id.usage_title).setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                UsageLog.clear(MainActivity.this);
                updateUsage();
                Toast.makeText(MainActivity.this, "已清空用电记录", Toast.LENGTH_SHORT).show();
                return true;
            }
        });
    }

    private void styleChip(TextView v, boolean on, Palette p) {
        if (on) {
            v.setBackground(p.accentBg());
            v.setTextColor(0xFFFFFFFF);
        } else {
            v.setBackground(p.softBg());
            v.setTextColor(p.text2);
        }
    }

    /** 顶部四个读数 + 当前口径的曲线，一次刷新全部重算 */
    private void updateUsage() {
        if (chart == null) return;
        Palette p = Palette.current(this);
        int mode = usageMode();
        int style = chartStyle(mode);
        chart.setColors(p.accent, p.dark ? 0x1FFFFFFF : 0x14000000, p.text3, p.card);
        chart.setStyle(style);
        styleChip(segDay, mode == MODE_TODAY, p);
        styleChip(segWeek, mode == MODE_WEEK, p);
        styleChip(segMonth, mode == MODE_MONTH, p);
        styleChip(segYear, mode == MODE_YEAR, p);
        styleChip(segTotal, mode == MODE_TOTAL, p);
        styleChip(chartBar, style == ChartView.STYLE_BAR, p);
        styleChip(chartLine, style == ChartView.STYLE_LINE, p);

        UsageLog.Stats st = UsageLog.stats(this);
        statDay.setText(kwh(st.today));
        statWeek.setText(kwh(st.week));
        statMonth.setText(kwh(st.month));
        statYear.setText(kwh(st.year));
        statTotal.setText(kwh(st.total));

        boolean browse = (mode == MODE_MONTH || mode == MODE_YEAR);
        periodBar.setVisibility(browse ? View.VISIBLE : View.GONE);

        java.util.List<UsageLog.Day> all = UsageLog.all(this);
        switch (mode) {
            case MODE_WEEK:
                renderWeek(all, st);
                break;
            case MODE_MONTH:
                renderMonth(all);
                break;
            case MODE_YEAR:
                renderYear(all);
                break;
            case MODE_TOTAL:
                renderTotal(all, st);
                break;
            default:
                renderToday(st);
                break;
        }
    }

    /** 当前正在浏览的月份（yyyyMM）/ 年份（yyyy），默认就是本月/今年 */
    private String browseMonth() {
        String nowYm = UsageLog.monthKey(System.currentTimeMillis());
        String v = Prefs.get(this, "usage_ym", "");
        if (v.length() != 6) return nowYm;
        if (v.compareTo(nowYm) > 0) return nowYm;              // 存进来时是未来（改过系统时间）
        String first = earliestMonth();
        if (v.compareTo(first) < 0) return first;              // 记录被清过，旧月份没意义了
        return v;
    }

    private String browseYear() {
        String nowY = UsageLog.monthKey(System.currentTimeMillis()).substring(0, 4);
        String v = Prefs.get(this, "usage_year", "");
        if (v.length() != 4) return nowY;
        if (v.compareTo(nowY) > 0) return nowY;
        String first = earliestMonth().substring(0, 4);
        if (v.compareTo(first) < 0) return first;
        return v;
    }

    /** 最早有记录的那个月（yyyyMM），没有记录就返回本月 */
    private String earliestMonth() {
        java.util.List<UsageLog.Day> all = UsageLog.all(this);
        if (all.isEmpty() || all.get(0).key == null || all.get(0).key.length() != 8) {
            return UsageLog.monthKey(System.currentTimeMillis());
        }
        return all.get(0).key.substring(0, 6);
    }

    /** ‹ › 翻页：月视图按月翻，年视图按年翻；两端都不越界 */
    private void shiftPeriod(int delta) {
        if (usageMode() == MODE_MONTH) {
            String next = UsageLog.shiftMonth(browseMonth(), delta);
            String nowYm = UsageLog.monthKey(System.currentTimeMillis());
            String firstYm = earliestMonth();
            if (next.compareTo(nowYm) > 0) next = nowYm;      // 别翻进未来
            if (next.compareTo(firstYm) < 0) next = firstYm;  // 也别翻到没数据之前
            Prefs.set(this, "usage_ym", next);
        } else if (usageMode() == MODE_YEAR) {
            int y = Integer.parseInt(browseYear()) + delta;
            int nowY = Integer.parseInt(UsageLog.monthKey(System.currentTimeMillis()).substring(0, 4));
            int firstY = Integer.parseInt(earliestMonth().substring(0, 4));
            if (y > nowY) y = nowY;
            if (y < firstY) y = firstY;
            Prefs.set(this, "usage_year", String.valueOf(y));
        }
        updateUsage();
    }

    private void showPeriodLabel(String text) {
        periodLabel.setText(text);
    }

    /** 今天：0–24 点的累计用量 */
    private void renderToday(UsageLog.Stats st) {
        UsageLog.Day d = UsageLog.today(this);
        if (d == null || d.points < 2) {
            chart.setHint("今天还没攒到数据，App 每半小时采一次");
            chart.setDays(new float[0], null);
            tvUsage.setText(Prefs.get(this, "value", "").length() > 0
                    ? "下一次采样之后，这里会出现今天的分时曲线" : "还没有读数");
            return;
        }
        chart.setHourly(d.hourly);
        String range = d.start > d.end
                ? " · " + one(d.start) + " → " + one(d.end)
                : "";
        boolean bars = chart.getStyle() == ChartView.STYLE_BAR;
        tvUsage.setText("今天已用 " + one(d.used) + " 度" + range + " · " + d.points + " 次采样"
                + (bars ? " · 柱状为每小时用量" : ""));
    }

    /** 本周：周一到今天，每天一根柱子（未来的日子不画，免得曲线拖到周日） */
    private void renderWeek(java.util.List<UsageLog.Day> all, UsageLog.Stats st) {
        String weekStart = UsageLog.weekStartKey(System.currentTimeMillis());
        // 本周还没过完：只画到「今天」，未来的日子不进图——
        // 否则折线会平直拖到周日、末点落在未来，看着像数据超前。
        int todayIdx = (java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7; // 0=周一
        int n = todayIdx + 1;
        String[] labels = new String[n];
        float[] vals = new float[n];
        String[] keys = new String[n];
        for (int i = 0; i < n; i++) {
            keys[i] = shiftDay(weekStart, i);
            labels[i] = WEEK_CHARS[i];
            vals[i] = (float) usedOn(all, keys[i]);
        }
        showPeriodLabel(UsageLog.shortDay(weekStart) + " – " + UsageLog.shortDay(keys[n - 1]));

        String range = UsageLog.shortDay(weekStart) + " – " + UsageLog.shortDay(shiftDay(weekStart, 6));
        if (st.weekDays == 0) {
            chart.setHint("本周还没有记录");
            chart.setBars(new float[0], null);
            tvUsage.setText("本周（" + range + "）还没有记录到用电。\n后台每半小时采一次，攒够一天才会有柱子。");
            return;
        }
        chart.setHint("本周还没有记录");
        chart.setBars(vals, labels);
        StringBuilder sb = new StringBuilder();
        sb.append("本周 ").append(range).append(" 已用 ").append(one(st.week)).append(" 度");
        sb.append("\n日均 ").append(one(st.week / st.weekDays)).append(" 度");
        if (st.weekPeak > 0.005) {
            sb.append(" · 最高 ").append(one(st.weekPeak))
                    .append(" 度（").append(UsageLog.weekdayCn(st.weekPeakKey)).append("）");
        }
        tvUsage.setText(sb.toString());
    }

    /** 本月：任意月份的逐日柱状，用 ‹ › 翻月 */
    private void renderMonth(java.util.List<UsageLog.Day> all) {
        String ym = browseMonth();
        float[] vals = UsageLog.monthSeries(all, ym);
        // 本月还没过完：未来的日期不该出现在图上——否则柱子会一路铺到月末，
        // 折线的末点也会落在「这个月最后一天」，看着像数据超前了。只画到今天。
        String nowYm = UsageLog.monthKey(System.currentTimeMillis());
        if (ym.equals(nowYm)) {
            int todayDay = Integer.parseInt(UsageLog.dayKey(System.currentTimeMillis()).substring(6, 8));
            if (todayDay >= 1 && todayDay < vals.length) {
                vals = java.util.Arrays.copyOf(vals, todayDay);
            }
        }
        String[] labels = new String[vals.length];
        for (int i = 0; i < vals.length; i++) labels[i] = String.valueOf(i + 1);

        showPeriodLabel(UsageLog.monthLabel(ym));

        double sum = 0;
        int daysWith = 0;
        double peak = 0;
        int peakDay = 0;
        for (int i = 0; i < vals.length; i++) {
            if (vals[i] > 0.005f) {
                sum += vals[i];
                daysWith++;
                if (vals[i] > peak) {
                    peak = vals[i];
                    peakDay = i + 1;
                }
            }
        }
        periodNext.setVisibility(ym.compareTo(UsageLog.monthKey(System.currentTimeMillis())) >= 0
                ? View.INVISIBLE : View.VISIBLE);
        periodPrev.setVisibility(ym.compareTo(earliestMonth()) <= 0
                ? View.INVISIBLE : View.VISIBLE);

        if (daysWith == 0) {
            chart.setHint("这个月还没有记录");
            chart.setBars(new float[0], null);
            tvUsage.setText(UsageLog.monthLabel(ym) + "还没有记录到用电。\n"
                    + "统计需要时间累积：新装的 App 只有从今天开始的数据。");
            return;
        }
        chart.setHint("这个月还没有记录");
        chart.setBars(vals, labels);
        StringBuilder sb = new StringBuilder();
        sb.append(UsageLog.monthLabel(ym)).append(" 已用 ").append(one(sum)).append(" 度");
        sb.append("\n日均 ").append(one(sum / daysWith)).append(" 度");
        if (peak > 0.005) {
            sb.append(" · 最高 ").append(one(peak)).append(" 度（").append(peakDay).append(" 日）");
        }
        sb.append(" · 记录了 ").append(daysWith).append(" 天");
        tvUsage.setText(sb.toString());
    }

    /** 年度：12 个月各一根柱子，用 ‹ › 翻年 */
    private void renderYear(java.util.List<UsageLog.Day> all) {
        String year = browseYear();
        float[] vals = UsageLog.yearSeries(all, year);
        // 今年还没过完：未来的月份不该出现在图上，只画到本月。
        String nowYear = UsageLog.monthKey(System.currentTimeMillis()).substring(0, 4);
        if (year.equals(nowYear)) {
            int nowMonth = Integer.parseInt(UsageLog.monthKey(System.currentTimeMillis()).substring(4, 6));
            if (nowMonth >= 1 && nowMonth < vals.length) {
                vals = java.util.Arrays.copyOf(vals, nowMonth);
            }
        }
        String[] labels = new String[vals.length];
        for (int i = 0; i < vals.length; i++) labels[i] = (i + 1) + "月";

        showPeriodLabel(year + " 年");

        double sum = 0;
        int monthsWith = 0;
        double peak = 0;
        int peakMonth = 0;
        for (int i = 0; i < vals.length; i++) {
            if (vals[i] > 0.005f) {
                sum += vals[i];
                monthsWith++;
                if (vals[i] > peak) {
                    peak = vals[i];
                    peakMonth = i + 1;
                }
            }
        }
        periodNext.setVisibility(year.compareTo(nowYear) >= 0 ? View.INVISIBLE : View.VISIBLE);
        periodPrev.setVisibility(year.compareTo(earliestMonth().substring(0, 4)) <= 0
                ? View.INVISIBLE : View.VISIBLE);

        if (monthsWith == 0) {
            chart.setHint("这一年还没有记录");
            chart.setBars(new float[0], null);
            tvUsage.setText(year + " 年还没有记录到用电。\n"
                    + "年度统计要靠日汇总长期积累，装好之后跨过一个月才看得出形状。");
            return;
        }
        chart.setHint("这一年还没有记录");
        chart.setBars(vals, labels);
        StringBuilder sb = new StringBuilder();
        sb.append(year).append(" 年已用 ").append(one(sum)).append(" 度");
        sb.append(" · 有记录的 ").append(monthsWith).append(" 个月");
        if (peak > 0.005) {
            sb.append("\n最高 ").append(peakMonth).append(" 月 ").append(one(peak)).append(" 度");
        }
        sb.append(" · 月均 ").append(one(sum / monthsWith)).append(" 度");
        tvUsage.setText(sb.toString());
    }

    /** 累计：保留期内逐日累加的曲线，总数含早已裁掉的明细 */
    private void renderTotal(java.util.List<UsageLog.Day> all, UsageLog.Stats st) {
        showPeriodLabel("");
        if (all.isEmpty()) {
            chart.setHint("还没有记录到用电");
            chart.setDays(new float[0], null);
            tvUsage.setText(st.base > 0
                    ? "累计 " + one(st.total) + " 度（明细已归档）"
                    : "还没有记录到用电，攒够一天就有曲线");
            return;
        }
        // 柱状看的是「每天用了多少」，所以不传累计值，直接传当日用量
        boolean bars = chart.getStyle() == ChartView.STYLE_BAR;
        int n = all.size();
        float[] vals = new float[n];
        String[] labels = new String[n];
        double cum = st.base;
        for (int i = 0; i < n; i++) {
            cum += all.get(i).used;
            vals[i] = bars ? (float) all.get(i).used : (float) cum;
            labels[i] = UsageLog.shortDay(all.get(i).key);
        }
        chart.setHint("还没有足够的记录");
        chart.setDays(vals, labels);

        StringBuilder sb = new StringBuilder();
        sb.append("累计 ").append(one(st.total)).append(" 度 · 记录 ").append(st.days).append(" 天");
        sb.append("\n日均 ").append(one(st.total / Math.max(1, st.days))).append(" 度");
        if (bars) sb.append(" · 柱状为每日用量");
        if (st.since > 0) {
            sb.append(" · 自 ").append(new SimpleDateFormat("yyyy/M/d", Locale.CHINA)
                    .format(new Date(st.since))).append(" 起");
        }
        tvUsage.setText(sb.toString());
    }

    /** yyyyMMdd 往后推 n 天 */
    private static String shiftDay(String key, int n) {
        long ts = UsageLog.keyToMillis(key);
        if (ts <= 0) return key;
        return UsageLog.dayKey(ts + n * 86400000L);
    }

    private static double usedOn(java.util.List<UsageLog.Day> all, String key) {
        for (int i = all.size() - 1; i >= 0; i--) {
            if (key.equals(all.get(i).key)) return all.get(i).used;
        }
        return 0;
    }

    /** 顶部格子地方小：小数位随量级收，别撑破一行 */
    private static String kwh(double v) {
        if (v < 0.005) return "0";
        if (v >= 1000) return String.valueOf(Math.round(v));
        if (v >= 10) return String.format(Locale.US, "%.1f", v);
        return String.format(Locale.US, "%.2f", v);
    }

    private static String one(double v) {
        return String.format(Locale.US, "%.2f", v);
    }

    // ==================== 网页 / 登录 ====================

    private void setupWebView() {
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        ws.setSupportMultipleWindows(false);
        ws.setJavaScriptCanOpenWindowsAutomatically(true);

        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);

        // 关键：任何 loadUrl 之前先把上次的登录态回填进去
        CookieStore.restore(this);

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog,
                                          boolean isUserGesture, Message resultMsg) {
                WebView.HitTestResult r = view.getHitTestResult();
                if (r != null && r.getExtra() != null) {
                    view.loadUrl(r.getExtra());
                }
                return false;
            }
        });

        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView v, String url, Bitmap favicon) {
                CookieStore.noteHost(MainActivity.this, CookieStore.hostOf(url));
                if (isLoginUrl(url)) sawLoginPage = true;
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                CookieStore.noteHost(MainActivity.this, CookieStore.hostOf(url));
                CookieStore.save(MainActivity.this, url);
                TokenStore.capture(MainActivity.this, url);
                updateLoginInfo();

                // 从登录页跳回业务页 = 登录成功，自动收尾并抓取
                if (sawLoginPage && !isLoginUrl(url) && isTargetHost(url)) {
                    sawLoginPage = false;
                    onLoginFinished();
                }
            }
        });
    }

    private void openWeb() {
        savePrefs();
        String url = Prefs.get(this, "url", "");
        if (url.length() == 0) {
            Toast.makeText(this, "先填网址", Toast.LENGTH_SHORT).show();
            return;
        }
        sawLoginPage = false;
        webwrap.setVisibility(View.VISIBLE);
        web.loadUrl(TokenStore.buildUrl(this, url));
    }

    private void onLoginFinished() {
        webwrap.setVisibility(View.GONE);
        savePrefs();
        CookieStore.save(this, web.getUrl());
        TokenStore.capture(this, web.getUrl());
        try {
            CookieManager.getInstance().flush();
        } catch (Throwable ignored) {
        }
        Prefs.set(this, "need_login", "");
        updateLoginInfo();
        FetchJob.runNow(this);
        Toast.makeText(this, "登录状态已保存，正在抓取…", Toast.LENGTH_SHORT).show();
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                updateUi();
            }
        }, 6000);
    }

    private static boolean isLoginUrl(String url) {
        if (url == null) return false;
        String s = url.toLowerCase(Locale.UK);
        return s.contains("login")
                || s.contains("authserver")
                || s.contains("passport")
                || s.contains("/sso")
                || s.contains("cas/")
                || s.contains("/auth/");
    }

    private boolean isTargetHost(String url) {
        String target = CookieStore.hostOf(Prefs.get(this, "url", ""));
        String h = CookieStore.hostOf(url);
        if (target == null || h == null) return false;
        return h.equals(target) || h.endsWith("." + target) || target.endsWith("." + h);
    }

    // ==================== 数据 ====================

    private void loadPrefs() {
        etName.setText(Prefs.get(this, "name", "东区2栋 2509"));
        etUrl.setText(Prefs.get(this, "url", "https://carduser.gdgm.cn/powerfee/index"));
        etUnit.setText(Prefs.get(this, "unit", "度"));
        etCapacity.setText(Prefs.get(this, "capacity", "200"));
        etRegex.setText(Prefs.get(this, "regex", ""));
    }

    private void savePrefs() {
        String url = etUrl.getText().toString().trim();
        if (url.length() > 0 && !url.startsWith("http")) url = "https://" + url;

        Prefs.set(this, "name", etName.getText().toString().trim());
        Prefs.set(this, "url", url);
        Prefs.set(this, "unit", etUnit.getText().toString().trim());
        Prefs.set(this, "capacity", etCapacity.getText().toString().trim());
        Prefs.set(this, "regex", etRegex.getText().toString().trim());
        CookieStore.noteHost(this, CookieStore.hostOf(url));
    }

    private void updateUi() {
        String value = Prefs.get(this, "value", "");
        String unit = Prefs.get(this, "unit", "度");
        String updated = Prefs.get(this, "updated", "");
        String state = Prefs.get(this, "state", "");
        String name = Prefs.get(this, "name", "");

        tvKwh.setText(value.length() > 0 ? value : "--");
        tvUnitPre.setText(unit);
        if (value.length() > 0) {
            String tail = updated.length() > 0 ? updated + " 更新" : "已更新";
            tvMeta.setText(name.length() > 0 ? name + " · " + tail : tail);
        } else {
            tvMeta.setText(name.length() > 0 ? name : "尚未获取数据");
        }
        tvState.setText(state);
        updateLoginInfo();
        updatePreview();
        updateUsage();
    }

    private void updateLoginInfo() {
        if (tvLogin == null) return;
        long at = CookieStore.savedAt(this);
        boolean need = "1".equals(Prefs.get(this, "need_login", ""));
        int count = (int) Prefs.getLong(this, "cookie_count", 0L);

        if (need) {
            tvLogin.setText("登录状态：已过期，点「打开网页 / 登录」重新登录");
            tvLogin.setTextColor(0xFFFF9F0A);
        } else if (at > 0 && CookieStore.hasSnapshot(this)) {
            String when = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(at));
            String sites = count > 0 ? " · " + count + " 个站点" : "";
            String tk = TokenStore.has(this) ? " · 含 token" : "";
            tvLogin.setText("登录状态：已保存（" + when + "）" + sites + tk
                    + "\nApp 被系统杀掉后会自动恢复，不需要重新登录");
            tvLogin.setTextColor(0xFF3E9E5A);
        } else if (TokenStore.has(this)) {
            tvLogin.setText("登录状态：仅有 token，建议点「打开网页 / 登录」补全一次");
            tvLogin.setTextColor(0xFFFF9F0A);
        } else {
            tvLogin.setText("登录状态：未保存，请先「打开网页 / 登录」一次");
            tvLogin.setTextColor(0xFF8A8A92);
        }
    }

    // ==================== 生命周期 ====================

    @Override
    public void onConfigurationChanged(Configuration cfg) {
        super.onConfigurationChanged(cfg);
        applyTheme();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateUi();
    }

    @Override
    protected void onPause() {
        super.onPause();
        savePrefs();
        if (web != null) {
            CookieStore.save(this, web.getUrl());
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (web != null) {
            CookieStore.save(this, web.getUrl());
        }
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            CookieStore.save(this, web.getUrl());
            try {
                web.destroy();
            } catch (Throwable ignored) {
            }
            web = null;
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (webwrap.getVisibility() == View.VISIBLE) {
            if (web.canGoBack()) {
                web.goBack();
            } else {
                CookieStore.save(this, web.getUrl());
                webwrap.setVisibility(View.GONE);
                updateLoginInfo();
            }
            return;
        }
        super.onBackPressed();
    }
}
