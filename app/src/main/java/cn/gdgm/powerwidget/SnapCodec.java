package cn.gdgm.powerwidget;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 登录态快照的编解码，纯 Java 实现（不依赖 Android），方便单独验证。
 *
 * 快照格式：
 *     host1 \u0001 name=value; name2=value2 \u0002 host2 \u0001 name3=value3
 *
 * 用控制字符分隔，避免和 cookie 里可能出现的 : / , ; 冲突。
 */
final class SnapCodec {

    static final char SEP_ITEM = '\u0002';   // 域名之间
    static final char SEP_HOST = '\u0001';   // 域名与 cookie 之间

    private SnapCodec() {
    }

    /**
     * @param hostCookies 每项为 {host, "a=1; b=2"}
     * @return 快照字符串，空输入返回 ""
     */
    static String encode(List<String[]> hostCookies) {
        if (hostCookies == null || hostCookies.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String[] item : hostCookies) {
            if (item == null || item.length < 2) continue;
            String host = item[0];
            String cookies = item[1];
            if (host == null || host.length() == 0) continue;
            if (cookies == null || cookies.length() == 0) continue;
            if (sb.length() > 0) sb.append(SEP_ITEM);
            sb.append(host).append(SEP_HOST).append(cookies);
        }
        return sb.toString();
    }

    /**
     * 把本次抓到的 cookie 合并进旧快照。
     * 目的：某个域名这次恰好取不到 cookie 时，不要把它上次存的那条丢掉；
     *      同一个域名则用新值覆盖旧值。
     */
    static String merge(String oldSnap, List<String[]> fresh) {
        Map<String, String> merged = new LinkedHashMap<>();

        if (oldSnap != null && oldSnap.length() > 0) {
            for (String part : oldSnap.split(String.valueOf(SEP_ITEM))) {
                int i = part.indexOf(SEP_HOST);
                if (i > 0 && i < part.length() - 1) {
                    merged.put(part.substring(0, i), part.substring(i + 1));
                }
            }
        }

        if (fresh != null) {
            for (String[] e : fresh) {
                if (e == null || e.length < 2) continue;
                if (e[0] == null || e[0].length() == 0) continue;
                if (e[1] == null || e[1].length() == 0) continue;
                merged.put(e[0], e[1]);
            }
        }

        List<String[]> list = new ArrayList<>();
        for (Map.Entry<String, String> e : merged.entrySet()) {
            list.add(new String[]{e.getKey(), e.getValue()});
        }
        return encode(list);
    }

    /**
     * 解析快照，拆成一条条可直接 setCookie 的键值对。
     *
     * @return 每项为 {host, "name=value"}
     */
    static List<String[]> decode(String snap) {
        List<String[]> out = new ArrayList<>();
        if (snap == null || snap.length() == 0) return out;

        for (String part : snap.split(String.valueOf(SEP_ITEM))) {
            if (part == null || part.length() == 0) continue;
            int i = part.indexOf(SEP_HOST);
            if (i <= 0 || i >= part.length() - 1) continue;

            String host = part.substring(0, i).trim();
            String cookies = part.substring(i + 1);
            if (host.length() == 0 || cookies.length() == 0) continue;

            for (String kv : cookies.split(";")) {
                String t = kv.trim();
                int eq = t.indexOf('=');
                if (eq <= 0 || eq == t.length() - 1) continue;   // 没有值的不还原
                out.add(new String[]{host, t});
            }
        }
        return out;
    }
}
