# 落月浏览器 (Luoyue Browser)

轻量级 Android 浏览器，基于 **Kotlin + Jetpack Compose + Android WebView (`androidx.webkit`)** 构建。

## 主要特性

- **灵动工具栏与底栏切换**：支持收起态胶囊、展开态完整操作栏与自定义位置/微调，支持浅色、深色与液态玻璃外观及自定义壁纸。
- **网页翻译**：支持免费引擎与自定义 API，文本节点级原地替换（保留网页原文字色与图标），提供多种译文标识样式与自定义标识颜色、自动续译、按站点译文缓存（无痕模式不读写），并在灵动工具栏内置浅色进度提示。
- **用户脚本**：支持 GreasyFork / 本地脚本安装、按脚本独立管理跨域域名授权。
- **隐私与浏览体验**：无痕模式隔离、主机名跟踪拦截统计、书签/历史/下载/页内查找、电脑模式与桌面 UA。

## 构建说明

- `minSdk`: 26 (Android 8.0+)
- `compileSdk` / `targetSdk`: 37

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
```
