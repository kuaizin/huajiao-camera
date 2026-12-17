# 画胶相机（Huajiao Camera）

专为 **动画胶 / 走马灯唱片（Zoetrope Picture Disc）** 设计的 Android 拍摄工具。

把唱片放上唱机，打开画胶相机对准它，App 按走马灯节奏（30fps 锁相档，或 60fps 连续动画档）拍摄并录制，画面里的图案就会「活」起来，像一段循环动画。视频自动存进相册。

当前版本：**v2.3**（versionCode 36）· 包名 `com.kuaizi.zoetropecam` · minSdk 26 / targetSdk 36

## 主要功能

- **首页**：打开先看动画胶简介 + 「知名动画胶」两列封面墙（真实发行产品图），点封面看发行信息与官方拍摄提示。
- **底部三键导航**：左「首页」/ 中间红色「拍摄」/ 右「我的」。默认进首页，不主动开相机。
- **拍摄**：CameraX 1.6 实现。整圆 / 半圆 / 四分之一圆三种取景框（右侧纵向三个圆钮，长按看详细信息）——对应远中近三种距离；等效焦段与「手机该放多远」实时提示。30fps 锁相走马灯档 / 60fps 连续动画档可切。拍完直接回放，一键分享。
- **我的**：个人资料卡（可改昵称，只存本机）+ 设备信息 + 拍过的视频统计与缩略图网格，点缩略图回放。
- **隐私合规**：首启隐私政策弹窗，未同意不采集任何数据；权限单独申请、单独说明。
- **诊断与更新**：内置诊断日志（可回传开发者）与直连渠道自更新检查。

## 仓库结构

| 目录 | 内容 |
|---|---|
| `zoetrope-cam/` | Android 工程（Java + XML 布局 + CameraX） |
| `updater-site/` | 更新站静态页面源码：`index.html`、`privacy.html`、`permissions.html`、`version.json`（APK 经发布流程上传，不进仓库） |
| `diag-server/` | 诊断报告接收端（Node.js，无第三方依赖） |
| `docs/` | Google Play / 应用宝上架操作手册与商店文案 |

## 构建

环境要求：JDK 17、Android SDK（compileSdk 36）、Gradle 8.11.1（wrapper 自带）。

```bash
cd zoetrope-cam

# 三渠道 Debug 包：direct / play / myapp
./gradlew assembleDebug

# Play 上传用 AAB
./gradlew bundlePlayRelease
```

签名配置在 `zoetrope-cam/keystore.properties`（**不入库**，随仓库不附带），字段：

| 字段 | 用途 |
|---|---|
| `storeFile` / `storePassword` / `keyAlias` / `keyPassword` | `myapp` 渠道（应用宝）应用签名密钥 |
| `uploadStoreFile` / `uploadStorePassword` / `uploadKeyAlias` / `uploadKeyPassword` | `play` 渠道上传密钥 |

缺少该文件时：`direct` 走调试签名（与历史发布包一致，可原地覆盖升级），`play` 渠道无法签名。渠道签名脚本：`zoetrope-cam/tools/sign_channels.sh`。

## 更新分发

- `updater-site/version.json`：当前版本号、更新说明、历史版本清单；`index.html` 对应渲染下载页。
- `diag-server/server.js`：诊断报告接收端，支持本地 / 公网两种通道与开发者口令（口令相关文件不入库）。

## 声明

本项目代码公开用于交流与学习。应用内涉及的动画胶图片为唱片公司 / 零售商公开发行的产品实拍图，版权归原唱片公司所有。
