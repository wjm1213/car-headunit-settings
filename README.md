# 车机设置 (Car Headunit Settings)

轻量级先锋/丰田 Android 车机仪表盘控制与增强工具（纯原生 Android SDK 实现，零第三方依赖）。

## 主要功能 (v7.0)

- **原厂桌面三卡联动与极简 Logo 替换**（`HomeCardMod` + `wecarnavi-bridge/` + `wecarflow-bridge/`）：
  - **极简 Logo 替换**（`HomeCardMod`，`ASSET_VERSION="v3"`）：仅在 `assets/home_card_mod/` 内置 **4 张左上角 Logo `.9.png`**（默认与红色主题的 `Apple CarPlay` 与 `CarPlay 音乐`），**卡片底图、原厂动态圆环与唱片/切歌按钮全部保留原厂**，整包瘦身至约 **`187 KB`**。首次应用时读取本机 `/system/app/home/home.apk` 与 `home_theme_Red.apk` 本地动态打补丁并缓存至 `/data/local/tmp/carplay_card_mod/`，通过内存 `mount --bind` 生效，**不写 `/system`、不触发 `dm-verity`**，支持开机多波次自动应用、CarPlay 前台防覆盖守护（v6.9+）与一键卸载还原
  - **左侧 715×510 地图卡片桥接**（`wecarnavi-bridge/`，`com.tencent.wecarnavi`，`28 KB`）：实现原厂 `ThirdPartyService` 的 TAES `IServiceManagerService` + `IMapSurfaceService` Binder 协议（兼容 `com.tencent.wecar.navi.intentapi` 启动入口），**保留原厂高德地图 `com.autonavi.amapauto` 不动**。在原车【导航设置】选「腾讯地图」即可接管左侧 `715×510` 画面，支持在车机设置或卡片右下角热区实时切换 **智能自动 / CarPlay 小窗 / 大屏看板（大字时钟·日期·实时车速/TBT 导航·歌名歌词）**；采用 `EGL14+GLES20` 与 `OpenCamryPlay` `MediaCodec` 串行互斥切换，杜绝 Android 7.1 `BufferQueueProducer already connected` 冲突
  - **右下方丰云悦享动态仪表联动**（配合 `OpenCamryPlay 0.1.39+`）：左侧 2 行实时显示无线 CarPlay 连接阶段、通话状态/实时车速/已连设备名/热点就绪状态；右侧原厂动态圆环支持在车机设置「桌面卡片」中实时切换 4 档（**智能 / 时间·日期 / 日期·时间 / 车速**），无需重启桌面
  - **右上方爱趣听媒体桥接**（`wecarflow-bridge/`，`com.tencent.wecarflow`，仅 `16 KB`）：实现原厂 `FlowPlayControl` Messenger 协议，对接 `OpenCamryPlay` 实时显示歌名/播放状态并转发播放、暂停、切歌指令；停用程序列表对两个桥接包均提供防误停用提示

- **先锋原厂物理广播切源 + 401 音频焦点协同**（`PioneerRadioBridge`）：
  - 反射对接 `jp.pioneer.ceam.MediaManager.MediaController.getInstance()`，实时读取 `getCurSource(1)` 并调用 `change2Source(1, fmSourceId)` 直接切换底层硬件广播音源（无需跳离导航/地图画面，也支持勾选切广播后自动退回上一界面或同步打开收音机画面）
  - 切往广播前自动协同先锋 `401` 媒体通道（`CONTENT_TYPE_TAI_WECARFLOW_MEDIA`，`usage=17`），通过 `AudioManager` 4 参数隐藏接口 `requestAudioFocus(listener, AudioAttributes, gain, 0)` 与 `abandonAudioFocus(listener, AudioAttributes)` 清空并释放 `401` 媒体焦点
  - 内置广播音源采集与试切面板：支持播放电台时一键采集当前 `getCurSource(1)` 音源 ID、反射自动发现原厂音源常量及一键切回 `300` 媒体音源
- **深空双栏仪表盘 HMI 界面（全屏自适应 & 分屏兼容）**：
  - 顶栏实时时钟、控制通道与无障碍守护状态指示
  - **快捷入口**：**工程页面**（直达隐藏工程页 / 开发者选项 / 系统测试页）、**系统设置**、**应用/存储**（实时剩余容量）、**原生桌面**（支持多桌面启动器选择）
  - **互联与系统操作**：**进入 CarPlay**（丰云悦享翠绿主卡）、**原厂收音机**（自动匹配与长按重绑）、**重启车机**（软重启安卓框架 / 完整冷重启）
- **系统级无障碍开机自启 & 圆形悬浮监控球**：
  - 接入 `FloatAccessibilityService`（`TYPE_ACCESSIBILITY_OVERLAY`），通过底层通道自动静默写入系统无障碍配置与电池白名单；每次冷启动由 `system_server` 直接唤醒绑定，不受原厂拦截 `BOOT_COMPLETED` 广播影响，并在开机 `+1.2s / +4.5s / +9.5s` 多轮巡检确保置顶
  - **极简银环圆形三行性能监控球**（`CPU / RAM / 温度` 实时刷新），支持 `100% / 125% / 150%` 缩放、`100% / 80% / 60%` 透明度、锁定防误触、**应用内显示**开关，以及进入无返回键系统页自动展开 `◀ 返回 | ✕` 胶囊（优先走无障碍原生全局返回）
- **自启动任意应用 & 停用程序汇总**：
  - **自启动应用**：支持开机/熄火唤醒自动拉起本软件、直接进入 CarPlay，或点选绑定**任意车机应用**；同时保留进入主界面 `2s / 3s / 5s` 延时自动跳 CarPlay
  - **停用程序**：主界面直观汇总已停用预装项，弹窗一键启停高德、腾讯地图、叮当语音、爱趣听
- **调试通道 & 蓝牙/WiFi (2.4G·5G) & 实时日志**：
  - **无线 ADB (5555)** 与 **先锋有线 USB ADB**（兼容 `ci_hdrc / gpio34` 切换），均支持一键开关与 **`[✓] 自启`** 勾选
  - **车机热点**：一键开关车载 Wi-Fi 热点（长按直达系统热点名称与密码设置）
  - **蓝牙 / WiFi 连接**：自动识别 Wi-Fi `5G / 2.4G` 频段，支持直达设置页或右侧药丸开关一键启停
  - **底部实时运行日志面板**：完整记录冷启动自启、无障碍连接、ADB 切换与通道命令日志（支持持久化回看与一键清空）

## 编译与安装说明

使用 Android Studio 打开本工程即可编译，或直接运行构建脚本打包 APK（支持通过 `KEYSTORE_PATH` / `KEYSTORE_TYPE` / `KEYSTORE_PASS` / `KEY_ALIAS` / `KEY_PASS` 环境变量传入正式签名）：
- 主应用：`bash build_apk.sh`（输出至 `app/build/outputs/apk/release/车机设置v7.0.apk`）
- 左侧地图/看板桥接包：`bash wecarnavi-bridge/build_bridge_apk.sh`（输出至 `wecarnavi-bridge/wecarnavi-carplay-bridge.apk`）
- 媒体桥接包：`bash wecarflow-bridge/build_bridge_apk.sh`（输出至 `wecarflow-bridge/wecarflow-carplay-bridge.apk`）

### 上车启用三卡联动要点
1. 安装 `OpenCamryPlay 0.1.39+`、`wecarnavi-carplay-bridge.apk`、`wecarflow-carplay-bridge.apk`（可选，用于爱趣听实时歌名/切歌）和 `车机设置v7.0.apk`；若车机预装原厂腾讯地图导致签名冲突，需先替换/卸载原厂 `com.tencent.wecarnavi`（高德地图保持不动）。
2. 在原车 **【导航设置】→ 选择「腾讯地图」** 即可激活左侧 `715×510` 地图/看板桥接；切回 **「高德地图」** 随时恢复原厂高德。
3. 打开 **车机设置 v7.0 → 桌面卡片**，点 **立即应用替换** 即可仅替换左上角 Logo 并保留原厂底图与动态圆环，随后可实时切换丰云圆环 4 档内容与左侧地图 3 档模式。
