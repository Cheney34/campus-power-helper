import cn.gdgm.powerwidget.UsageLog;

import java.util.Calendar;
import java.util.List;

public class UsageTest {

    static int pass = 0, fail = 0;

    static long at(int y, int m, int d, int hh, int mm) {
        Calendar c = Calendar.getInstance();
        c.set(y, m - 1, d, hh, mm, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    static void check(String name, boolean ok, String detail) {
        if (ok) {
            pass++;
            System.out.println("  ok   " + name);
        } else {
            fail++;
            System.out.println("  FAIL " + name + "  -> " + detail);
        }
    }

    static double d(String s) {
        return Double.parseDouble(s);
    }

    public static void main(String[] args) {
        // 1. 一天内连续下降
        String db = "";
        db = UsageLog.append(db, at(2026, 11, 18, 8, 0), 100.00);
        db = UsageLog.append(db, at(2026, 11, 18, 12, 0), 98.00);
        db = UsageLog.append(db, at(2026, 11, 18, 18, 0), 95.00);
        List<UsageLog.Day> ds = UsageLog.parse(db);
        check("单天用量 = 5", ds.size() == 1 && Math.abs(ds.get(0).used - 5.0) < 1e-6,
                "size=" + ds.size() + " used=" + (ds.isEmpty() ? "-" : ds.get(0).used));
        check("单天 start/end", ds.size() == 1
                && Math.abs(ds.get(0).start - 100.0) < 1e-6
                && Math.abs(ds.get(0).end - 95.0) < 1e-6, "" + ds.get(0).start + "/" + ds.get(0).end);
        check("采样点数 = 3", ds.size() == 1 && ds.get(0).points == 3, "" + ds.get(0).points);

        // 2. 充值：余量上升的那一段不算用量
        db = "";
        db = UsageLog.append(db, at(2026, 11, 17, 9, 0), 100.00);
        db = UsageLog.append(db, at(2026, 11, 17, 10, 0), 98.00);
        db = UsageLog.append(db, at(2026, 11, 17, 11, 0), 200.00);  // 充值
        db = UsageLog.append(db, at(2026, 11, 17, 12, 0), 195.00);
        ds = UsageLog.parse(db);
        check("充值不计入用量 = 7", Math.abs(ds.get(0).used - 7.0) < 1e-6, "" + ds.get(0).used);

        // 3. 跨天：第二天的第一段用量要算在第二天
        db = "";
        db = UsageLog.append(db, at(2026, 11, 16, 23, 0), 50.00);
        db = UsageLog.append(db, at(2026, 11, 17, 0, 0), 49.00);
        db = UsageLog.append(db, at(2026, 11, 17, 1, 0), 48.00);
        ds = UsageLog.parse(db);
        check("跨天两行", ds.size() == 2, "size=" + ds.size());
        check("次日用量 = 2", ds.size() == 2 && Math.abs(ds.get(1).used - 2.0) < 1e-6,
                ds.size() == 2 ? "" + ds.get(1).used : "");

        // 4. 同一分钟重复抓：覆盖，不重复记
        db = "";
        db = UsageLog.append(db, at(2026, 11, 18, 9, 0), 100.00);
        db = UsageLog.append(db, at(2026, 11, 18, 9, 0), 99.50);
        ds = UsageLog.parse(db);
        check("同分钟覆盖", ds.get(0).points == 1 && Math.abs(ds.get(0).used) < 1e-6,
                "pts=" + ds.get(0).points + " used=" + ds.get(0).used);

        // 5. 值没变 + 时间挨着 → 不记
        db = "";
        db = UsageLog.append(db, at(2026, 11, 18, 9, 0), 100.00);
        db = UsageLog.append(db, at(2026, 11, 18, 9, 10), 100.00);
        db = UsageLog.append(db, at(2026, 11, 18, 9, 40), 100.00);  // 超过 15 分钟，保留
        ds = UsageLog.parse(db);
        check("平台期去重", ds.get(0).points == 2, "pts=" + ds.get(0).points);

        // 6. 分时累计：9 点 100、12 点 97、18 点 95
        db = "";
        db = UsageLog.append(db, at(2026, 11, 18, 9, 0), 100.00);
        db = UsageLog.append(db, at(2026, 11, 18, 12, 0), 97.00);
        db = UsageLog.append(db, at(2026, 11, 18, 18, 0), 95.00);
        UsageLog.Day day = UsageLog.parse(db).get(0);
        check("9 点累计 0", Math.abs(day.hourly[9]) < 1e-6, "" + day.hourly[9]);
        check("12 点累计 3", Math.abs(day.hourly[12] - 3f) < 1e-6, "" + day.hourly[12]);
        check("15 点保持 3", Math.abs(day.hourly[15] - 3f) < 1e-6, "" + day.hourly[15]);
        check("18 点累计 5", Math.abs(day.hourly[18] - 5f) < 1e-6, "" + day.hourly[18]);
        check("次日 0 点之前无数据", day.hourly[8] < 0, "" + day.hourly[8]);

        // 7. 保留 60 天
        db = "";
        for (int i = 0; i < 80; i++) {
            db = UsageLog.append(db, at(2026, 11, 18, 8, 0) - i * 86400000L, 100 + i);
        }
        ds = UsageLog.parse(db);
        check("裁剪到 60 天", ds.size() == 60, "size=" + ds.size());

        // 8. 脏数据不崩
        db = "20261118|0800=abc,0900=,xyz,1000=12.3\n坏了\n\n20261119|0900=10.0";
        ds = UsageLog.parse(db);
        check("脏数据能跳过", ds.size() >= 1, "size=" + ds.size());

        // 9. 汇总口径：今天 / 本周（周一起）/ 本月 / 累计
        db = "";
        db = UsageLog.append(db, at(2026, 10, 31, 20, 0), 100.00);
        db = UsageLog.append(db, at(2026, 11, 1, 20, 0), 99.00);   // 11/01 用 1
        db = UsageLog.append(db, at(2026, 11, 10, 20, 0), 97.00);  // 11/10 用 2
        db = UsageLog.append(db, at(2026, 11, 15, 20, 0), 94.00);  // 11/15 用 3
        db = UsageLog.append(db, at(2026, 11, 16, 20, 0), 90.00);  // 11/16 用 4
        db = UsageLog.append(db, at(2026, 11, 17, 20, 0), 85.00);  // 11/17 用 5
        db = UsageLog.append(db, at(2026, 11, 18, 20, 0), 79.00);  // 11/18 用 6
        ds = UsageLog.parse(db);
        long now = at(2026, 11, 18, 21, 0);
        UsageLog.Stats st = UsageLog.compute(ds, 0, 0, at(2026, 10, 31, 20, 0), now);
        check("今天 = 6", Math.abs(st.today - 6) < 1e-6, "" + st.today);
        check("本周 = 15（周一起）", Math.abs(st.week - 15) < 1e-6, "" + st.week);
        check("本月 = 21", Math.abs(st.month - 21) < 1e-6, "" + st.month);
        check("累计 = 21（首点只作起点，不算用量）", Math.abs(st.total - 21) < 1e-6, "" + st.total);
        check("天数 7 / 本周 3 / 本月 6",
                st.days == 7 && st.weekDays == 3 && st.monthDays == 6,
                st.days + "/" + st.weekDays + "/" + st.monthDays);
        check("峰值日 = 11/18 6 度",
                Math.abs(st.weekPeak - 6) < 1e-6 && "20261118".equals(st.monthPeakKey),
                st.weekPeak + "/" + st.monthPeakKey);
        check("本月峰值 6 度", Math.abs(st.monthPeak - 6) < 1e-6, "" + st.monthPeak);

        // 10. 被裁掉的老数据要算进累计
        st = UsageLog.compute(ds, 50, 30, 0, now);
        check("累计含基数 = 71", Math.abs(st.total - 71) < 1e-6, "" + st.total);
        check("天数含基数 = 37", st.days == 37, "" + st.days);

        // 11. 周起点：周日归上一个周一
        check("周三所属周一", "20261116".equals(UsageLog.weekStartKey(now)),
                UsageLog.weekStartKey(now));
        check("周日归上周一", "20261116".equals(UsageLog.weekStartKey(at(2026, 11, 22, 10, 0))),
                UsageLog.weekStartKey(at(2026, 11, 22, 10, 0)));

        // 12. 跨月：12/01 时本月归零、周从 11/30 起
        UsageLog.Stats dec = UsageLog.compute(ds, 0, 0, 0, at(2026, 12, 1, 9, 0));
        check("12/01 本月 = 0", Math.abs(dec.month) < 1e-6, "" + dec.month);
        check("12/01 今天 = 0", Math.abs(dec.today) < 1e-6, "" + dec.today);
        check("12/01 周起点 = 11/30", "20261130".equals(UsageLog.weekStartKey(at(2026, 12, 1, 9, 0))),
                UsageLog.weekStartKey(at(2026, 12, 1, 9, 0)));

        // 13. 周几文案
        check("20261118 是周三", "周三".equals(UsageLog.weekdayCn("20261118")),
                UsageLog.weekdayCn("20261118"));

        // 14. 年度口径
        check("本年 = 21（11 月的都在今年）", Math.abs(st.year - 21) < 1e-6, "" + st.year);
        check("本年天数 = 7（含 10/31 这个起点日）", st.yearDays == 7, "" + st.yearDays);
        UsageLog.Stats nextYear = UsageLog.compute(ds, 0, 0, 0, at(2027, 1, 2, 9, 0));
        check("跨年后本年归零", Math.abs(nextYear.year) < 1e-6, "" + nextYear.year);

        // 15. 长期日汇总：写入 / 覆盖 / 排序
        String daily = UsageLog.upsertDaily("", "20261118", 2.5);
        check("日汇总单条", "20261118=2.50".equals(daily), daily);
        daily = UsageLog.upsertDaily(daily, "20261117", 1.0);
        check("日汇总按日期排序", ("20261117=1.00\n20261118=2.50").equals(daily), daily);
        daily = UsageLog.upsertDaily(daily, "20261118", 3.75);
        check("同日覆盖不新增行", daily.split("\n").length == 2
                && Math.abs(UsageLog.parseDaily(daily).get(1).used - 3.75) < 1e-6, daily.replace("\n", " / "));

        // 16. 日汇总上限 800 天，超了从最老的裁
        daily = "";
        for (int i = 0; i < 820; i++) {
            daily = UsageLog.upsertDaily(daily, shiftKey("20231101", i), 1.0);
        }
        List<UsageLog.Day> dd = UsageLog.parseDaily(daily);
        check("日汇总裁剪到 800 行", dd.size() == 800, "size=" + dd.size());
        check("留下的是最新的", dd.get(dd.size() - 1).key.compareTo(dd.get(0).key) > 0,
                dd.get(0).key + " → " + dd.get(dd.size() - 1).key);

        // 17. 月度 / 年度序列
        String md = "";
        for (int dd2 = 1; dd2 <= 30; dd2++) {
            md = UsageLog.upsertDaily(md, "202611" + two(dd2), dd2);
        }
        dd = UsageLog.parseDaily(md);
        float[] nov = UsageLog.monthSeries(dd, "202611");
        check("11 月序列 30 格（11 月本来就 30 天）", nov.length == 30, "" + nov.length);
        check("11 月逐日对上", Math.abs(nov[0] - 1) < 1e-6 && Math.abs(nov[29] - 30) < 1e-6,
                nov[0] + " / " + nov[29]);
        check("11 月合计 465（1+…+30）", Math.abs(UsageLog.sumMonth(dd, "202611") - 465) < 1e-6,
                "" + UsageLog.sumMonth(dd, "202611"));
        check("12 月合计 0", Math.abs(UsageLog.sumMonth(dd, "202612")) < 1e-6, "");
        float[] months = UsageLog.yearSeries(dd, "2026");
        check("年序列 12 格且 11 月 = 465",
                months.length == 12 && Math.abs(months[10] - 465f) < 1e-6, "" + months[10]);
        check("年合计 465", Math.abs(UsageLog.sumYear(dd, "2026") - 465) < 1e-6, "");
        check("2026 年 2 月有 28 天", UsageLog.daysInMonth("202602") == 28, "");
        check("2026 年 12 月有 31 天", UsageLog.daysInMonth("202612") == 31, "");

        // 18. 月份翻页与文案
        check("202612 +1 = 202701", "202701".equals(UsageLog.shiftMonth("202612", 1)),
                UsageLog.shiftMonth("202612", 1));
        check("202601 -1 = 202512", "202512".equals(UsageLog.shiftMonth("202601", -1)),
                UsageLog.shiftMonth("202601", -1));
        check("月份文案", "2026年12月".equals(UsageLog.monthLabel("202612")),
                UsageLog.monthLabel("202612"));

        // 18.5 明细满 60 天时的滚动：行数不变，但被挤掉的那天必须进日汇总
        String d60 = "";
        for (int i = 59; i >= 0; i--) {
            d60 = UsageLog.append(d60, at(2026, 11, 18, 8, 0) - i * 86400000L, 1000 - i);
        }
        java.util.List<UsageLog.Day> before = UsageLog.parse(d60);
        String d61 = UsageLog.append(d60, at(2026, 11, 19, 8, 0), 900.0);   // 新的一天，触发滚动
        java.util.List<UsageLog.Day> after = UsageLog.parse(d61);
        check("明细始终保持 60 行", before.size() == 60 && after.size() == 60,
                before.size() + " -> " + after.size());
        String carried = UsageLog.carryDropped(d60, d61, "");
        check("滚动时补进日汇总 1 天", UsageLog.parseDaily(carried).size() == 1,
                "size=" + UsageLog.parseDaily(carried).size());
        check("补的是被挤掉的最老那天",
                UsageLog.parseDaily(carried).get(0).key.equals(before.get(0).key),
                UsageLog.parseDaily(carried).get(0).key + " vs " + before.get(0).key);
        check("没有滚动时不补", UsageLog.carryDropped(d60, d60, "").length() == 0, "");

        // 19. 超上限时挤出去的用量要能被识别（用于并进 base，避免重复计数）
        String oldDb = UsageLog.upsertDaily("", "20200101", 5.0);
        oldDb = UsageLog.upsertDaily(oldDb, "20200102", 6.0);
        String newDb = UsageLog.upsertDaily("", "20200102", 6.0);
        check("挤出的量与天数", Math.abs(UsageLog.evictedSum(oldDb, newDb) - 5.0) < 1e-6
                && UsageLog.evictedDays(oldDb, newDb) == 1,
                UsageLog.evictedSum(oldDb, newDb) + "/" + UsageLog.evictedDays(oldDb, newDb));
        check("没挤出时为 0", UsageLog.evictedSum(newDb, newDb) < 1e-9, "");

        // 20. 脏日汇总不崩
        dd = UsageLog.parseDaily("20261118=abc\n20261117\n=1.0\n20261119=2.0");
        check("脏日汇总只留合法行", dd.size() == 1 && "20261119".equals(dd.get(0).key),
                "size=" + dd.size());

        System.out.println();
        System.out.println("passed " + pass + ", failed " + fail);
        if (fail > 0) System.exit(1);
    }

    static String two(int v) {
        return v < 10 ? "0" + v : String.valueOf(v);
    }

    /** 从某天起推 n 天，得到 yyyyMMdd */
    static String shiftKey(String start, int n) {
        Calendar c = Calendar.getInstance();
        c.clear();
        c.set(Integer.parseInt(start.substring(0, 4)),
                Integer.parseInt(start.substring(4, 6)) - 1,
                Integer.parseInt(start.substring(6, 8)));
        c.add(Calendar.DAY_OF_YEAR, n);
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US);
        return f.format(c.getTimeInMillis());
    }

    static String toDb(List<UsageLog.Day> days) {
        StringBuilder sb = new StringBuilder();
        for (UsageLog.Day d : days) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(d.key).append('=').append(String.format(java.util.Locale.US, "%.2f", d.used));
        }
        return sb.toString();
    }
}
