package com.tencent.mm;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.lang.reflect.Method;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;

/**
 * 通过车机私有 Binder 服务 (pioneer.pfilesdoperator) 提供：
 * - 预装应用的启用/停用控制
 * - 无障碍自启服务 (FloatAccessibilityService) + 悬浮窗 + 后台电池白名单自动静默配置
 * - 无线 ADB (5555) 与先锋有线 USB ADB (含 ci_hdrc / gpio34 检测) 状态查询与开关
 * - 车机 Wi-Fi 热点、Wi-Fi (2.4G/5G 频段识别)、蓝牙快捷开关与工程页强拉起
 */
public final class AppControl {
    private static final String SERVICE = "pioneer.pfilesdoperator";
    private static final int TRANSACT_EXEC = 14;

    public static final int STATE_ENABLED = 0;
    public static final int STATE_DISABLED = 1;
    public static final int STATE_MISSING = 2;

    private static volatile boolean channelVerified;

    private AppControl() {
    }

    @SuppressLint("PrivateApi")
    private static IBinder getServiceBinder() {
        try {
            return (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("checkService", String.class)
                    .invoke(null, SERVICE);
        } catch (Throwable unused) {
            return null;
        }
    }

    public static boolean servicePresent() {
        return getServiceBinder() != null;
    }

    public static boolean exec(String cmd) {
        if (cmd == null || cmd.indexOf('\0') >= 0) {
            return false;
        }
        IBinder binder = getServiceBinder();
        if (binder == null) {
            return false;
        }
        byte[] cmdBytes = (cmd + "\0").getBytes(StandardCharsets.UTF_8);
        if (cmdBytes.length > 4096) {
            return false;
        }
        int alignedSize = ((cmdBytes.length + 3) & ~3) + 12;
        ByteBuffer buffer = ByteBuffer.allocate(alignedSize).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(Process.myPid())
                .putInt(cmdBytes.length)
                .putInt(0)
                .put(cmdBytes);

        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.unmarshall(buffer.array(), 0, alignedSize);
            data.setDataPosition(0);
            if (binder.transact(TRANSACT_EXEC, data, reply, 0) && reply.dataSize() == 4) {
                reply.setDataPosition(0);
                return reply.readInt() == 0;
            }
        } catch (Throwable unused) {
        } finally {
            data.recycle();
            reply.recycle();
        }
        return false;
    }

    public static boolean channelReady() {
        if (channelVerified) {
            return true;
        }
        if (servicePresent() && exec("true")) {
            channelVerified = true;
            return true;
        }
        return false;
    }

    public static boolean isAccessibilityEnabled(Context context) {
        if (FloatAccessibilityService.isRunning()) {
            return true;
        }
        if (context == null) {
            return false;
        }
        try {
            String enabled = Settings.Secure.getString(
                    context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled == null) {
                return false;
            }
            String full = context.getPackageName() + "/" + FloatAccessibilityService.class.getName();
            String shortName = context.getPackageName() + "/.FloatAccessibilityService";
            return enabled.contains(full) || enabled.contains(shortName);
        } catch (Throwable unused) {
            return false;
        }
    }

    /**
     * 一键通过 root 通道补齐悬浮窗权限、后台运行白名单、开机广播权限及系统无障碍服务绑定。
     * 请在后台线程调用。
     */
    public static boolean ensureSystemPrivileges(Context context, boolean enableA11y) {
        if (context == null) {
            return false;
        }
        Context appCtx = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        if (!channelReady()) {
            return FloatBubble.hasPermission();
        }
        String pkg = appCtx.getPackageName();
        StringBuilder cmd = new StringBuilder();
        cmd.append("appops set ").append(pkg).append(" SYSTEM_ALERT_WINDOW allow; ");
        cmd.append("appops set ").append(pkg).append(" RUN_IN_BACKGROUND allow 2>/dev/null; ");
        cmd.append("appops set ").append(pkg).append(" RUN_ANY_IN_BACKGROUND allow 2>/dev/null; ");
        cmd.append("appops set ").append(pkg).append(" BOOT_COMPLETED allow 2>/dev/null; ");
        cmd.append("dumpsys deviceidle whitelist +").append(pkg).append(" >/dev/null 2>&1; ");

        if (enableA11y) {
            String comp = pkg + "/" + FloatAccessibilityService.class.getName();
            String shortComp = pkg + "/.FloatAccessibilityService";
            String current = "";
            try {
                String raw = Settings.Secure.getString(
                        appCtx.getContentResolver(),
                        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
                if (raw != null) {
                    current = raw.trim();
                }
            } catch (Throwable unused) {
            }
            String merged;
            if (current.isEmpty() || "null".equalsIgnoreCase(current)) {
                merged = comp;
            } else if (current.contains(comp) || current.contains(shortComp)) {
                merged = current;
            } else {
                merged = current + ":" + comp;
            }
            if (!FloatAccessibilityService.isRunning()) {
                cmd.append("settings put secure accessibility_enabled 0; ");
            }
            cmd.append("settings put secure enabled_accessibility_services \"").append(merged).append("\"; ");
            cmd.append("settings put secure accessibility_enabled 1");
        }

        boolean ok = exec(cmd.toString());
        for (int i = 0; i < 6; i++) {
            if (FloatBubble.hasPermission() && (!enableA11y || FloatAccessibilityService.isRunning())) {
                break;
            }
            try {
                Thread.sleep(100L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (ok) {
            AppLog.i(appCtx, "privilege: 权限与无障碍自启守护已同步 (a11y="
                    + isAccessibilityEnabled(appCtx)
                    + ", running=" + FloatAccessibilityService.isRunning()
                    + ", overlay=" + FloatBubble.hasPermission() + ")");
        }
        return FloatBubble.hasPermission() || isAccessibilityEnabled(appCtx);
    }

    public static boolean grantOverlayPermission(Context context) {
        if (context == null) {
            return false;
        }
        if ((Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(context))
                && (!UiPrefs.needBackgroundDaemon(context) || isAccessibilityEnabled(context))) {
            return true;
        }
        ensureSystemPrivileges(context, UiPrefs.needBackgroundDaemon(context));
        try {
            return Build.VERSION.SDK_INT < 23
                    || Settings.canDrawOverlays(context)
                    || FloatAccessibilityService.isRunning();
        } catch (Throwable unused) {
            return FloatAccessibilityService.isRunning();
        }
    }

    /**
     * 执行开机/唤醒目标拉起：
     * - 若用户指定了第三方「自启动应用」（如 CarPlay 丰云悦享 / 高德 / 嘟嘟桌面），直接拉起该应用；
     * - 否则拉起本软件 MainActivity。
     */
    public static void executeAutostartTarget(Context context) {
        if (context == null) {
            return;
        }
        Context appCtx = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        ensureSystemPrivileges(appCtx, true);

        String targetPkg = UiPrefs.getAutostartPkg(appCtx);
        String targetCls = UiPrefs.getAutostartCls(appCtx);
        String targetLabel = UiPrefs.getAutostartLabel(appCtx);
        if (!targetPkg.isEmpty() && !targetPkg.equals(appCtx.getPackageName())) {
            boolean ok = launchPackageOrComponent(appCtx, targetPkg, targetCls);
            AppLog.i(appCtx, "autostart: 拉起自启动应用 ["
                    + (targetLabel.isEmpty() ? targetPkg : targetLabel) + "] -> " + (ok ? "OK" : "FAIL"));
            if (ok) {
                MainActivity.bootLaunchSatisfied = true;
                return;
            }
        }
        forceLaunchMain(appCtx);
    }

    public static boolean launchPackageOrComponent(Context context, String pkg, String cls) {
        if (context == null || pkg == null || pkg.isEmpty()) {
            return false;
        }
        if (channelReady()) {
            if (cls != null && !cls.isEmpty()) {
                if (exec("am start -n " + pkg + "/" + cls + " -f 0x10020000")) {
                    return true;
                }
            }
            try {
                Intent li = context.getPackageManager().getLaunchIntentForPackage(pkg);
                if (li != null && li.getComponent() != null) {
                    String comp = li.getComponent().flattenToShortString();
                    if (exec("am start -n " + comp + " -f 0x10020000")) {
                        return true;
                    }
                }
            } catch (Throwable unused) {
            }
        }
        if (cls != null && !cls.isEmpty()) {
            try {
                Intent intent = new Intent(Intent.ACTION_MAIN);
                intent.setComponent(new ComponentName(pkg, cls));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                context.startActivity(intent);
                return true;
            } catch (Throwable unused) {
            }
        }
        try {
            Intent launch = context.getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                context.startActivity(launch);
                return true;
            }
        } catch (Throwable unused) {
        }
        return false;
    }

    public static void forceLaunchMain(Context context) {
        if (context == null) {
            return;
        }
        Context appCtx = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        ensureSystemPrivileges(appCtx, true);
        String pkg = appCtx.getPackageName();
        boolean amDispatched = false;
        if (channelReady()) {
            amDispatched = exec("am start -n " + pkg + "/" + MainActivity.class.getName()
                    + " --ez from_boot true -f 0x10020000");
        }
        if (amDispatched) {
            for (int i = 0; i < 6; i++) {
                if (FloatBubble.mainActivityResumed || MainActivity.bootLaunchSatisfied) {
                    AppLog.i(appCtx, "autostart: am start 拉起主界面成功");
                    return;
                }
                try {
                    Thread.sleep(60L);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            if (FloatBubble.mainActivityResumed || MainActivity.bootLaunchSatisfied) {
                return;
            }
        }
        try {
            Intent launch = new Intent(appCtx, MainActivity.class);
            launch.putExtra("from_boot", true);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            appCtx.startActivity(launch);
            AppLog.i(appCtx, "autostart: startActivity 拉起主界面已派发");
        } catch (Throwable th) {
            AppLog.i(appCtx, "autostart: 拉起失败 " + th.getClass().getSimpleName());
        }
    }

    @SuppressLint("PrivateApi")
    public static String getSysProp(String key) {
        try {
            Object v = Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class)
                    .invoke(null, key);
            return v != null ? v.toString().trim() : "";
        } catch (Throwable unused) {
            return "";
        }
    }

    private static String readFirstLine(String path) {
        try {
            File f = new File(path);
            if (!f.exists()) {
                return "";
            }
            try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                String line = br.readLine();
                return line != null ? line.trim() : "";
            }
        } catch (Throwable unused) {
            return "";
        }
    }

    // ==================== 无线 ADB (5555) ====================

    public static boolean isWirelessAdbEnabled() {
        String port = getSysProp("service.adb.tcp.port");
        if (port.isEmpty()) {
            port = getSysProp("persist.adb.tcp.port");
        }
        try {
            return Integer.parseInt(port) > 0;
        } catch (Throwable unused) {
            return false;
        }
    }

    public static boolean setWirelessAdbEnabled(Context context, boolean enable) {
        if (!channelReady()) {
            return false;
        }
        String cmd = enable
                ? "setprop service.adb.tcp.port 5555 && stop adbd && start adbd"
                : "setprop service.adb.tcp.port -1 && stop adbd && start adbd";
        exec(cmd);
        for (int i = 0; i < 8; i++) {
            if (isWirelessAdbEnabled() == enable) {
                break;
            }
            try {
                Thread.sleep(100L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        boolean ok = (isWirelessAdbEnabled() == enable);
        String ip = getDeviceIpv4(context);
        AppLog.i(context, "wireless_adb: " + (enable ? "开启 5555" : "关闭")
                + " -> " + (ok ? "OK" : "FAIL") + (ip != null ? (" (" + ip + ":5555)") : ""));
        return ok;
    }

    public static boolean setWirelessAdbEnabled(boolean enable) {
        return setWirelessAdbEnabled(FloatBubble.app, enable);
    }

    // ==================== 有线 USB ADB (兼容先锋 ci_hdrc / gpio34) ====================

    public static boolean isUsbAdbEnabled() {
        String state = getSysProp("sys.usb.state");
        String cfg = getSysProp("sys.usb.config");
        String gpio34 = readFirstLine("/sys/class/gpio/gpio34/value");
        boolean usbAdb = state.contains("adb") || cfg.contains("adb");
        if (new File("/sys/class/gpio/gpio34/value").exists()) {
            return usbAdb && "1".equals(gpio34);
        }
        return usbAdb && "running".equalsIgnoreCase(getSysProp("init.svc.adbd"));
    }

    public static String getUsbStatusDetail() {
        String gpio34 = readFirstLine("/sys/class/gpio/gpio34/value");
        String usbState = readFirstLine("/sys/class/android_usb/android0/state");
        if (usbState.isEmpty()) {
            usbState = readFirstLine("/sys/class/udc/ci_hdrc.0/state");
        }
        String sysState = getSysProp("sys.usb.state");
        StringBuilder sb = new StringBuilder();
        if ("CONFIGURED".equalsIgnoreCase(usbState) || "configured".equalsIgnoreCase(usbState)) {
            sb.append("当前USB已连接");
        } else if (!usbState.isEmpty()) {
            sb.append("USB: ").append(usbState.toLowerCase());
        } else if (!sysState.isEmpty()) {
            sb.append("模式: ").append(sysState);
        } else {
            sb.append("USB 待命");
        }
        if (!gpio34.isEmpty()) {
            sb.append(" · gpio34=").append(gpio34);
        }
        return sb.toString();
    }

    public static boolean setUsbAdbEnabled(Context context, boolean enable) {
        if (!channelReady()) {
            return false;
        }
        boolean hasGpio34 = new File("/sys/class/gpio/gpio34/value").exists();
        String beforeGpio = hasGpio34 ? readFirstLine("/sys/class/gpio/gpio34/value") : "-";
        String beforeState = getSysProp("sys.usb.state");
        AppLog.i(context, "usb_adb: before gpio34=" + beforeGpio + " state=" + beforeState);

        StringBuilder cmd = new StringBuilder();
        if (enable) {
            if (hasGpio34) {
                cmd.append("echo 1 > /sys/class/gpio/gpio34/value 2>/dev/null; ");
            }
            cmd.append("setprop sys.usb.config adb; setprop sys.usb.state adb; start adbd");
        } else {
            if (hasGpio34) {
                cmd.append("echo 0 > /sys/class/gpio/gpio34/value 2>/dev/null; ");
            }
            if (!isWirelessAdbEnabled()) {
                cmd.append("setprop sys.usb.config none; stop adbd");
            } else {
                cmd.append("setprop sys.usb.config none");
            }
        }
        exec(cmd.toString());
        try {
            Thread.sleep(350L);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        String afterGpio = hasGpio34 ? readFirstLine("/sys/class/gpio/gpio34/value") : "-";
        String afterState = getSysProp("sys.usb.state");
        boolean ok = (isUsbAdbEnabled() == enable);
        AppLog.i(context, "usb_adb: after gpio34=" + afterGpio + " state=" + afterState
                + " -> " + (ok ? "OK" : "DONE"));
        return ok;
    }

    // ==================== 车机热点 (Wi-Fi Tethering) ====================

    public static boolean isHotspotEnabled(Context context) {
        if (context == null) {
            return false;
        }
        try {
            WifiManager wm = (WifiManager) context.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                Method m = wm.getClass().getDeclaredMethod("getWifiApState");
                m.setAccessible(true);
                int state = (Integer) m.invoke(wm);
                // WIFI_AP_STATE_ENABLED = 13 (部分旧平台为 3)
                return state == 13 || state == 3;
            }
        } catch (Throwable unused) {
        }
        return false;
    }

    public static String getHotspotBandAndSsid(Context context) {
        if (context == null) {
            return "2.4G/5G";
        }
        try {
            WifiManager wm = (WifiManager) context.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                Method m = wm.getClass().getDeclaredMethod("getWifiApConfiguration");
                m.setAccessible(true);
                WifiConfiguration cfg = (WifiConfiguration) m.invoke(wm);
                if (cfg != null) {
                    String band = "2.4G";
                    try {
                        int apBand = cfg.getClass().getField("apBand").getInt(cfg);
                        if (apBand == 1) {
                            band = "5G";
                        } else if (apBand > 1) {
                            band = "双频";
                        }
                    } catch (Throwable ignored) {
                    }
                    if (cfg.SSID != null && !cfg.SSID.isEmpty()) {
                        return band + " · " + cfg.SSID;
                    }
                    return band;
                }
            }
        } catch (Throwable unused) {
        }
        return "2.4G";
    }

    public static boolean setHotspotEnabled(Context context, boolean enable) {
        if (context == null) {
            return false;
        }
        Context appCtx = context.getApplicationContext();
        // 1. 优先尝试 Android 8~11 shell connectivity 命令
        if (channelReady()) {
            String cmd = enable
                    ? "cmd connectivity start-tethering wifi 2>/dev/null || svc wifi disable"
                    : "cmd connectivity stop-tethering wifi 2>/dev/null";
            exec(cmd);
        }
        // 2. 反射兜底 WifiManager.setWifiApEnabled
        if (isHotspotEnabled(appCtx) != enable) {
            try {
                WifiManager wm = (WifiManager) appCtx.getSystemService(Context.WIFI_SERVICE);
                if (wm != null) {
                    if (enable && wm.isWifiEnabled()) {
                        wm.setWifiEnabled(false);
                    }
                    Method m = wm.getClass().getMethod("setWifiApEnabled", WifiConfiguration.class, boolean.class);
                    m.invoke(wm, null, enable);
                }
            } catch (Throwable unused) {
            }
        }
        for (int i = 0; i < 10; i++) {
            if (isHotspotEnabled(appCtx) == enable) {
                break;
            }
            try {
                Thread.sleep(150L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        boolean ok = (isHotspotEnabled(appCtx) == enable);
        AppLog.i(appCtx, "hotspot: " + (enable ? "开启车机热点" : "关闭车机热点") + " -> " + (ok ? "OK" : "需在系统热点页操作"));
        return ok;
    }

    // ==================== Wi-Fi (含 5G/2.4G 频段) & 蓝牙控制 ====================

    public static boolean isWifiEnabled(Context context) {
        try {
            WifiManager wm = (WifiManager) context.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            return wm != null && wm.isWifiEnabled();
        } catch (Throwable unused) {
            return false;
        }
    }

    public static boolean setWifiEnabled(Context context, boolean enable) {
        if (context == null) {
            return false;
        }
        Context appCtx = context.getApplicationContext();
        try {
            WifiManager wm = (WifiManager) appCtx.getSystemService(Context.WIFI_SERVICE);
            if (wm != null && wm.setWifiEnabled(enable)) {
                AppLog.i(appCtx, "wifi: " + (enable ? "已开启" : "已关闭"));
                return true;
            }
        } catch (Throwable unused) {
        }
        if (channelReady()) {
            boolean ok = exec(enable ? "svc wifi enable" : "svc wifi disable");
            AppLog.i(appCtx, "wifi(svc): " + (enable ? "enable" : "disable") + " -> " + (ok ? "OK" : "FAIL"));
            return ok;
        }
        return false;
    }

    public static String getWifiDetailSummary(Context context) {
        try {
            WifiManager wm = (WifiManager) context.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            if (wm != null && !wm.isWifiEnabled()) {
                return "WiFi 未开启";
            }
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo wifiNet = cm != null ? cm.getNetworkInfo(ConnectivityManager.TYPE_WIFI) : null;
            if (wifiNet != null && wifiNet.isConnected() && wm != null) {
                WifiInfo info = wm.getConnectionInfo();
                if (info != null) {
                    String ssid = info.getSSID();
                    if (ssid != null && !ssid.isEmpty() && !"<unknown ssid>".equalsIgnoreCase(ssid)) {
                        if (ssid.startsWith("\"") && ssid.endsWith("\"") && ssid.length() > 2) {
                            ssid = ssid.substring(1, ssid.length() - 1);
                        }
                    } else {
                        ssid = "无线网络";
                    }
                    String band = "";
                    if (Build.VERSION.SDK_INT >= 21) {
                        int freq = info.getFrequency();
                        if (freq >= 4900) {
                            band = " 5G";
                        } else if (freq >= 2400) {
                            band = " 2.4G";
                        }
                    }
                    return "已连接: " + ssid + band;
                }
                return "无线已连接";
            }
            return "已开启 · 未连接热点";
        } catch (Throwable unused) {
            return "无线连接";
        }
    }

    public static boolean isBluetoothEnabled() {
        try {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            return adapter != null && adapter.isEnabled();
        } catch (Throwable unused) {
            return false;
        }
    }

    public static boolean setBluetoothEnabled(Context context, boolean enable) {
        try {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter != null) {
                boolean ok = enable ? adapter.enable() : adapter.disable();
                if (ok) {
                    AppLog.i(context, "bluetooth: " + (enable ? "已请求开启" : "已请求关闭"));
                    return true;
                }
            }
        } catch (Throwable unused) {
        }
        if (channelReady()) {
            boolean ok = exec(enable ? "svc bluetooth enable" : "svc bluetooth disable");
            AppLog.i(context, "bluetooth(svc): " + (enable ? "enable" : "disable") + " -> " + (ok ? "OK" : "FAIL"));
            return ok;
        }
        return false;
    }

    public static String getHardwareConfigSummary(Context context) {
        String ip = getDeviceIpv4(context);
        String board = getSysProp("ro.board.platform");
        if (board.isEmpty()) {
            board = Build.HARDWARE;
        }
        String usb = getSysProp("sys.usb.state");
        if (usb.isEmpty()) {
            usb = "host";
        }
        boolean bt = isBluetoothEnabled();
        long upMin = SystemClock.elapsedRealtime() / 60000L;
        return "平台:" + board
                + " | Android " + Build.VERSION.RELEASE
                + " | IP:" + (ip != null ? ip : "无")
                + " | USB:" + usb
                + " | bt:" + bt
                + " | 运行:" + upMin + "m";
    }

    public static String getDeviceIpv4(Context context) {
        if (context != null) {
            try {
                WifiManager wm = (WifiManager) context.getApplicationContext()
                        .getSystemService(Context.WIFI_SERVICE);
                if (wm != null) {
                    WifiInfo info = wm.getConnectionInfo();
                    int ip = info != null ? info.getIpAddress() : 0;
                    if (ip != 0) {
                        return (ip & 0xFF) + "."
                                + ((ip >> 8) & 0xFF) + "."
                                + ((ip >> 16) & 0xFF) + "."
                                + ((ip >> 24) & 0xFF);
                    }
                }
            } catch (Throwable unused) {
            }
        }
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface nif = interfaces.nextElement();
                if (!nif.isUp() || nif.isLoopback()) {
                    continue;
                }
                Enumeration<InetAddress> addrs = nif.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (!addr.isLoopbackAddress() && addr instanceof Inet4Address) {
                        String host = addr.getHostAddress();
                        if (host != null && !host.isEmpty()) {
                            return host;
                        }
                    }
                }
            }
        } catch (Throwable unused) {
        }
        return null;
    }

    // ==================== 预装应用启停 ====================

    public static int state(Context context, String pkg) {
        if (context == null || pkg == null) {
            return STATE_MISSING;
        }
        try {
            PackageManager pm = context.getPackageManager();
            int setting = pm.getApplicationEnabledSetting(pkg);
            if (setting == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    || setting == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
                    || setting == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED) {
                return STATE_DISABLED;
            }
            return pm.getApplicationInfo(pkg, 0).enabled ? STATE_ENABLED : STATE_DISABLED;
        } catch (Throwable unused) {
            return STATE_MISSING;
        }
    }

    public static boolean setEnabled(Context context, String pkg, boolean enable) {
        if (!channelReady()) {
            return false;
        }
        String cmd = (enable ? "pm enable --user 0 " : "pm disable-user --user 0 ") + pkg;
        exec(cmd);

        int expectedState = enable ? STATE_ENABLED : STATE_DISABLED;
        for (int i = 0; i < 12; i++) {
            int current = state(context, pkg);
            if (current == expectedState) {
                AppLog.i(context, "pm: " + (enable ? "启用 " : "停用 ") + pkg + " -> OK");
                return true;
            }
            if (current == STATE_MISSING) {
                return false;
            }
            try {
                Thread.sleep(120L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        boolean ok = state(context, pkg) == expectedState;
        AppLog.i(context, "pm: " + (enable ? "启用 " : "停用 ") + pkg + " -> " + (ok ? "OK" : "FAIL"));
        return ok;
    }
}
