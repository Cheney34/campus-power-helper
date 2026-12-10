# 4.5 APK（debug 签名）

- 文件：`web-power-widget-4.5-debug.apk` — versionName 4.5 / versionCode 10，目标 SDK 33，minSdk 23
- 本机用一次性 debug key 签名（仓库不含私钥），**与正式版证书不同**：只能全新安装，装不上就从 4.4 覆盖升级
- 要出可覆盖升级的正式包：把 `release.jks` + `keystore.properties` 放进 `signing/`，再跑 `ANDROID_HOME=... ./tools/build.sh`
