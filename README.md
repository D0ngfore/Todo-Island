# 待办岛 GitHub 版

待办岛是一款安卓本地待办工具，支持日待办、周待办、桌面小组件和可选的手机日历同步。最低支持 Android 8.0。

## 下载与安装

从 [Releases](https://github.com/D0ngfore/Todo-Island/releases/latest) 下载 APK。可用 [SHA256SUMS.txt](SHA256SUMS.txt) 核验下载文件。官方 GitHub 版 APK 的证书主题为 `CN=Zhao`，应用包名为 `com.todoisland.mobile.github`。

GitHub 版可与商店版并装，两者各自保存本机数据。需要迁移待办时，可在原版「设置 → 本地待办备份」导出，再在 GitHub 版导入。导出文件含待办正文，请在自己的设备上处理。

## 从源码构建

本仓库的 `src/main` 包含 v1.3.20 GitHub 版的 Java 源码和 Android 资源。构建需要 Bash、JDK 17 或更新版本、Android SDK Platform 35、Build Tools 35.0.0 和 `zip`。

设置 `JAVA_HOME` 和 `ANDROID_SDK_ROOT`。使用自己的签名密钥，并设置 `SIGNING_KEYSTORE`、`SIGNING_KEY_ALIAS` 和 `SIGNING_STORE_PASSWORD`。在仓库根目录运行：

```bash
bash build.sh
```

成品位于 `build/TodoIsland-Android.apk`。官方签名版可从 Releases 下载。

## 使用许可

允许个人免费用于非商业目的。二次开发版只可免费作非商业分发，具体条件见 [使用许可](LICENSE.txt)。随应用提供的第三方字体按各自的 [字体许可](third-party-licenses) 分发。

应用内可从「设置 → 隐私与数据」查看隐私政策和使用许可。
