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

        System.out.println();
        System.out.println("passed " + pass + ", failed " + fail);
        if (fail > 0) System.exit(1);
    }
}
