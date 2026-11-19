package cn.gdgm.powerwidget;

import android.content.Context;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * 用电记录。
 *
 * 每抓到一次读数就落一个采样点（时间 + 剩余电量），按天聚合成「当天用了多少」。
 * 存储是一段纯文本，一天一行，行内是 HHmm=值,HHmm=值…，读一次 SharedPreferences 就够，
 * 不需要数据库。剩余电量偶尔会因为充值变大，这种「上升」不计入用量。
 */
public class UsageLog {

    private static final String KEY = "usage_points";
    private static final int KEEP_DAYS = 60;
    /** 读数没变化时，这个间隔内不重复记点（分钟） */
    private static final int DUP_WINDOW = 15;

    /** 一天的聚合结果 */
    public static class Day {
        public String key;          // yyyyMMdd
        public double start;        // 当天首个读数
        public double end;          // 当天末个读数
        public double used;         // 当天用量
        public int points;
        /** 每小时结束时的累计用量，长度 25；-1 表示该小时还没有数据 */
        public float[] hourly = new float[25];
    }

    // ==================== 对外 ====================

    /** 记一个采样点。value 是页面上的剩余电量读数。 */
    public static void record(Context c, double value) {
        if (Double.isNaN(value) || Double.isInfinite(value) || value < 0) return;
        String db = Prefs.get(c, KEY, "");
        String out = append(db, System.currentTimeMillis(), value);
        if (!out.equals(db)) Prefs.set(c, KEY, out);
    }

    /** 最近 n 天（含今天），按时间正序，没有数据的天不返回 */
    public static List<Day> recent(Context c, int n) {
        List<Day> all = parse(Prefs.get(c, KEY, ""));
        if (all.size() <= n) return all;
        return new ArrayList<>(all.subList(all.size() - n, all.size()));
    }

    /** 今天的分时曲线：长度 25，-1 表示该小时还没数据 */
    public static Day today(Context c) {
        List<Day> all = parse(Prefs.get(c, KEY, ""));
        if (all.isEmpty()) return null;
        String k = dayKey(System.currentTimeMillis());
        Day last = all.get(all.size() - 1);
        return k.equals(last.key) ? last : null;
    }

    public static void clear(Context c) {
        Prefs.set(c, KEY, "");
    }

    // ==================== 纯逻辑（可单测） ====================

    public static String append(String db, long ts, double value) {
        String day = dayKey(ts);
        String hm = new SimpleDateFormat("HHmm", Locale.US).format(ts);
        String pt = hm + "=" + fmt(value);

        List<String> lines = new ArrayList<>();
        if (db != null && db.length() > 0) {
            for (String s : db.split("\n")) {
                if (s.trim().length() > 0) lines.add(s.trim());
            }
        }

        String lastLine = lines.isEmpty() ? "" : lines.get(lines.size() - 1);
        if (!lastLine.startsWith(day + "|")) {
            lines.add(day + "|" + pt);
        } else {
            lines.remove(lines.size() - 1);
            String body = lastLine.substring(day.length() + 1);
            int idx = body.lastIndexOf(hm + "=");
            if (idx >= 0) {
                // 同一分钟重复抓：直接覆盖这一分钟的值
                int comma = body.indexOf(',', idx);
                body = body.substring(0, idx) + pt + (comma >= 0 ? body.substring(comma) : "");
            } else if (isDup(body, hm, value)) {
                // 值没变、时间又很近，不必再记一个点
            } else {
                body = body.length() == 0 ? pt : body + "," + pt;
            }
            lines.add(day + "|" + body);
        }

        while (lines.size() > KEEP_DAYS) lines.remove(0);

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(lines.get(i));
        }
        return sb.toString();
    }

    /** 最后一点和这次的值几乎一样、时间又挨着，就当作同一段平台的重复采样 */
    private static boolean isDup(String body, String hm, double value) {
        if (body.length() == 0) return false;
        int idx = body.lastIndexOf(',');
        String last = idx >= 0 ? body.substring(idx + 1) : body;
        int eq = last.indexOf('=');
        if (eq <= 0) return false;
        try {
            String lhm = last.substring(0, eq);
            double lv = Double.parseDouble(last.substring(eq + 1));
            if (Math.abs(lv - value) > 0.005) return false;
            return Math.abs(minutes(lhm) - minutes(hm)) <= DUP_WINDOW;
        } catch (Exception e) {
            return false;
        }
    }

    private static int minutes(String hm) {
        try {
            return Integer.parseInt(hm.substring(0, 2)) * 60 + Integer.parseInt(hm.substring(2));
        } catch (Exception e) {
            return 0;
        }
    }

    /** 解析成按天聚合的列表，顺带算出每天用量与分时累计 */
    public static List<Day> parse(String db) {
        List<Day> out = new ArrayList<>();
        if (db == null || db.length() == 0) return out;

        double carry = Double.NaN;   // 上一段最后读数，用来算跨天那一截
        for (String line : db.split("\n")) {
            line = line.trim();
            int bar = line.indexOf('|');
            if (bar <= 0) continue;
            Day d = new Day();
            d.key = line.substring(0, bar);

            double prev = Double.NaN;
            double used = 0;
            float[] hourly = new float[25];
            for (int i = 0; i < 25; i++) hourly[i] = -1f;

            String body = line.substring(bar + 1);
            if (body.length() == 0) continue;
            for (String seg : body.split(",")) {
                int eq = seg.indexOf('=');
                if (eq <= 0) continue;
                int hh;
                double v;
                try {
                    hh = Integer.parseInt(seg.substring(0, eq)) / 100;
                    v = Double.parseDouble(seg.substring(eq + 1));
                } catch (Exception e) {
                    continue;
                }
                if (hh < 0 || hh > 23) continue;
                if (Double.isNaN(prev)) prev = Double.isNaN(carry) ? v : carry;
                if (d.points == 0) d.start = v;

                double delta = prev - v;
                if (delta > 0.005) used += delta;
                prev = v;
                d.points++;
                hourly[hh] = (float) used;
            }
            if (d.points == 0) continue;
            d.end = prev;
            d.used = used;
            carry = prev;

            // 把有数据的小时向前补齐，曲线才不会在没采样的整点断掉
            float lastVal = -1f;
            for (int i = 0; i < 25; i++) {
                if (hourly[i] >= 0) lastVal = hourly[i];
                else if (lastVal >= 0) hourly[i] = lastVal;
            }
            d.hourly = hourly;
            out.add(d);
        }
        return out;
    }

    // ==================== 小工具 ====================

    public static String dayKey(long ts) {
        return new SimpleDateFormat("yyyyMMdd", Locale.US).format(ts);
    }

    /** 20261118 -> 11/18 */
    public static String shortDay(String key) {
        if (key == null || key.length() != 8) return key;
        return key.substring(4, 6) + "/" + key.substring(6, 8);
    }

    static String fmt(double v) {
        return String.format(Locale.US, "%.2f", v);
    }

    /** 今天是第几天（用于判断某天是不是今天） */
    public static boolean isToday(String key) {
        Calendar c = Calendar.getInstance();
        return dayKey(c.getTimeInMillis()).equals(key);
    }
}
