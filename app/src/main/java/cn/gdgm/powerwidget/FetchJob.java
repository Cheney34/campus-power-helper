package cn.gdgm.powerwidget;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONTokener;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 用不可见的 WebView 打开用户配置的网址，取页面文字后提取数字。
 * 因为和设置页的 WebView 处于同一进程，登录 Cookie 天然共享。
 */
public class FetchJob extends JobService {

    public static final int JOB_ONCE = 71;
    public static final int JOB_PERIODIC = 72;
    private static final long TIMEOUT = 20000L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private WebView web;
    private JobParameters params;
    private boolean done;
    private int attempt;
    /** 页面最终落在哪个地址（用来判断是否被踢回登录页） */
    private String landUrl;

    /** 不依赖布局的取文本：innerText 为空时退回 textContent，并尝试同源 iframe */
    private static final String JS_GRAB =
            "(function(){"
          + "function g(d){try{var b=d.body;if(!b)return'';var t=b.innerText||'';"
          + "if(t.replace(/\\s/g,'').length<6)t=b.textContent||'';return t;}catch(e){return'';}}"
          + "var o=g(document);"
          + "try{for(var i=0;i<window.frames.length;i++){o+='\\n'+g(window.frames[i].document);}}catch(e){}"
          + "return o.slice(0,40000);})()";

    /** 立即抓取一次 */
    public static void runNow(Context c) {
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        JobInfo ji = new JobInfo.Builder(JOB_ONCE, new ComponentName(c, FetchJob.class))
                .setOverrideDeadline(0)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .build();
        js.schedule(ji);
    }

    /** 每 30 分钟自动抓一次 */
    public static void schedulePeriodic(Context c) {
        JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (js == null) return;
        try {
            JobInfo ji = new JobInfo.Builder(JOB_PERIODIC, new ComponentName(c, FetchJob.class))
                    .setPeriodic(30L * 60L * 1000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .build();
            js.schedule(ji);
        } catch (Throwable t) {
            try {
                JobInfo ji = new JobInfo.Builder(JOB_PERIODIC, new ComponentName(c, FetchJob.class))
                        .setPeriodic(30L * 60L * 1000L)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .build();
                js.schedule(ji);
            } catch (Throwable ignored) { }
        }
    }

    @Override
    public boolean onStartJob(final JobParameters p) {
        params = p;
        done = false;
        main.post(new Runnable() {
            @Override
            public void run() {
                start();
            }
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters p) {
        finish(false, "已取消");
        return false;
    }

    private void start() {
        String url = Prefs.get(this, "url", "");
        if (url.length() == 0) {
            Prefs.set(this, "state", "还没设置网址");
            finish(true, null);
            return;
        }
        // token 是这类页面最可靠的登录凭证，优先拼上
        url = TokenStore.buildUrl(this, url);
        try {
            // 后台抓取同样需要登录态：先把本地快照塞回 CookieManager
            CookieStore.restore(this);
            web = new WebView(FetchJob.this);
            WebSettings s = web.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setDatabaseEnabled(true);
            s.setLoadWithOverviewMode(true);
            s.setUseWideViewPort(true);
            String ua = s.getUserAgentString();
            if (ua != null) s.setUserAgentString(ua.replace("; wv", ""));
            try {
                CookieManager.getInstance().setAcceptCookie(true);
                CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
            } catch (Throwable ignored) { }

            web.setWebViewClient(new WebViewClient() {
                @Override
                public void onPageStarted(WebView v, String u, Bitmap f) {
                    landUrl = u;
                    CookieStore.noteHost(FetchJob.this, CookieStore.hostOf(u));
                    TokenStore.capture(FetchJob.this, u);
                }

                @Override
                public void onPageFinished(WebView v, String u) {
                    landUrl = u;
                    CookieStore.noteHost(FetchJob.this, CookieStore.hostOf(u));
                    // 服务器可能在这次请求里换了会话 / 轮换了 token，及时存下来
                    CookieStore.save(FetchJob.this, u);
                    TokenStore.capture(FetchJob.this, u);
                    main.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            grab();
                        }
                    }, 1800);
                }
            });
            web.loadUrl(url);
            main.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!done) {
                        Prefs.set(FetchJob.this, "state", "网页加载超时");
                        finish(true, null);
                    }
                }
            }, TIMEOUT);
        } catch (Throwable t) {
            Prefs.set(this, "state", "无法创建网页组件");
            finish(true, null);
        }
    }

    private void grab() {
        if (done || web == null) return;
        try {
            web.evaluateJavascript(JS_GRAB, new ValueCallback<String>() {
                @Override
                public void onReceiveValue(String value) {
                    boolean ok = handle(value);
                    if (!ok && !done && attempt < 3) {
                        attempt++;
                        main.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                grab();
                            }
                        }, 1600);
                    }
                }
            });
        } catch (Throwable t) {
            Prefs.set(FetchJob.this, "state", "读取页面失败");
            finish(true, null);
        }
    }

    private boolean handle(String raw) {
        String text = decode(raw);
        String regex = Prefs.get(this, "regex", "");
        String v = extract(text, regex);
        if (v == null) {
            String plain = text.replaceAll("\\s", "");
            boolean loginPage = isLoginUrl(landUrl);
            if (loginPage || (plain.length() > 0 && plain.length() < 160
                    && (plain.contains("登录") || plain.contains("Login") || plain.contains("统一认证")))) {
                Prefs.setSync(this, "need_login", "1");
                Prefs.set(this, "state", "登录过期 · 点开 App");
            } else if (plain.length() > 0 && plain.length() < 80) {
                Prefs.set(this, "state", "页面内容异常：" + plain.substring(0, Math.min(16, plain.length())));
            } else {
                Prefs.set(this, "state", attempt < 3 ? "页面还没加载出数据…" : "没找到数字，请填提取规则");
            }
            return false;
        }
        Prefs.set(this, "value", v);
        Prefs.set(this, "updated", new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date()));
        Prefs.set(this, "state", "");
        Prefs.set(this, "need_login", "");
        Prefs.setLong(this, "synced_at", System.currentTimeMillis());
        // 记一个采样点，攒成天就是曲线
        try {
            UsageLog.record(this, Double.parseDouble(v.trim()));
        } catch (Throwable ignored) {
        }
        CookieStore.save(this, landUrl);
        finish(true, null);
        return true;
    }

    /** 统一认证 / CAS / SSO 登录页的常见特征 */
    static boolean isLoginUrl(String url) {
        if (url == null) return false;
        String u = url.toLowerCase(Locale.UK);
        return u.contains("login") || u.contains("authserver") || u.contains("passport")
                || u.contains("/sso") || u.contains("cas/") || u.contains("/auth/");
    }

    /** evaluateJavascript 返回的是 JSON 字符串 */
    private static String decode(String raw) {
        if (raw == null) return "";
        String t = raw.trim();
        if (t.startsWith("\"")) {
            try {
                Object o = new JSONTokener(t).nextValue();
                if (o != null) return o.toString();
            } catch (Exception ignored) { }
        }
        return t;
    }

    static String extract(String text, String regex) {
        if (text == null) return null;
        if (regex != null && regex.trim().length() > 0) {
            try {
                Matcher m = Pattern.compile(regex.trim()).matcher(text);
                if (m.find()) return m.groupCount() >= 1 ? m.group(1) : m.group();
            } catch (Exception ignored) {
                return null;
            }
            return null;
        }
        String[] pats = new String[]{
                "剩余电量[^0-9]{0,12}([0-9]+(?:\\.[0-9]+)?)",
                "剩余电费[^0-9]{0,12}([0-9]+(?:\\.[0-9]+)?)",
                "剩余金额[^0-9]{0,12}([0-9]+(?:\\.[0-9]+)?)",
                "剩余[^0-9]{0,6}([0-9]+(?:\\.[0-9]+)?)\\s*度",
                "余额[^0-9]{0,12}([0-9]+(?:\\.[0-9]+)?)",
                "([0-9]+(?:\\.[0-9]+)?)\\s*度"
        };
        for (String p : pats) {
            Matcher m = Pattern.compile(p).matcher(text);
            if (m.find()) return m.group(1);
        }
        return null;
    }

    private void finish(boolean ok, String msg) {
        if (done) return;
        done = true;
        if (msg != null) Prefs.set(this, "state", msg);
        try {
            if (web != null) {
                // destroy 之前再存一次，避免这轮刷新出来的会话丢掉
                CookieStore.save(this, landUrl != null ? landUrl : web.getUrl());
                TokenStore.capture(this, landUrl != null ? landUrl : web.getUrl());
                web.stopLoading();
                web.destroy();
                web = null;
            }
        } catch (Throwable ignored) { }
        try {
            jobFinished(params, false);
        } catch (Throwable ignored) { }
        PowerWidgetProvider.renderAll(this);
    }
}
