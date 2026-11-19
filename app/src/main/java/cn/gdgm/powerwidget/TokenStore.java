package cn.gdgm.powerwidget;

import android.content.Context;
import android.webkit.CookieManager;

/**
 * 第二层保险：URL 里的 token。
 *
 * 实测这类电费页（/powerfee/index?token=xxx）把 token 当登录凭证，
 * 只要参数带上就能进已登录页面，连 cookie 都不需要。
 * 所以把 token 单独存一份，抓取和打开网页时自动拼进 URL。
 *
 * 这样即使 WebView 的 cookie 被系统清掉，也还有一条路能拿到数据。
 */
public class TokenStore {

    private static final String KEY = "page_token";
    private static final String KEY_AT = "page_token_at";
    private static final int MIN_LEN = 8;

    private TokenStore() {
    }

    /** 从 URL 里抠出 token 参数值（纯函数，便于测试） */
    static String tokenFromUrl(String url) {
        if (url == null) return null;
        int i = url.indexOf("token=");
        if (i < 0) return null;
        int s = i + 6;
        int e = s;
        while (e < url.length()) {
            char ch = url.charAt(e);
            if (ch == '&' || ch == '#' || ch == '?') break;
            e++;
        }
        String t = url.substring(s, e).trim();
        return t.length() >= MIN_LEN ? t : null;
    }

    /**
     * 把 token 拼进 URL；URL 里已有 token 就用新的替换（旧 token 可能已失效）。
     * 纯函数，便于测试。
     */
    static String withToken(String url, String token) {
        if (url == null || url.length() == 0) return url;
        if (token == null || token.length() < MIN_LEN) return url;

        int i = url.indexOf("token=");
        if (i >= 0) {
            int s = i + 6;
            int e = s;
            while (e < url.length()) {
                char ch = url.charAt(e);
                if (ch == '&' || ch == '#' || ch == '?') break;
                e++;
            }
            return url.substring(0, s) + token + url.substring(e);
        }

        char sep = url.indexOf('?') >= 0 ? '&' : '?';
        return url + sep + "token=" + token;
    }

    public static void remember(Context c, String token) {
        if (token == null) return;
        String t = token.trim();
        if (t.length() < MIN_LEN) return;
        if (t.equals(Prefs.get(c, KEY, ""))) return;
        Prefs.setSync(c, KEY, t);
        Prefs.setSync(c, KEY_AT, String.valueOf(System.currentTimeMillis()));
    }

    /**
     * 从当前页面地址和 cookie 里抓 token。
     * URL 里的优先（那是这次真正生效的），cookie 作兜底。
     */
    public static void capture(Context c, String url) {
        String fromUrl = tokenFromUrl(url);
        if (fromUrl != null) {
            remember(c, fromUrl);
            return;
        }
        if (url == null) return;
        try {
            String ck = CookieManager.getInstance().getCookie(url);
            if (ck == null) return;
            for (String kv : ck.split(";")) {
                String t = kv.trim();
                if (t.startsWith("token=") && t.length() > 6) {
                    remember(c, t.substring(6));
                    return;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public static String get(Context c) {
        return Prefs.get(c, KEY, "");
    }

    public static boolean has(Context c) {
        return get(c).length() >= MIN_LEN;
    }

    /** 实际去加载 / 抓取用的 URL */
    public static String buildUrl(Context c, String base) {
        return withToken(base, get(c));
    }

    public static void clear(Context c) {
        Prefs.setSync(c, KEY, "");
        Prefs.setSync(c, KEY_AT, "");
    }
}
