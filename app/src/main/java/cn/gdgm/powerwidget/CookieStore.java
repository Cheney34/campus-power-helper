package cn.gdgm.powerwidget;

import android.content.Context;
import android.net.Uri;
import android.text.TextUtils;
import android.webkit.CookieManager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 登录态持久化。
 *
 * 为什么需要它：Android WebView 的 CookieManager 对「会话 cookie」（服务端没给 Expires
 * 的那种）默认只放内存、不落盘，进程一被杀就没了 —— 这正是「过一会儿点进去又要重新登录」
 * 的根因。所以这里做两层保险：
 *
 *   1. 快照：把 cookie 文本存进 SharedPreferences（commit 同步写，避免进程被立刻杀掉丢数据）
 *   2. 回填：每次启动 WebView 之前，把快照逐条 setCookie 塞回去，再 flush
 *
 * 同时记录访问过的域名，兼容 SSO 的跨子域跳转（如 sfrz → cardsso → carduser）。
 */
public class CookieStore {

    private static final String KEY_SNAPSHOT = "cookie_snapshot";
    private static final String KEY_HOSTS = "cookie_hosts";
    private static final int MAX_HOSTS = 16;

    private static CookieManager cm() {
        return CookieManager.getInstance();
    }

    static String hostOf(String url) {
        if (TextUtils.isEmpty(url)) return null;
        try {
            String h = Uri.parse(url).getHost();
            if (h == null) return null;
            h = h.toLowerCase();
            if (!h.contains(".")) return null;
            return h;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 记下这个域名，之后取 cookie 时用 */
    public static void noteHost(Context c, String host) {
        if (TextUtils.isEmpty(host)) return;
        Set<String> set = new LinkedHashSet<>(readHosts(c));
        if (set.contains(host)) return;
        set.add(host);
        List<String> list = new ArrayList<>(set);
        while (list.size() > MAX_HOSTS) list.remove(0);
        Prefs.setSync(c, KEY_HOSTS, TextUtils.join("|", list));
    }

    private static List<String> readHosts(Context c) {
        List<String> out = new ArrayList<>();
        String raw = Prefs.get(c, KEY_HOSTS, "");
        if (raw.length() == 0) return out;
        for (String s : raw.split("\\|")) {
            String t = s.trim();
            if (t.length() > 0) out.add(t);
        }
        return out;
    }

    /**
     * 取某个 URL 可见的 cookie 键值对，只保留 name=value（属性在回填时会重新生成）。
     */
    private static void collect(CookieManager m, String url, Set<String> out) {
        String ck;
        try {
            ck = m.getCookie(url);
        } catch (Throwable t) {
            return;
        }
        if (TextUtils.isEmpty(ck)) return;
        for (String kv : ck.split(";")) {
            String t = kv.trim();
            int eq = t.indexOf('=');
            if (eq <= 0) continue;
            out.add(t);
        }
    }

    /**
     * 把当前所有登录 cookie 拍成快照。currentUrl 可以是 null（比如 Activity 还没加载过页面）。
     */
    public static void save(Context c, String currentUrl) {
        Set<String> hosts = new LinkedHashSet<>(readHosts(c));
        String h = hostOf(currentUrl);
        if (h != null) hosts.add(h);

        CookieManager m = cm();
        List<String[]> encoded = new ArrayList<>();
        int saved = 0;

        for (String host : hosts) {
            // 同一域名下，cookie 的 path 可能不是 /（例如 /powerfee），
            // 单用根路径取会漏，所以把根路径和当前页路径都取一遍再合并去重。
            Set<String> pairs = new LinkedHashSet<>();
            collect(m, "https://" + host + "/", pairs);
            if (h != null && h.equals(host) && !TextUtils.isEmpty(currentUrl)) {
                collect(m, currentUrl, pairs);
            }
            if (pairs.isEmpty()) continue;

            StringBuilder one = new StringBuilder();
            for (String kv : pairs) {
                if (one.length() > 0) one.append("; ");
                one.append(kv);
            }

            encoded.add(new String[]{host, one.toString()});
            saved++;
        }

        // 和旧快照合并：某个域名这次恰好取不到（cookie 被清或页面没经过它）时，
        // 不要把上次存下来的整条丢掉；同域名则用新值覆盖旧值。
        String oldSnap = Prefs.get(c, KEY_SNAPSHOT, "");
        String snap = SnapCodec.merge(oldSnap, encoded);
        if (snap.length() > 0) {
            // 必须同步写：紧接着进程可能就被系统回收了
            Prefs.setSync(c, KEY_SNAPSHOT, snap);
            Prefs.setSync(c, KEY_HOSTS, TextUtils.join("|", hosts));
            Prefs.sp(c).edit().putLong("cookie_saved_at", System.currentTimeMillis()).commit();
        }

        try {
            m.flush();
        } catch (Throwable ignored) {
        }
        if (saved > 0) {
            Prefs.setLong(c, "cookie_count", saved);
        }
    }

    /**
     * 把快照里的 cookie 回填到 CookieManager。必须在使用任何 WebView 的 loadUrl 之前调用。
     */
    public static void restore(Context c) {
        String snap = Prefs.get(c, KEY_SNAPSHOT, "");
        if (snap.length() == 0) return;

        CookieManager m = cm();
        try {
            m.setAcceptCookie(true);
        } catch (Throwable ignored) {
        }

        int restored = 0;
        for (String[] kv : SnapCodec.decode(snap)) {
            String host = kv[0];
            String pair = kv[1];
            try {
                // 属性（domain/path/expires）由这里重新生成，只保留 name=value 就够用
                m.setCookie("https://" + host + "/", pair + "; path=/");
                restored++;
            } catch (Throwable ignored) {
            }
        }

        try {
            m.flush();
        } catch (Throwable ignored) {
        }
        Prefs.setLong(c, "cookie_restored", restored);
    }

    /** 是否已经存过登录态 */
    public static boolean hasSnapshot(Context c) {
        return Prefs.get(c, KEY_SNAPSHOT, "").length() > 0;
    }

    /** 保存时间，用于界面上显示「登录态已保存于 xx」 */
    public static long savedAt(Context c) {
        return Prefs.getLong(c, "cookie_saved_at", 0L);
    }

    /** 彻底清掉登录态（内存 + 磁盘 + 快照） */
    public static void clear(Context c) {
        try {
            CookieManager m = cm();
            m.removeAllCookies(null);
            m.flush();
        } catch (Throwable ignored) {
        }
        Prefs.setSync(c, KEY_SNAPSHOT, "");
        Prefs.setSync(c, KEY_HOSTS, "");
        Prefs.setSync(c, "cookie_saved_at", "");
        Prefs.setSync(c, "cookie_count", "");
    }
}
