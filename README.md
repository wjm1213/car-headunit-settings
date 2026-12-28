# 车机设置 (Car Headunit Settings)

轻量级先锋/丰田 Android 车机仪表盘控制与增强工具（纯原生 Android SDK 实现，零第三方依赖）。

## 主要功能 (v6.7)

- **原厂桌面双卡片安全替换 + WeCarFlow 媒体桥接**（`HomeCardMod` + `wecarflow-bridge/`）：
  - 仅在 `assets/home_card_mod/` 内置 20 张轻量 PNG / `.9.png` 替换切图（覆盖默认与红色主题的常规版 / 813B 版），首次应用时读取本机 `/system/app/home/home.apk` 与 `home_theme_Red.apk` 本地动态打补丁并缓存至 `/data/local/tmp/carplay_card_mod/`，通过内存 `mount --bind` 生效，**不写 `/system`、不触发 `dm-verity`**，支持开机自动应用与一键卸载还原
  - **下方丰云悦享卡片 → Apple CarPlay** 入口卡片（隐藏空白驾驶评分圆环）；**上方爱趣听卡片 → CarPlay 音乐**（保留原厂唱片与上/下一曲、播放键）
  - 配套轻量化 `wecarflow-bridge/` 子工程（`com.tencent.wecarflow`，仅 `16 KB`），实现原厂 `FlowPlayControl` Messenger 协议，对接 `OpenCamryPlay` 实时显示歌名/播放状态并转发播放、暂停、切歌指令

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

## 编译说明

使用 Android Studio 打开本工程即可编译，或直接运行构建脚本打包 APK（支持通过 `KEYSTORE_PATH` / `KEYSTORE_TYPE` / `KEYSTORE_PASS` / `KEY_ALIAS` / `KEY_PASS` 环境变量传入正式签名）：
- 主应用：`bash build_apk.sh`（输出至 `app/build/outputs/apk/release/`）
- 媒体桥接包：`bash wecarflow-bridge/build_bridge_apk.sh`（输出至 `wecarflow-bridge/wecarflow-carplay-bridge.apk`）
