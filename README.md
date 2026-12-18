# 网页电量 · Web Power Widget

一个 4×2 的 Android 桌面小部件：把**任何需要登录才能看到的数字**搬到桌面。宿舍电费、水费、网费、校园卡余额……只要能在一个网页上看到，就能钉到桌面上。

起因很简单——查一次宿舍剩多少电，要走一遍统一认证、等页面加载、在表格里找到"剩余电量"那一行。现在抬眼就能看到。

<p align="center">
  <img src="docs/images/app-light-dark.png" width="720" alt="浅色与深色界面">
</p>

## 特性

- **不绑定任何学校**：网址、名称、单位、总容量、提取规则都在 App 里改，换一所学校只是换一个网址
- **登录态会保留**：WebView 的 cookie 快照与页面上的 token 一起落盘，进程被系统杀掉后回来不用重新登录
- **小部件可调**：深浅色（跟随系统 / 强制浅 / 强制深）、四种强调色、背景不透明度 0–100%，0 是完全透明、直接压在壁纸上
- **用电统计**：后台每 30 分钟采一次读数，按天折算用量；App 内一行看全今天 / 本周 / 本月 / 年度 / 累计，五个口径可切换，每个口径都能切成柱状或曲线，月与年可往回翻
- **权限克制**：只申请 `INTERNET`、`ACCESS_NETWORK_STATE`、`RECEIVE_BOOT_COMPLETED`，没有定位、没有存储、没有后台常驻服务

## 使用

1. 安装后打开 App，填三项：**名称**（如 `东区2栋 2509`）、**网址**、**单位**（如 `度`）。总容量选填，填了才会画进度条。
2. 点「打开网页 / 登录」，在 App 内的 WebView 里完成登录，然后点「完成」。
3. 回到桌面长按空白处 → 小部件 → 找到「网页电量」→ 拖到桌面。
4. 想立刻刷新：小部件右上角的 ↻，或 App 里的「立即刷新」。

**提取规则**留空时，程序会自动在页面文本里找「剩余电量 / 余额 / 余量」附近的数字；页面写法特殊时再填一条正则，例如 `剩余电量[^\d]*([\d.]+)`。

## 小部件外观

<p align="center">
  <img src="docs/images/alpha-compare.png" width="800" alt="40% 与全透明效果对比">
</p>

不透明度支持 0–100%（每 5% 一档）。降到 0 时没有底色也没有边框，只留数字、圆点、进度条，靠文字自身的投影压在壁纸上——壁纸偏深就选「深色」模式（白字 + 黑投影），偏浅就选「浅色」（深字 + 白投影）。

> 之所以要预生成 42 份背景 drawable，是因为 `RemoteViews` 不支持运行时改 alpha，也不支持替换 `progressDrawable`。这些资源由 `tools/gen_widget_bg.py` 生成。

## 用电统计

<p align="center">
  <img src="docs/images/usage-stats.png" width="820" alt="今天 / 本周 / 本月 / 年度 / 累计">
</p>

> 图示为 4.3 的四口径界面。4.4 在本月与累计之间多了「年度」一格，周/月/年三个视图换成了柱状图。

每次抓取成功都会落一个采样点（时间 + 剩余电量），日用量按相邻采样的**下降量**累加：

- `158.55 → 156.47` 记 2.08 度；
- 中途充值导致读数变大，那一段不计入，避免出现负用量。

卡片顶部一行给出五个口径的读数，下面五张图对应：

| 口径 | 默认画法 | 统计口径 |
|---|---|---|
| 今天 | 0 点到现在（折线，只画到最新一次采样） | 今天 0 点至今 |
| 本周 | 周一–今天，每天一根（柱状/折线），未到的日子不画 | 本周一 00:00 起 |
| 本月 | 所选月份 1 日到今天（当月只画到今天，往月整月；柱状），可翻月 | 所选月份 1 日 00:00 起 |
| 年度 | 所选年份 1 月到本月（当年只画到本月，往年整年；柱状），可翻年 | 所选自然年 1 月 1 日起 |
| 累计 | 逐日累加的曲线 | 自首次记录起 |

图上方右侧的「柱状 / 曲线」是**画法开关**，五个口径共用，选完会记住，下次打开还是这个画法。没选过时按上表给默认值，也就是 4.4 的样子。

画法只改画法，不改数据：本周/本月/年度本来就是「一天（月）一根」，两种画法看着是同一组数；今天与累计是**累计值**，切成柱状时会自动取相邻差，柱子立的是「这一格用了多少」——累计值直接立柱子只能看到一条楼梯，读不出哪段费电。所以「今天」的柱状其实是每小时用量，「累计」的柱状是每日用量，两处说明行末尾都会写一句提醒。

「日均」按**有记录的天数**算，某天没打开 App 不会把平均值拉低。长按「用电统计」标题可清空全部记录。

点「本月」或「年度」后，图上方会出现 `‹ 2026年12月 ›` 的翻页条，可以往回翻到任意月/年；翻到当前月/年时 `›` 会变灰，不会翻进未来。

### 两套数据，各管一段

明细（一天多个采样点）和日汇总（一天一行）分开存，因为两者的量级差了一个数量级：

| 数据 | 内容 | 保留 | 用途 |
|---|---|---|---|
| 明细 `usage_points` | 一天一行，行内 `HHmm=读数` | 60 天 | 今天的分时曲线 |
| 日汇总 `usage_daily` | 一天一行 `yyyyMMdd=当日用量` | 800 天（≈ 两年） | 日 / 周 / 月 / 年统计 |

**为什么必须有两套**：年度统计要读到 1 月 1 日，但明细 60 天就删。日汇总一行只有十几个字节，800 天也才 20KB 左右，所以能一直留着。

明细被 60 天裁剪时，被裁掉的天**先补进日汇总**，不会丢；日汇总自己超过 800 天再被挤出去时，那部分才并进一个累计基数。这样「累计」始终等于所有天之和，既不缩水也不重复计数。

如果系统省电策略限制了后台任务，曲线会出现平坦段或空柱——那是没采到样，不是算错。

### 没有历史数据时

校园接口只返回**当前剩余电量**，不返回历史消耗，所以统计全靠本地攒：

- 新装当天只有「今天」，本周/本月/年度都是空的，会提示「需要持续采集」；
- 后台每 30 分钟采一次，攒满一天才有第一根柱子；
- 想看年度对比，得跨过一个月、跨过一年才有形状。

这是这套方案的固有代价，不是 bug。

## 构建

### Android Studio

直接打开仓库根目录。Gradle 配置在 `app/build.gradle`（AGP 7.4.2 / compileSdk 33），没有任何第三方依赖，同步后即可运行。

### 命令行（不需要 Gradle）

```bash
ANDROID_HOME=~/Android/Sdk ./tools/build.sh
# 或显式指定 SDK 路径
ANDROID_JAR=/path/to/android.jar BT_DIR=/path/to/build-tools/34.0.0 ./tools/build.sh
```

依赖：JDK 8+、Android SDK build-tools、`zip`。产物为 `build/web-power-widget.apk`。

构建脚本走的是 `aapt2 → javac → d8 → zip → zipalign → apksigner`，和 Gradle 内部做的事一样，只是不联网、不需要 Gradle 发行版。

**签名**：仓库不含私钥。把 `release.jks` 与 `keystore.properties` 放进 `signing/`（整个目录已被 `.gitignore` 排除），`tools/build.sh` 与 Gradle 都会自动读取，任何机器构建出的 APK 都是同一张证书，可以直接覆盖安装；没有 `signing/` 时，`build.sh` 会沿用 `build/key.jks`，若也没有就生成一次性 `build/debug.jks`，只适合全新安装、不能覆盖升级。

> Release 里的 APK 由作者私钥签名，证书 SHA-256 `3B:93:3D:90:A2:5E:92:6A:53:BC:C2:FB:C7:18:03:68:6E:6B:3F:2B:1B:E6:92:EF:70:1D:CD:87:F8:7F:C2:5B`。想覆盖安装就用同一份 key，或直接用 Release 附件。

### 测试

共 56 项断言，覆盖聚合口径和新增的长期存档。

用电统计的聚合逻辑（跨天衔接、充值、平台期去重、脏数据、60 天裁剪、日汇总存档、月/年序列）有一份不依赖 JUnit 的测试，直接跑 `main`：

```bash
javac -encoding UTF-8 -cp "$ANDROID_JAR" -d build/test \
  app/src/main/java/cn/gdgm/powerwidget/UsageLog.java \
  app/src/main/java/cn/gdgm/powerwidget/Prefs.java \
  tools/test/UsageTest.java
java -cp "build/test:$ANDROID_JAR" UsageTest
```

`$ANDROID_JAR` 指向 `platforms/android-XX/android.jar`，只是为了让编译期能找到 `Context` 等类型，测试本身不会调用 Android API。

## 目录结构

```
app/src/main/
├── AndroidManifest.xml
├── java/cn/gdgm/powerwidget/
│   ├── MainActivity.java        配置界面：网址、登录、外观、曲线
│   ├── PowerWidgetProvider.java 小部件渲染（RemoteViews）
│   ├── FetchJob.java            JobScheduler + 后台 WebView 抓数
│   ├── ChartView.java           用电图表：折线 / 柱状（纯 Canvas 绘制）
│   ├── UsageLog.java            采样记录、日汇总存档与统计聚合
│   ├── Appearance.java          深浅色 / 透明度 / 强调色
│   ├── Palette.java             miuix 风格配色表
│   ├── CookieStore.java         多域名 cookie 快照
│   ├── SnapCodec.java           快照编解码与合并
│   ├── TokenStore.java          页面 token 的捕获与回填
│   └── Prefs.java               统一的 SharedPreferences 封装
└── res/
    ├── layout/                  界面与小部件布局（含全透明版）
    └── drawable/                背景、进度条、图标

tools/
├── build.sh                     命令行构建
├── gen_widget_bg.py             生成 42 份背景 drawable
└── test/UsageTest.java          用电统计的单元测试（main 方法，无需 JUnit）

docs/images/                     截图
```

## 工作原理

1. `JobScheduler` 每 30 分钟唤醒一次 `FetchJob`；开机后由 `BootReceiver` 重新排期。
2. `FetchJob` 起一个**未挂窗口**的 WebView 加载目标页，注入 JS 抓 `innerText`（为空则退回 `textContent`，并遍历同源 iframe），截断到 40000 字符回传。
3. 用正则或关键词定位到第一个数字，写进 `SharedPreferences`，同时记一个采样点。
4. 通知 `AppWidgetProvider` 重新 `updateAppWidget`，RemoteViews 按当前深浅色、透明度、强调色挑对应资源渲染。
5. 若回传内容像登录页（URL 命中 CAS/SSO 特征，或正文出现"登录"），标记登录过期并在下次打开 App 时自动弹出网页。

## 隐私

- 账号密码不写在代码里，也不上传；登录态只存在 App 私有目录的 `SharedPreferences`
- 所有请求都直接发往你自己填的网址，不经过任何第三方服务器
- App 底部有「清除登录状态」，长按趋势标题可清空历史记录

## 已知限制

- 只适用于能在 DOM 里拿到数字的页面；纯图片或 Canvas 绘制的读数识别不了
- 页面结构大改后可能需要重新填提取规则
- 部分国产 ROM 的省电策略会延迟或杀掉后台任务，必要时在系统设置里给本应用「允许后台活动」

## 许可

[MIT](LICENSE)
