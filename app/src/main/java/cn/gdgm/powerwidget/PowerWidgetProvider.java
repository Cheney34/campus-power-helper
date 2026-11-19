package cn.gdgm.powerwidget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;

public class PowerWidgetProvider extends AppWidgetProvider {

    public static final String ACTION_REFRESH = "cn.gdgm.powerwidget.REFRESH";

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        renderAll(ctx);
        FetchJob.schedulePeriodic(ctx);
        FetchJob.runNow(ctx);
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        super.onReceive(ctx, intent);
        if (intent == null) return;
        String a = intent.getAction();
        if (ACTION_REFRESH.equals(a)) {
            FetchJob.runNow(ctx);
        } else if (Intent.ACTION_CONFIGURATION_CHANGED.equals(a)
                || Intent.ACTION_TIME_CHANGED.equals(a)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(a)) {
            // 系统切深色 / 改时间，重绘一遍
            renderAll(ctx);
        }
    }

    @Override
    public void onEnabled(Context ctx) {
        FetchJob.schedulePeriodic(ctx);
        FetchJob.runNow(ctx);
    }

    static void renderAll(Context ctx) {
        AppWidgetManager m = AppWidgetManager.getInstance(ctx);
        int[] ids = m.getAppWidgetIds(new ComponentName(ctx, PowerWidgetProvider.class));
        if (ids == null || ids.length == 0) return;
        RemoteViews v = build(ctx);
        for (int id : ids) m.updateAppWidget(id, v);
    }

    static RemoteViews build(Context ctx) {
        Palette.initDensity(ctx.getResources().getDisplayMetrics().density);

        int alpha = Appearance.alpha(ctx);
        // 全透明：换成没有底色、文字带阴影的那份 layout，压在壁纸上也能看清
        boolean clear = Appearance.isClear(alpha);
        int layoutId = clear
                ? (Appearance.isDark(ctx) ? R.layout.widget_power_clear_dark
                                          : R.layout.widget_power_clear_light)
                : R.layout.widget_power;

        RemoteViews v = new RemoteViews(ctx.getPackageName(), layoutId);
        Palette p = Palette.current(ctx);
        boolean dark = p.dark;

        String name = Prefs.get(ctx, "name", "");
        String value = Prefs.get(ctx, "value", "");
        String unit = Prefs.get(ctx, "unit", "度");
        String updated = Prefs.get(ctx, "updated", "");
        String state = Prefs.get(ctx, "state", "");
        double cap = num(Prefs.get(ctx, "capacity", "200"), 200);

        // ---------- 外观：背景透明度 ----------
        int step = Appearance.snapAlpha(alpha);
        if (step > 0) {
            int bg = ctx.getResources().getIdentifier(
                    "wg_" + (dark ? "d" : "l") + step, "drawable", ctx.getPackageName());
            if (bg != 0) {
                v.setInt(R.id.root, "setBackgroundResource", bg);
            }
        }

        // ---------- 外观：文字色随深浅 ----------
        // 没有底色衬托时，文字要更实一点，不然糊在壁纸上
        int cMain = dark ? 0xFFFFFFFF : 0xFF141416;
        int cSub = dark ? (clear ? 0xE6FFFFFF : 0xB3FFFFFF)
                        : (clear ? 0xE0000000 : 0xA6000000);
        int cNote = dark ? (clear ? 0xD9FFFFFF : 0x9EFFFFFF)
                         : (clear ? 0xCC000000 : 0x96000000);
        int cTime = dark ? (clear ? 0xB3FFFFFF : 0x80FFFFFF)
                         : (clear ? 0xA6000000 : 0x80000000);
        v.setTextColor(R.id.tv_kwh, cMain);
        v.setTextColor(R.id.tv_unit, cSub);
        v.setTextColor(R.id.tv_room, cSub);
        v.setTextColor(R.id.tv_days, cNote);
        v.setTextColor(R.id.tv_time, cTime);
        v.setImageViewResource(R.id.btn_refresh,
                dark ? R.drawable.ic_refresh : R.drawable.ic_refresh_dark);

        // ---------- 数值与状态色 ----------
        double val = num(value, -1);
        int accent = p.accent;
        if (val >= 0 && cap > 0) {
            double pct = val / cap;
            if (pct < 0.05) accent = 0xFFFF453A;
            else if (pct < 0.15) accent = 0xFFFF9F0A;
        }
        v.setTextColor(R.id.dot, accent);

        v.setTextViewText(R.id.tv_room, name.length() > 0 ? name : "未设置网址");
        v.setTextViewText(R.id.tv_kwh, value.length() > 0 ? value : "--");
        v.setTextViewText(R.id.tv_unit, unit);

        int pctInt = 0;
        if (val >= 0 && cap > 0) {
            pctInt = (int) Math.max(0, Math.min(100, val / cap * 100));
        }

        // ---------- 外观：强调色（深浅各一组，只亮一个）----------
        v.setViewVisibility(R.id.bar_group_dark, dark ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.bar_group_light, dark ? View.GONE : View.VISIBLE);

        int[] bars = dark
                ? new int[]{R.id.bar_orange_d, R.id.bar_blue_d, R.id.bar_green_d, R.id.bar_purple_d}
                : new int[]{R.id.bar_orange_l, R.id.bar_blue_l, R.id.bar_green_l, R.id.bar_purple_l};

        String acc = Appearance.accent(ctx);
        int pick = 0;
        for (int i = 0; i < Appearance.ACCENTS.length; i++) {
            if (Appearance.ACCENTS[i].equalsIgnoreCase(acc)) pick = i;
        }
        for (int i = 0; i < bars.length; i++) {
            v.setViewVisibility(bars[i], i == pick ? View.VISIBLE : View.GONE);
            v.setProgressBar(bars[i], 100, pctInt, false);
        }

        if (state.length() > 0) {
            v.setTextViewText(R.id.tv_days, state.length() > 16 ? state.substring(0, 16) : state);
        } else if (val >= 0) {
            double pct = cap > 0 ? val / cap : 0;
            v.setTextViewText(R.id.tv_days, pct < 0.05 ? "余量告急" : (pct < 0.15 ? "余量偏低" : "余量充足"));
        } else {
            v.setTextViewText(R.id.tv_days, "点右上角刷新");
        }
        v.setTextViewText(R.id.tv_time, updated.length() > 0 ? updated + " 更新" : "未获取");

        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;

        Intent ri = new Intent(ctx, PowerWidgetProvider.class).setAction(ACTION_REFRESH);
        v.setOnClickPendingIntent(R.id.btn_refresh, PendingIntent.getBroadcast(ctx, 102, ri, flags));

        Intent oi = new Intent(ctx, MainActivity.class);
        oi.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        v.setOnClickPendingIntent(R.id.root, PendingIntent.getActivity(ctx, 103, oi, flags));

        return v;
    }

    static double num(String s, double def) {
        try {
            return Double.parseDouble(s.trim());
        } catch (Exception e) {
            return def;
        }
    }
}
