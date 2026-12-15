# 摘水果 · 儿童早教控制器（Android App）

原生壳 + WebView 架构：WebView 加载家里 Mac mini 上的控制器网页，App 通过 `AndroidSpeech` 桥把 Android 系统语音识别提供给网页。这样绕开浏览器"非安全上下文禁用语音"的限制。

## 工作原理

1. 首次打开输入电脑地址（如 `192.168.1.10:3000`），App 记住它。
2. App 全屏打开 `http://地址/phone`，界面与原来的 PWA 一致。
3. 孩子点"说话"，App 调用系统语音识别，把识别结果回传给网页做词表匹配。
4. 电视端仍用浏览器打开 `http://地址/tv` 全屏显示。

## 系统要求

- Android 6.0（API 23）及以上
- 手机与电脑在同一 Wi-Fi
- 电脑上已运行 `prototype/server.js`（双击 `启动.bat`）

## 云端编译

已配置 GitHub Actions：推送到 `main` 分支自动编译，在 Actions 运行结果的 Artifacts 中下载 `摘水果-APK`，解压得到 APK 安装到手机。

也可手动触发：Actions → Build APK → Run workflow。

## 本地编译（可选）

需要 Java 17 + Android SDK，命令行运行 `gradle assembleDebug`，产物在 `app/build/outputs/apk/debug/`。

## 安装到手机

1. 把 APK 传到手机（微信/QQ/数据线均可）。
2. 打开 APK，系统提示"未知来源"时选择允许。
3. 首次打开输入电脑地址，点连接。
4. 允许麦克风权限。
