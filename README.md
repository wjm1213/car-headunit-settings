# 车机设置 (Car Headunit Settings)

轻量级 Android 车机设置增强工具（纯原生 Android SDK 实现，零第三方依赖）。

## 主要功能

- **系统设置快捷入口**：应用管理、存储空间、系统设置、Wi-Fi、蓝牙
- **CarPlay 自动跳转**：支持开启进入主界面 2 秒无操作自动切换至丰云悦享（`com.gtmc.app.fengyunyx.b819`），任意触摸取消
- **桌面悬浮球**：
  - 长按 0.6 秒锁定 / 解锁拖动位置，自动记忆坐标
  - 支持 `100%` / `125%` / `150%` 三档缩放
  - 支持开启实时性能监控（CPU / 运存 / SoC 温度）
- **预装应用启停**：通过车机私有 Binder 服务（`pioneer.pfilesdoperator`）控制高德、腾讯导航、语音、爱趣听的启用与停用
- **开机自启**：可选车机开机完成（`BOOT_COMPLETED` / `QUICKBOOT_POWERON`）后自动拉起主界面
- **系统重启**：支持“快速重启（软重启 `ctl.restart zygote`）”与“完整重启（冷重启 `svc power reboot`）”二次确认弹窗
- **设置与诊断**：点击右上角版本号可查看服务通道状态或一键恢复默认配置

## 编译说明

使用 Android Studio 打开本工程即可编译，或直接运行构建脚本打包 APK。
成品 APK 位于 `app/build/outputs/apk/release/`。
