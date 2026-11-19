package cn.gdgm.powerwidget;

import android.content.Context;
import android.content.res.Configuration;

/**
 * 小部件外观设置：深浅模式、背景透明度、强调色。
 * 这些值同时被 App 界面和小部件读取，保证两边一致。
 */
public class Appearance {

    public static final int MODE_SYSTEM = 0;
    public static final int MODE_LIGHT = 1;
    public static final int MODE_DARK = 2;

    /** 可选强调色（去掉 # 的六位十六进制） */
    public static final String[] ACCENTS = {"FF6900", "3482FF", "00B84D", "7C4DFF"};
    public static final String[] ACCENT_NAMES = {"橙", "蓝", "绿", "紫"};

    /**
     * 背景不透明度可选档位，避免 RemoteViews 无法动态改 alpha 的限制。
     * 0 = 完全透明（贴在壁纸上，只留文字与进度条）。
     */
    public static final int[] STEPS = {100, 95, 90, 85, 80, 75, 70, 65, 60, 55, 50,
            45, 40, 35, 30, 25, 20, 15, 10, 5, 0};

    /** 小于等于这个值就算「贴在壁纸上」，改用带阴影的文字排版 */
    public static final int CLEAR_MAX = 5;

    public static int mode(Context c) {
        try {
            return Integer.parseInt(Prefs.get(c, "ui_mode", "0"));
        } catch (Exception e) {
            return MODE_SYSTEM;
        }
    }

    public static void setMode(Context c, int m) {
        Prefs.set(c, "ui_mode", String.valueOf(m));
    }

    public static int alpha(Context c) {
        try {
            return clampAlpha(Integer.parseInt(Prefs.get(c, "widget_alpha", "100")));
        } catch (Exception e) {
            return 100;
        }
    }

    public static void setAlpha(Context c, int a) {
        Prefs.set(c, "widget_alpha", String.valueOf(clampAlpha(a)));
    }

    public static int clampAlpha(int a) {
        return Math.max(0, Math.min(100, a));
    }

    /** 是否处于「全透明、直接贴壁纸」的状态 */
    public static boolean isClear(int alpha) {
        return alpha <= CLEAR_MAX;
    }

    public static boolean isClear(Context c) {
        return isClear(alpha(c));
    }

    /** 把任意透明度吸附到最近的资源档位 */
    public static int snapAlpha(int a) {
        int best = STEPS[0];
        int diff = Integer.MAX_VALUE;
        for (int s : STEPS) {
            int d = Math.abs(s - a);
            if (d < diff) {
                diff = d;
                best = s;
            }
        }
        return best;
    }

    public static String accent(Context c) {
        String v = Prefs.get(c, "accent", ACCENTS[0]);
        for (String a : ACCENTS) {
            if (a.equalsIgnoreCase(v)) return a;
        }
        return ACCENTS[0];
    }

    public static void setAccent(Context c, String hex) {
        Prefs.set(c, "accent", hex);
    }

    public static int accentColor(Context c) {
        try {
            return (int) Long.parseLong("FF" + accent(c), 16);
        } catch (Exception e) {
            return 0xFFFF6900;
        }
    }

    /** 当前是否用深色（跟随系统时读系统配置） */
    public static boolean isDark(Context c) {
        int m = mode(c);
        if (m == MODE_DARK) return true;
        if (m == MODE_LIGHT) return false;
        return isSystemDark(c);
    }

    public static boolean isSystemDark(Context c) {
        try {
            int ui = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            return ui == Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable t) {
            return false;
        }
    }
}
