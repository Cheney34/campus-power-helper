package cn.gdgm.powerwidget;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 重启 / 覆盖安装后把 30 分钟的定时抓取重新挂上。
 * JobScheduler 的 persisted 任务在部分 MIUI 版本上不会自动恢复，所以这里再兜一次。
 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context c, Intent i) {
        if (c == null || i == null) return;
        String a = i.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(a)
                || "android.intent.action.QUICKBOOT_POWERON".equals(a)
                || "com.htc.intent.action.QUICKBOOT_POWERON".equals(a)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) {
            FetchJob.schedulePeriodic(c);
            if (CookieStore.hasSnapshot(c)) {
                FetchJob.runNow(c);
            }
        }
    }
}
