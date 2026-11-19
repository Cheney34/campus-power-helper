package cn.gdgm.powerwidget;

import android.content.Context;
import android.content.SharedPreferences;

public class Prefs {
    private static final String FILE = "power_widget";

    public static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static String get(Context c, String k, String def) {
        return sp(c).getString(k, def);
    }

    public static void set(Context c, String k, String v) {
        sp(c).edit().putString(k, v).apply();
    }

    /** 同步写入：用于不能再丢的数据（登录态快照） */
    public static void setSync(Context c, String k, String v) {
        sp(c).edit().putString(k, v).commit();
    }

    public static long getLong(Context c, String k, long def) {
        return sp(c).getLong(k, def);
    }

    public static void setLong(Context c, String k, long v) {
        sp(c).edit().putLong(k, v).apply();
    }
}
