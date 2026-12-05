package cn.gdgm.powerwidget;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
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
    private TextView tvUsage, segDay, segWeek, segMonth, segTotal;
    private TextView statDay, statWeek, statMonth, statTotal;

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
        segTotal = (TextView) findViewById(R.id.seg_total);
        statDay = (TextView) findViewById(R.id.stat_day);
        statWeek = (TextView) findViewById(R.id.stat_week);
        statMonth = (TextView) findViewById(R.id.stat_month);
        statTotal = (TextView) findViewById(R.id.stat_total);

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
    private static final int MODE_TOTAL = 3;

    private static final String[] WEEK_CHARS = {"一", "二", "三", "四", "五", "六", "日"};

    private int usageMode() {
        try {
            int m = Integer.parseInt(Prefs.get(this, "usage_mode", "0"));
            return Math.max(MODE_TODAY, Math.min(MODE_TOTAL, m));
        } catch (Exception e) {
            return MODE_TODAY;
        }
    }

    private void setUsageMode(int mode) {
        Prefs.set(this, "usage_mode", String.valueOf(mode));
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
        segTotal.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setUsageMode(MODE_TOTAL);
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
        chart.setColors(p.accent, p.dark ? 0x1FFFFFFF : 0x14000000, p.text3, p.card);
        styleChip(segDay, mode == MODE_TODAY, p);
        styleChip(segWeek, mode == MODE_WEEK, p);
        styleChip(segMonth, mode == MODE_MONTH, p);
        styleChip(segTotal, mode == MODE_TOTAL, p);

        UsageLog.Stats st = UsageLog.stats(this);
        statDay.setText(kwhSpan(st.today));
        statWeek.setText(kwhSpan(st.week));
        statMonth.setText(kwhSpan(st.month));
        statTotal.setText(kwhSpan(st.total));

        java.util.List<UsageLog.Day> all = UsageLog.all(this);
        switch (mode) {
            case MODE_WEEK:
                renderWeek(all, st);
                break;
            case MODE_MONTH:
                renderMonth(all, st);
                break;
            case MODE_TOTAL:
                renderTotal(all, st);
                break;
            default:
                renderToday(st);
                break;
        }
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
        tvUsage.setText("今天已用 " + one(d.used) + " 度" + range + " · " + d.points + " 次采样");
    }

    /** 本周：周一到今天，每天一根 */
    private void renderWeek(java.util.List<UsageLog.Day> all, UsageLog.Stats st) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        int idx = (c.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7;  // 周一 = 0
        int n = idx + 1;
        String[] keys = new String[n];
        String[] labels = new String[n];
        float[] vals = new float[n];
        for (int i = 0; i < n; i++) {
            keys[i] = dayKeyAgo(n - 1 - i);
            labels[i] = WEEK_CHARS[i];
            vals[i] = (float) usedOn(all, keys[i]);
        }
        chart.setHint("本周还没有记录");
        chart.setDays(vals, labels);

        String range = n == 1 ? UsageLog.shortDay(keys[0])
                : UsageLog.shortDay(keys[0]) + " – " + UsageLog.shortDay(keys[n - 1]);
        if (st.weekDays == 0) {
            tvUsage.setText("本周（" + range + "）还没有记录到用电");
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("本周 ").append(range).append(" 已用 ").append(one(st.week)).append(" 度");
        sb.append("\n日均 ").append(one(st.week / st.weekDays)).append(" 度");
        if (st.weekPeak > 0.005) {
            sb.append(" · 最高 ").append(one(st.weekPeak))
                    .append(" 度（").append(UsageLog.weekdayCn(st.weekPeakKey)).append("）");
        }
        tvUsage.setText(sb.toString());
    }

    /** 本月：1 号到今天，每天一根（按日历铺，缺的那天补 0） */
    private void renderMonth(java.util.List<UsageLog.Day> all, UsageLog.Stats st) {
        String today = UsageLog.dayKey(System.currentTimeMillis());
        String prefix = today.substring(0, 6);
        int n = Integer.parseInt(today.substring(6, 8));
        float[] vals = new float[n];
        String[] labels = new String[n];
        for (int i = 0; i < n; i++) {
            int day = i + 1;
            String key = prefix + (day < 10 ? "0" : "") + day;
            vals[i] = (float) usedOn(all, key);
            labels[i] = String.valueOf(day);
        }
        chart.setHint("本月还没有记录");
        chart.setDays(vals, labels);

        if (st.monthDays == 0) {
            tvUsage.setText("本月还没有记录到用电");
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("本月 1 日").append(n > 1 ? " – " + n + " 日" : "")
                .append("已用 ").append(one(st.month)).append(" 度");
        sb.append("\n日均 ").append(one(st.month / st.monthDays)).append(" 度");
        if (st.monthPeak > 0.005) {
            sb.append(" · 最高 ").append(one(st.monthPeak))
                    .append(" 度（").append(UsageLog.shortDay(st.monthPeakKey)).append("）");
        }
        sb.append(" · 记录了 ").append(st.monthDays).append(" 天");
        tvUsage.setText(sb.toString());
    }

    /** 累计：保留期内逐日累加的曲线，总数含早已裁掉的明细 */
    private void renderTotal(java.util.List<UsageLog.Day> all, UsageLog.Stats st) {
        if (all.isEmpty()) {
            chart.setHint("还没有记录到用电");
            chart.setDays(new float[0], null);
            tvUsage.setText(st.base > 0
                    ? "累计 " + one(st.total) + " 度（明细已归档）"
                    : "还没有记录到用电，攒够一天就有曲线");
            return;
        }
        int n = all.size();
        float[] vals = new float[n];
        String[] labels = new String[n];
        double cum = st.base;
        for (int i = 0; i < n; i++) {
            cum += all.get(i).used;
            vals[i] = (float) cum;
            labels[i] = UsageLog.shortDay(all.get(i).key);
        }
        chart.setHint("还没有足够的记录");
        chart.setDays(vals, labels);

        StringBuilder sb = new StringBuilder();
        sb.append("累计 ").append(one(st.total)).append(" 度 · 记录 ").append(st.days).append(" 天");
        sb.append("\n日均 ").append(one(st.total / Math.max(1, st.days))).append(" 度");
        if (st.since > 0) {
            sb.append(" · 自 ").append(new SimpleDateFormat("yyyy/M/d", Locale.CHINA)
                    .format(new Date(st.since))).append(" 起");
        }
        tvUsage.setText(sb.toString());
    }

    private static double usedOn(java.util.List<UsageLog.Day> all, String key) {
        for (int i = all.size() - 1; i >= 0; i--) {
            if (key.equals(all.get(i).key)) return all.get(i).used;
        }
        return 0;
    }

    /** 读数 + 小一号的「度」 */
    private static CharSequence kwhSpan(double v) {
        String s = kwh(v);
        SpannableString ss = new SpannableString(s + " 度");
        ss.setSpan(new RelativeSizeSpan(0.6f), s.length(), ss.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return ss;
    }

    /** 顶部格子地方小：小数位随量级收，别撑破一行 */
    private static String kwh(double v) {
        if (v < 0.005) return "0";
        if (v >= 1000) return String.valueOf(Math.round(v));
        if (v >= 10) return String.format(Locale.US, "%.1f", v);
        return String.format(Locale.US, "%.2f", v);
    }

    private static String dayKeyAgo(int daysAgo) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.add(java.util.Calendar.DAY_OF_YEAR, -daysAgo);
        return UsageLog.dayKey(c.getTimeInMillis());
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
