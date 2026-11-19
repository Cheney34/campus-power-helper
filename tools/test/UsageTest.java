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

        System.out.println();
        System.out.println("passed " + pass + ", failed " + fail);
        if (fail > 0) System.exit(1);
    }
}
