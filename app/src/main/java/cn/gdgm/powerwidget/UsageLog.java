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
    /** 明细只留这么多天，再老的折进「累计」基数，曲线不会无限长 */
    private static final int KEEP_DAYS = 60;
    /** 读数没变化时，这个间隔内不重复记点（分钟） */
    private static final int DUP_WINDOW = 15;

    /**
     * 长期日汇总存档：一天一行 yyyyMMdd=当日用量。
     *
     * 为什么要有它：明细只留 60 天（一天最多 48 个点，再长 SharedPreferences 就不好看了），
     * 但「年度总电量」要求读到 1 月 1 日。所以明细管**分时曲线**，
     * 这份日汇总管**日/周/月/年统计**，两套数据各管一段，互不拖累。
     * 800 天 ≈ 两年多，足够跨年统计，体积也只有 ~20KB。
     */
    private static final String KEY_DAILY = "usage_daily";
    private static final int KEEP_DAILY_DAYS = 800;

    /** 被裁掉那几天的用量之和，保证「累计」不随保留期缩水 */
    private static final String KEY_BASE = "usage_base";
    private static final String KEY_BASE_DAYS = "usage_base_days";
    /** 第一次记录的时间，用来显示「自 x 月 x 日起」 */
    private static final String KEY_SINCE = "usage_since";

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

    /** 一段时间口径的汇总：今天 / 本周（周一起）/ 本月（1 号起）/ 累计 */
    public static class Stats {
        public double today;
        public double week;
        public double month;
        public double total;
        public double base;         // 已裁掉那些天的累计
        public int days;            // 有记录的天数（含已裁掉的）
        public int weekDays;
        public int monthDays;
        public double weekPeak;
        public String weekPeakKey;
        public double monthPeak;
        public String monthPeakKey;
        /** 本自然年（1 月 1 日起）合计 */
        public double year;
        public int yearDays;
        public double yearPeak;
        public String yearPeakKey;
        public long since;          // 首次记录时间，0 表示未知
        public String lastKey;      // 最近一条记录的日期
    }

    // ==================== 对外 ====================

    /** 记一个采样点。value 是页面上的剩余电量读数。 */
    public static void record(Context c, double value) {
        if (Double.isNaN(value) || Double.isInfinite(value) || value < 0) return;
        String db = Prefs.get(c, KEY, "");
        if (db.length() > 0 && Prefs.get(c, KEY_DAILY, "").length() == 0) migrateDaily(c);
        String out = append(db, System.currentTimeMillis(), value);
        if (out.equals(db)) return;

        // 明细被裁掉的老日期：不并进 base，而是写进长期日汇总——
        // base 只负责「日汇总都装不下」的那部分，否则累计会把同一批电算两遍。
        //
        // 判断「有没有被裁」不能看行数：明细满 60 天时，append 是「加一天、删一天」，
        // 行数恒定 60，lineCount 比较永远为假。要看首日键有没有往后挪。
        String daily = carryDropped(db, out, Prefs.get(c, KEY_DAILY, ""));

        if (db.length() == 0) Prefs.setLong(c, KEY_SINCE, System.currentTimeMillis());
        Prefs.set(c, KEY, out);

        // 顺带把今天的日汇总刷新到长期存档里（同一天反复覆盖，不新增行）
        java.util.List<Day> days = parse(out);
        if (!days.isEmpty()) {
            Day last = days.get(days.size() - 1);
            daily = upsertDaily(daily, last.key, last.used);
        }

        // 日汇总本身超过 800 天被挤出去的那些，才进 base
        double evicted = evictedSum(Prefs.get(c, KEY_DAILY, ""), daily);
        if (evicted > 0) {
            Prefs.set(c, KEY_BASE, fmt(base(c) + evicted));
            Prefs.setLong(c, KEY_BASE_DAYS,
                    Prefs.getLong(c, KEY_BASE_DAYS, 0) + evictedDays(Prefs.get(c, KEY_DAILY, ""), daily));
        }
        if (!daily.equals(Prefs.get(c, KEY_DAILY, ""))) Prefs.set(c, KEY_DAILY, daily);
    }

    /**
     * 明细从 oldDb 变成 newDb 时，把被裁掉的那些天补进日汇总。纯函数，可单测。
     * 判断依据是首日键有没有往后挪，而不是行数——明细满 60 天时行数是恒定的。
     */
    public static String carryDropped(String oldDb, String newDb, String dailyDb) {
        String first = firstKey(newDb);
        String firstBefore = firstKey(oldDb);
        if (oldDb == null || oldDb.length() == 0 || first == null || firstBefore == null) return dailyDb;
        if (first.compareTo(firstBefore) <= 0) return dailyDb;
        String daily = dailyDb == null ? "" : dailyDb;
        java.util.Set<String> known = new java.util.HashSet<>();
        for (Day d : parseDaily(daily)) known.add(d.key);
        for (Day d : parse(oldDb)) {
            if (d.key.compareTo(first) >= 0) continue;
            // 只补缺失，绝不覆盖：这一天在当天已经被记录过，
            // 而从明细重算时它已是第一行，缺了前一天的末读数，会把跨天那一段算丢。
            if (known.contains(d.key)) continue;
            daily = upsertDaily(daily, d.key, d.used);
        }
        return daily;
    }

    /** old 里有、next 里没有的那些天的用量和（即被 800 天上限挤掉的部分） */
    public static double evictedSum(String oldDb, String nextDb) {
        java.util.Set<String> keep = new java.util.HashSet<>();
        for (Day d : parseDaily(nextDb)) keep.add(d.key);
        double s = 0;
        for (Day d : parseDaily(oldDb)) {
            if (!keep.contains(d.key)) s += d.used;
        }
        return s;
    }

    public static int evictedDays(String oldDb, String nextDb) {
        java.util.Set<String> keep = new java.util.HashSet<>();
        for (Day d : parseDaily(nextDb)) keep.add(d.key);
        int n = 0;
        for (Day d : parseDaily(oldDb)) {
            if (!keep.contains(d.key)) n++;
        }
        return n;
    }

    /** 最近 n 天（含今天），按时间正序，没有数据的天不返回 */
    public static List<Day> recent(Context c, int n) {
        List<Day> all = parse(Prefs.get(c, KEY, ""));
        if (all.size() <= n) return all;
        return new ArrayList<>(all.subList(all.size() - n, all.size()));
    }

    /**
     * 统计口径用的日汇总列表，按日期正序。
     * 优先用长期存档（800 天）；老版本升级上来的第一次还没有存档，就用明细兜底。
     */
    public static List<Day> all(Context c) {
        String daily = Prefs.get(c, KEY_DAILY, "");
        if (daily.length() == 0) {
            migrateDaily(c);
            daily = Prefs.get(c, KEY_DAILY, "");
        }
        if (daily.length() > 0) return parseDaily(daily);
        return parse(Prefs.get(c, KEY, ""));
    }

    /**
     * 老版本升上来（或日汇总空着）时，用明细补一份日汇总。
     * record() 也要先调一次：否则第一条导致滚动的记录会只写进 1 天，
     * 之后 migrateDaily 看到"非空"就不再补，前面 59 天就全丢了。
     */
    private static void migrateDaily(Context c) {
        String db = Prefs.get(c, KEY, "");
        if (db.length() == 0) return;
        StringBuilder sb = new StringBuilder();
        for (Day d : parse(db)) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(d.key).append('=').append(fmt(d.used));
        }
        if (sb.length() > 0) Prefs.set(c, KEY_DAILY, sb.toString());
    }

    /** 今天的分时曲线：长度 25，-1 表示该小时还没数据 */
    public static Day today(Context c) {
        List<Day> all = parse(Prefs.get(c, KEY, ""));
        if (all.isEmpty()) return null;
        String k = dayKey(System.currentTimeMillis());
        Day last = all.get(all.size() - 1);
        return k.equals(last.key) ? last : null;
    }

    public static Stats stats(Context c) {
        List<Day> all = all(c);
        long since = Prefs.getLong(c, KEY_SINCE, 0L);
        if (since == 0 && !all.isEmpty()) since = keyToMillis(all.get(0).key);
        return compute(all, base(c), (int) Prefs.getLong(c, KEY_BASE_DAYS, 0),
                since, System.currentTimeMillis());
    }

    public static void clear(Context c) {
        Prefs.set(c, KEY, "");
        Prefs.set(c, KEY_DAILY, "");
        Prefs.set(c, KEY_BASE, "0.00");
        Prefs.setLong(c, KEY_BASE_DAYS, 0L);
        Prefs.setLong(c, KEY_SINCE, 0L);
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

            // 把有数据的小时向前补齐，曲线才不会在没采样的整点断掉；
            // 但只补到最后一个「真实采样小时」，不要一路补到 24 点——
            // 否则今天的分时曲线会平直拖到 24:00，末点落在午夜，看着像超前。
            int lastReal = -1;
            for (int i = 0; i < 25; i++) {
                if (hourly[i] >= 0) lastReal = i;
            }
            float lastVal = -1f;
            for (int i = 0; i <= lastReal; i++) {
                if (hourly[i] >= 0) lastVal = hourly[i];
                else if (lastVal >= 0) hourly[i] = lastVal;
            }
            d.hourly = hourly;
            out.add(d);
        }
        return out;
    }

    // ==================== 长期日汇总（纯逻辑） ====================

    /**
     * 写入/更新某一天的用量：已有这行就覆盖，没有就按日期顺序插进去，超期从最老的开始裁。
     * 纯函数，无副作用，便于单测。
     */
    public static String upsertDaily(String db, String dayKey, double used) {
        if (dayKey == null || dayKey.length() != 8) return db == null ? "" : db;
        java.util.TreeMap<String, Double> map = new java.util.TreeMap<>();
        if (db != null && db.length() > 0) {
            for (String line : db.split("\n")) {
                String s = line.trim();
                if (s.length() == 0) continue;
                int eq = s.indexOf('=');
                if (eq != 8) continue;
                try {
                    map.put(s.substring(0, 8), Double.parseDouble(s.substring(9)));
                } catch (Exception ignored) {
                }
            }
        }
        map.put(dayKey, used);
        while (map.size() > KEEP_DAILY_DAYS) {
            map.pollFirstEntry();
        }
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, Double> e : map.entrySet()) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(e.getKey()).append('=').append(fmt(e.getValue()));
        }
        return sb.toString();
    }

    /** 解析长期日汇总：yyyyMMdd=用量 → Day（只有 key/used/start/end 有意义） */
    public static List<Day> parseDaily(String db) {
        List<Day> out = new ArrayList<>();
        if (db == null || db.length() == 0) return out;
        for (String line : db.split("\n")) {
            String s = line.trim();
            if (s.length() == 0) continue;
            int eq = s.indexOf('=');
            if (eq != 8) continue;
            Day d = new Day();
            d.key = s.substring(0, 8);
            try {
                d.used = Double.parseDouble(s.substring(9));
            } catch (Exception e) {
                continue;
            }
            d.points = 1;
            out.add(d);
        }
        return out;
    }

    /** 某个月（yyyyMM）的逐日用量，按 1..天数 铺开，缺的补 0。给月视图柱状图用 */
    public static float[] monthSeries(List<Day> all, String ym) {
        int days = daysInMonth(ym);
        float[] v = new float[days];
        if (all == null) return v;
        for (Day d : all) {
            if (d.key == null || d.key.length() != 8 || !d.key.startsWith(ym)) continue;
            int day = Integer.parseInt(d.key.substring(6, 8));
            if (day >= 1 && day <= days) v[day - 1] = (float) d.used;
        }
        return v;
    }

    /** 某一年（yyyy）的逐月合计，长度 12。给年视图柱状图用 */
    public static float[] yearSeries(List<Day> all, String year) {
        float[] v = new float[12];
        if (all == null) return v;
        for (Day d : all) {
            if (d.key == null || d.key.length() != 8 || !d.key.startsWith(year)) continue;
            int m = Integer.parseInt(d.key.substring(4, 6));
            if (m >= 1 && m <= 12) v[m - 1] += (float) d.used;
        }
        return v;
    }

    /** 某个月 / 某年的合计，纯函数 */
    public static double sumMonth(List<Day> all, String ym) {
        double s = 0;
        if (all == null) return 0;
        for (Day d : all) {
            if (d.key != null && d.key.startsWith(ym)) s += d.used;
        }
        return s;
    }

    public static double sumYear(List<Day> all, String year) {
        double s = 0;
        if (all == null) return 0;
        for (Day d : all) {
            if (d.key != null && d.key.startsWith(year)) s += d.used;
        }
        return s;
    }

    /** yyyyMM 这个月有多少天 */
    public static int daysInMonth(String ym) {
        if (ym == null || ym.length() != 6) return 31;
        try {
            int y = Integer.parseInt(ym.substring(0, 4));
            int m = Integer.parseInt(ym.substring(4, 6));
            Calendar c = Calendar.getInstance();
            c.clear();
            c.set(y, m - 1, 1);
            return c.getActualMaximum(Calendar.DAY_OF_MONTH);
        } catch (Exception e) {
            return 31;
        }
    }

    /**
     * 汇总计算（纯函数，可单测）。口径：
     *   今天   = 今天那一行
     *   本周   = 本周一 00:00 起，到最近一条记录为止
     *   本月   = 本月 1 日起
     *   本年   = 本年 1 月 1 日起
     *   累计   = 保留期内所有天 + 已被裁掉的基数
     * 日均按「有记录的天数」算，没打开 App 的那天不拉低平均值。
     */
    public static Stats compute(List<Day> all, double base, int baseDays, long since, long now) {
        Stats s = new Stats();
        s.base = base;
        s.since = since;
        if (all == null) all = new ArrayList<>();

        String todayKey = dayKey(now);
        String weekStart = weekStartKey(now);
        String monthPrefix = todayKey.substring(0, 6);
        String yearPrefix = todayKey.substring(0, 4);

        for (Day d : all) {
            s.total += d.used;
            s.days++;
            s.lastKey = d.key;
            if (todayKey.equals(d.key)) s.today = d.used;

            if (d.key.compareTo(weekStart) >= 0 && d.key.compareTo(todayKey) <= 0) {
                s.week += d.used;
                s.weekDays++;
                if (d.used > s.weekPeak) {
                    s.weekPeak = d.used;
                    s.weekPeakKey = d.key;
                }
            }
            if (d.key.startsWith(monthPrefix)) {
                s.month += d.used;
                s.monthDays++;
                if (d.used > s.monthPeak) {
                    s.monthPeak = d.used;
                    s.monthPeakKey = d.key;
                }
            }
            if (d.key.startsWith(yearPrefix) && d.key.compareTo(todayKey) <= 0) {
                s.year += d.used;
                s.yearDays++;
                if (d.used > s.yearPeak) {
                    s.yearPeak = d.used;
                    s.yearPeakKey = d.key;
                }
            }
        }
        s.total += base;
        s.days += baseDays;
        return s;
    }

    private static double base(Context c) {
        return parseDouble(Prefs.get(c, KEY_BASE, "0"), 0);
    }

    private static String firstKey(String db) {
        if (db == null) return null;
        for (String line : db.split("\n")) {
            int bar = line.indexOf('|');
            if (bar > 0) return line.substring(0, bar).trim();
        }
        return null;
    }

    private static double parseDouble(String s, double def) {
        try {
            return Double.parseDouble(s);
        } catch (Exception e) {
            return def;
        }
    }

    /** 本周一（00:00）的日期键 */
    public static String weekStartKey(long ts) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        // Calendar 里周日是 1，换算成「距离本周一几天」
        int back = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7;
        c.add(Calendar.DAY_OF_YEAR, -back);
        return dayKey(c.getTimeInMillis());
    }

    /** 周几：周一 / 周二 …（给「最高的一天」这类文案用） */
    public static String weekdayCn(String key) {
        long ts = keyToMillis(key);
        if (ts <= 0) return "";
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ts);
        String[] names = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};
        return names[c.get(Calendar.DAY_OF_WEEK) - 1];
    }

    public static long keyToMillis(String key) {
        if (key == null || key.length() != 8) return 0;
        try {
            Calendar c = Calendar.getInstance();
            c.clear();
            c.set(Integer.parseInt(key.substring(0, 4)),
                    Integer.parseInt(key.substring(4, 6)) - 1,
                    Integer.parseInt(key.substring(6, 8)));
            return c.getTimeInMillis();
        } catch (Exception e) {
            return 0;
        }
    }

    // ==================== 小工具 ====================

    public static String dayKey(long ts) {
        return new SimpleDateFormat("yyyyMMdd", Locale.US).format(ts);
    }

    /** yyyyMM */
    public static String monthKey(long ts) {
        return new SimpleDateFormat("yyyyMM", Locale.US).format(ts);
    }

    /** 月份前后平移：202612 + 1 -> 202701 */
    public static String shiftMonth(String ym, int delta) {
        if (ym == null || ym.length() != 6) return ym;
        try {
            Calendar c = Calendar.getInstance();
            c.clear();
            c.set(Integer.parseInt(ym.substring(0, 4)),
                    Integer.parseInt(ym.substring(4, 6)) - 1, 1);
            c.add(Calendar.MONTH, delta);
            return monthKey(c.getTimeInMillis());
        } catch (Exception e) {
            return ym;
        }
    }

    /** 202612 -> 2026年12月 */
    public static String monthLabel(String ym) {
        if (ym == null || ym.length() != 6) return ym;
        return ym.substring(0, 4) + "年" + Integer.parseInt(ym.substring(4, 6)) + "月";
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
