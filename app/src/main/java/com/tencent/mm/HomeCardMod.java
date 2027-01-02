package com.tencent.mm;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * 21 款凯美瑞先锋原厂桌面（home.apk / home_theme_Red.apk）双卡片安全替换模块：
 * - 仅在 app assets 内置轻量 PNG / .9.png 替换切图（保持原厂 resources.arsc 与 npOl/npTc 拉伸块）；
 * - 首次开启时读取本机 /system/app/home/*.apk 本地动态打补丁并缓存至 /data/local/tmp/carplay_card_mod/；
 * - 通过 mount --bind 在内存挂载生效，绝不修改 /system 分区，不触发 dm-verity，重启即自动还原；
 * - 同步检测 com.tencent.wecarflow 媒体桥接包（CarPlay 音乐卡片实时歌名/切歌）安装状态。
 */
public final class HomeCardMod {
    public static final String SYS_HOME_APK = "/system/app/home/home.apk";
    public static final String SYS_RED_APK = "/system/app/home_theme_Red/home_theme_Red.apk";
    public static final String MOD_DIR = "/data/local/tmp/carplay_card_mod";
    public static final String MOD_HOME_APK = MOD_DIR + "/home_carplay.apk";
    public static final String MOD_RED_APK = MOD_DIR + "/home_theme_Red_carplay.apk";
    public static final String META_FILE = MOD_DIR + "/cache.meta";
    public static final String ASSET_VERSION = "v3";
    public static final String WECARFLOW_PKG = "com.tencent.wecarflow";
    public static final String WECARNAVI_PKG = "com.tencent.wecarnavi";
    public static final String CARPLAY_PKG = "com.gtmc.app.fengyunyx.b819";
    private static final String CARPLAY_MAIN_CLS = "com.gtmc.app.fengyunyx.b819.MyActivity";
    private static final String CARPLAY_STREAMING_FLAG =
            "/data/user/0/" + CARPLAY_PKG + "/files/run/streaming.flag";

    public static final int BRIDGE_NOT_INSTALLED = 0;
    public static final int BRIDGE_OEM_INSTALLED = 1;
    public static final int BRIDGE_OEM_DISABLED = 2;
    public static final int BRIDGE_READY = 3;
    public static final int BRIDGE_DISABLED = 4;

    private static final String HOME_PKG = "jp.pioneer.ceam.home";
    private static final String ASSETS_BASE = "home_card_mod/";

    private HomeCardMod() {
    }

    public static boolean isMounted() {
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/mounts"))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.contains(" " + SYS_HOME_APK + " ")
                        || line.contains(" " + SYS_RED_APK + " ")) {
                    return true;
                }
            }
        } catch (Throwable unused) {
        }
        return false;
    }

    public static boolean isFullyMounted() {
        boolean homeOk = isPathMounted(SYS_HOME_APK);
        if (!homeOk) {
            return false;
        }
        File sysRed = new File(SYS_RED_APK);
        return !sysRed.exists() || isPathMounted(SYS_RED_APK);
    }

    private static File resolveSafeCacheDir(Context appCtx) {
        if (Build.VERSION.SDK_INT >= 24) {
            try {
                Context dpCtx = appCtx.createDeviceProtectedStorageContext();
                if (dpCtx != null) {
                    File dpCache = dpCtx.getCacheDir();
                    if (dpCache != null) {
                        return dpCache;
                    }
                }
            } catch (Throwable unused) {
            }
        }
        return appCtx.getCacheDir();
    }

    public static boolean isPathMounted(String path) {
        if (path == null || path.isEmpty()) {
            return false;
        }
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/mounts"))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.contains(" " + path + " ")) {
                    return true;
                }
            }
        } catch (Throwable unused) {
        }
        return false;
    }

    public static int getBridgeStatus(Context context) {
        if (context == null) {
            return BRIDGE_NOT_INSTALLED;
        }
        try {
            PackageManager pm = context.getPackageManager();
            PackageInfo pi = pm.getPackageInfo(WECARFLOW_PKG, 0);
            if (pi == null) {
                return BRIDGE_NOT_INSTALLED;
            }
            boolean isBridge = (pi.versionName != null && pi.versionName.contains("carplay-bridge"))
                    || pi.versionCode >= 22101790;
            int st = AppControl.state(context, WECARFLOW_PKG);
            if (st == AppControl.STATE_MISSING) {
                return BRIDGE_NOT_INSTALLED;
            }
            if (isBridge) {
                return st == AppControl.STATE_ENABLED ? BRIDGE_READY : BRIDGE_DISABLED;
            }
            return st == AppControl.STATE_ENABLED ? BRIDGE_OEM_INSTALLED : BRIDGE_OEM_DISABLED;
        } catch (Throwable unused) {
            return BRIDGE_NOT_INSTALLED;
        }
    }

    public static String getBridgeStatusLabel(int status) {
        switch (status) {
            case BRIDGE_READY:
                return "CarPlay 媒体桥接已就绪";
            case BRIDGE_DISABLED:
                return "桥接已停用 (请在停用程序里开启)";
            case BRIDGE_OEM_INSTALLED:
                return "当前为原厂爱趣听 (未换桥接包)";
            case BRIDGE_OEM_DISABLED:
                return "原厂爱趣听已停用 (未装桥接包)";
            default:
                return "未安装桥接包";
        }
    }

    public static int getMapBridgeStatus(Context context) {
        if (context == null) {
            return BRIDGE_NOT_INSTALLED;
        }
        try {
            PackageManager pm = context.getPackageManager();
            PackageInfo pi = pm.getPackageInfo(WECARNAVI_PKG, 0);
            if (pi == null) {
                return BRIDGE_NOT_INSTALLED;
            }
            boolean isBridge = (pi.versionName != null && pi.versionName.contains("carplay-map-bridge"))
                    || pi.versionCode >= 22101790;
            int st = AppControl.state(context, WECARNAVI_PKG);
            if (st == AppControl.STATE_MISSING) {
                return BRIDGE_NOT_INSTALLED;
            }
            if (isBridge) {
                return st == AppControl.STATE_ENABLED ? BRIDGE_READY : BRIDGE_DISABLED;
            }
            return st == AppControl.STATE_ENABLED ? BRIDGE_OEM_INSTALLED : BRIDGE_OEM_DISABLED;
        } catch (Throwable unused) {
            return BRIDGE_NOT_INSTALLED;
        }
    }

    public static String getMapBridgeStatusLabel(int status) {
        switch (status) {
            case BRIDGE_READY:
                return "地图桥接已就绪";
            case BRIDGE_DISABLED:
                return "地图桥接已停用 (请在停用程序里开启)";
            case BRIDGE_OEM_INSTALLED:
                return "当前为原厂腾讯地图 (未换桥接包)";
            case BRIDGE_OEM_DISABLED:
                return "原厂腾讯地图已停用 (未装桥接包)";
            default:
                return "未安装地图桥接包";
        }
    }

    public static synchronized boolean apply(Context context,
                                             boolean enableFengyun,
                                             boolean enableIqt,
                                             boolean restartHome) {
        return apply(context, enableFengyun, enableIqt, restartHome, false);
    }

    public static synchronized boolean apply(Context context,
                                             boolean enableFengyun,
                                             boolean enableIqt,
                                             boolean restartHome,
                                             boolean watchCarPlayForeground) {
        if (context == null) {
            return false;
        }
        Context appCtx = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        if (!enableFengyun && !enableIqt) {
            return revert(appCtx, restartHome);
        }
        if (!AppControl.channelReady()) {
            AppLog.i(appCtx, "home_card: 控制通道未就绪，无法应用桌面卡片替换");
            return false;
        }

        File sysHome = new File(SYS_HOME_APK);
        File sysRed = new File(SYS_RED_APK);
        if (!sysHome.exists()) {
            AppLog.i(appCtx, "home_card: 未找到原厂桌面包 " + SYS_HOME_APK);
            return false;
        }

        boolean homeMountedNow = isPathMounted(SYS_HOME_APK);
        boolean redMountedNow = isPathMounted(SYS_RED_APK);
        boolean hasRed = sysRed.exists();

        // 若未挂载，直接用当前原包特征校验缓存；若已挂载，先对比缓存里保存的开关组合。
        // 统一走 root 通道校验 /data/local/tmp 缓存与 meta，避免 Android 7 SELinux 拒绝
        // untrusted_app 读取 shell_data_file 导致每次开机重打补丁或漏挂红色主题。
        String targetFlags = "fy=" + (enableFengyun ? 1 : 0)
                + ";iqt=" + (enableIqt ? 1 : 0)
                + ";ver=" + ASSET_VERSION;
        boolean cacheValid;
        if (!homeMountedNow && !redMountedNow) {
            String fp = computeFingerprint(sysHome, sysRed, enableFengyun, enableIqt);
            StringBuilder checkCmd = new StringBuilder();
            checkCmd.append("[ -f \"").append(MOD_HOME_APK).append("\" ]");
            if (hasRed) {
                checkCmd.append(" && [ -f \"").append(MOD_RED_APK).append("\" ]");
            }
            checkCmd.append(" && [ \"$(cat \"").append(META_FILE).append("\" 2>/dev/null)\" = '")
                    .append(fp).append("' ]");
            cacheValid = AppControl.exec(checkCmd.toString());
        } else {
            StringBuilder checkCmd = new StringBuilder();
            checkCmd.append("[ -f \"").append(MOD_HOME_APK).append("\" ]");
            if (hasRed) {
                checkCmd.append(" && [ -f \"").append(MOD_RED_APK).append("\" ]");
            }
            checkCmd.append(" && case \"$(cat \"").append(META_FILE).append("\" 2>/dev/null)\" in *';")
                    .append(targetFlags).append("') true ;; *) false ;; esac");
            cacheValid = AppControl.exec(checkCmd.toString());
        }
        boolean needRebuild = !cacheValid;

        if (needRebuild) {
            // 若当前已挂载，必须先卸载才能读取未修改的原厂 /system APK 作为打补丁基底
            if (homeMountedNow || redMountedNow) {
                unmountOnly();
            }
            AppLog.i(appCtx, "home_card: 正在基于本机原厂桌面生成补丁缓存 (" + targetFlags + ")...");
            File cacheDir = resolveSafeCacheDir(appCtx);
            File tmpHome = new File(cacheDir, "home_carplay.apk.tmp");
            File tmpRed = new File(cacheDir, "home_theme_Red_carplay.apk.tmp");
            try {
                Map<String, byte[]> homeRepl = loadReplacements(appCtx, false, enableFengyun, enableIqt);
                int homeMatched = patchApk(sysHome, homeRepl, tmpHome);

                int redMatched = 0;
                if (hasRed) {
                    Map<String, byte[]> redRepl = loadReplacements(appCtx, true, enableFengyun, enableIqt);
                    redMatched = patchApk(sysRed, redRepl, tmpRed);
                }

                String fp = computeFingerprint(sysHome, sysRed, enableFengyun, enableIqt);
                StringBuilder cmd = new StringBuilder();
                cmd.append("mkdir -p ").append(MOD_DIR)
                        .append(" && chmod 755 ").append(MOD_DIR)
                        .append(" && (chcon u:object_r:system_file:s0 \"").append(MOD_DIR).append("\" 2>/dev/null || true)")
                        .append(" && cp \"").append(tmpHome.getAbsolutePath()).append("\" \"").append(MOD_HOME_APK).append("\"")
                        .append(" && chmod 644 \"").append(MOD_HOME_APK).append("\"")
                        .append(" && (chcon u:object_r:system_file:s0 \"").append(MOD_HOME_APK).append("\" 2>/dev/null || true)");
                if (hasRed) {
                    cmd.append(" && cp \"").append(tmpRed.getAbsolutePath()).append("\" \"").append(MOD_RED_APK).append("\"")
                            .append(" && chmod 644 \"").append(MOD_RED_APK).append("\"")
                            .append(" && (chcon u:object_r:system_file:s0 \"").append(MOD_RED_APK).append("\" 2>/dev/null || true)");
                }
                cmd.append(" && printf '%s' '").append(fp).append("' > \"").append(META_FILE).append("\"")
                        .append(" && chmod 644 \"").append(META_FILE).append("\"")
                        .append(" && (chcon u:object_r:system_file:s0 \"").append(META_FILE).append("\" 2>/dev/null || true)");

                boolean copied = AppControl.exec(cmd.toString());
                if (!copied) {
                    AppLog.i(appCtx, "home_card: 写入缓存目录失败");
                    return false;
                }
                AppLog.i(appCtx, "home_card: 补丁缓存已生成 (home=" + homeMatched
                        + "张" + (hasRed ? ", red=" + redMatched + "张" : "") + ")");
            } catch (Throwable th) {
                AppLog.i(appCtx, "home_card: 打补丁失败 " + th.getClass().getSimpleName() + ": " + th.getMessage());
                return false;
            } finally {
                if (tmpHome.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    tmpHome.delete();
                }
                if (tmpRed.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    tmpRed.delete();
                }
            }
        }

        // 确保权限与 SELinux 标签正确，避免重复叠挂；在 root shell 内检查红主题缓存，不受 SELinux 影响
        unmountOnly();
        StringBuilder mountCmd = new StringBuilder();
        mountCmd.append("mount --bind \"").append(MOD_HOME_APK).append("\" \"").append(SYS_HOME_APK).append("\"");
        if (hasRed) {
            mountCmd.append(" && if [ -f \"").append(MOD_RED_APK).append("\" ]; then mount --bind \"")
                    .append(MOD_RED_APK).append("\" \"").append(SYS_RED_APK).append("\"; fi");
        }
        boolean mountOk = AppControl.exec(mountCmd.toString());
        boolean verifyHome = isPathMounted(SYS_HOME_APK);
        boolean verifyRed = !hasRed || isPathMounted(SYS_RED_APK);
        if (restartHome && (mountOk || verifyHome)) {
            boolean carPlayActive = isPackageForeground(CARPLAY_PKG)
                    || (watchCarPlayForeground && isCarPlayStreaming());
            AppControl.exec("am force-stop " + HOME_PKG);
            if (carPlayActive || watchCarPlayForeground) {
                startCarPlayForegroundGuard(appCtx, carPlayActive, watchCarPlayForeground);
            }
        }
        boolean ok = mountOk && verifyHome && verifyRed;
        AppLog.i(appCtx, "home_card: mount --bind 应用桌面卡片 (" + targetFlags
                + ", home=" + verifyHome + ", red=" + verifyRed + ") -> " + (ok ? "OK" : "FAIL"));
        return ok;
    }

    private static boolean isPackageForeground(String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        return AppControl.exec(
                "dumpsys window windows 2>/dev/null | grep -E 'mCurrentFocus|mFocusedApp' | grep -q '"
                        + pkg + "'");
    }

    /** 检查 OpenCamryPlay 是否正处于 CarPlay 投屏状态（核对活进程 PID 与 cmdline，避免旧残留误判）。 */
    private static boolean isCarPlayStreaming() {
        return AppControl.exec(
                "p=$(cat \"" + CARPLAY_STREAMING_FLAG + "\" 2>/dev/null); "
                        + "[ -n \"$p\" ] && grep -q '" + CARPLAY_PKG + "' \"/proc/$p/cmdline\" 2>/dev/null");
    }

    /**
     * 冷启动或桌面 force-stop 后异步守护约 4.2 秒：
     * 仅当确认 OpenCamryPlay 正在前台或正在投屏、且此刻恰好被重建的原厂桌面 (jp.pioneer.ceam.home) 盖住时，
     * 才以 REORDER_TO_FRONT 将其平滑拉回前台；绝不打断倒车影像、原车设置或其他应用。
     */
    private static void startCarPlayForegroundGuard(final Context appCtx,
                                                    final boolean alreadyActive,
                                                    final boolean watchStreaming) {
        Thread guard = new Thread(new Runnable() {
            @Override
            public void run() {
                boolean sawCarPlay = alreadyActive;
                int restoreCount = 0;
                for (int i = 0; i < 14; i++) {
                    try {
                        Thread.sleep(300L);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    if (isPackageForeground(CARPLAY_PKG)) {
                        sawCarPlay = true;
                        continue;
                    }
                    if (!sawCarPlay && watchStreaming && isCarPlayStreaming()) {
                        sawCarPlay = true;
                    }
                    if (sawCarPlay && isPackageForeground(HOME_PKG)) {
                        boolean restored = AppControl.launchPackageOrComponent(
                                appCtx, CARPLAY_PKG, CARPLAY_MAIN_CLS);
                        restoreCount++;
                        AppLog.i(appCtx, "home_card: 检测到桌面重启覆盖 OpenCamryPlay(前台/投屏)，已拉回前台 (#"
                                + restoreCount + ") -> " + (restored ? "OK" : "FAIL"));
                        if (restoreCount >= 2) {
                            return;
                        }
                    }
                }
            }
        }, "home-card-fg-guard");
        guard.setDaemon(true);
        guard.start();
    }

    public static synchronized boolean revert(Context context, boolean restartHome) {
        if (context == null) {
            return false;
        }
        Context appCtx = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        if (!AppControl.channelReady()) {
            AppLog.i(appCtx, "home_card: 控制通道未就绪，无法卸载还原");
            return false;
        }
        unmountOnly();
        boolean stillMounted = isMounted();
        if (restartHome) {
            AppControl.exec("am force-stop " + HOME_PKG);
        }
        AppLog.i(appCtx, "home_card: 恢复原厂桌面卡片 -> " + (!stillMounted ? "OK" : "STILL_MOUNTED"));
        return !stillMounted;
    }

    private static void unmountOnly() {
        AppControl.exec("umount \"" + SYS_HOME_APK + "\" 2>/dev/null; umount \"" + SYS_RED_APK + "\" 2>/dev/null; true");
    }

    private static String computeFingerprint(File sysHome, File sysRed,
                                             boolean enableFengyun, boolean enableIqt) {
        long redLen = sysRed.exists() ? sysRed.length() : 0L;
        long redMod = sysRed.exists() ? sysRed.lastModified() : 0L;
        return "h=" + sysHome.length() + ":" + sysHome.lastModified()
                + ";r=" + redLen + ":" + redMod
                + ";fy=" + (enableFengyun ? 1 : 0)
                + ";iqt=" + (enableIqt ? 1 : 0)
                + ";ver=" + ASSET_VERSION;
    }

    private static Map<String, byte[]> loadReplacements(Context context,
                                                        boolean redTheme,
                                                        boolean enableFengyun,
                                                        boolean enableIqt) throws Exception {
        Map<String, byte[]> map = new HashMap<>();
        if (enableFengyun) {
            loadAssetDir(context, ASSETS_BASE + (redTheme ? "fengyun_red" : "fengyun_default"), map);
        }
        if (enableIqt) {
            loadAssetDir(context, ASSETS_BASE + (redTheme ? "iqt_red" : "iqt_default"), map);
        }
        return map;
    }

    private static void loadAssetDir(Context context, String assetDir, Map<String, byte[]> out) throws Exception {
        String[] files = context.getAssets().list(assetDir);
        if (files == null) {
            return;
        }
        for (String name : files) {
            if (!name.endsWith(".png")) {
                continue;
            }
            try (InputStream is = context.getAssets().open(assetDir + "/" + name)) {
                out.put("res/drawable/" + name, readAllBytes(is));
            }
        }
    }

    static int patchApk(File srcApk, Map<String, byte[]> replacements, File outTmpApk) throws Exception {
        if (replacements == null || replacements.isEmpty()) {
            throw new IllegalArgumentException("未加载到任何卡片替换资源");
        }
        if (outTmpApk.exists()) {
            //noinspection ResultOfMethodCallIgnored
            outTmpApk.delete();
        }
        byte[] buf = new byte[16384];
        CRC32 crc = new CRC32();
        int matchedCount = 0;
        try (ZipFile zf = new ZipFile(srcApk);
             ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(outTmpApk))) {
            Enumeration<? extends ZipEntry> entries = zf.entries();
            while (entries.hasMoreElements()) {
                ZipEntry orig = entries.nextElement();
                String name = orig.getName();
                byte[] repl = replacements.get(name);
                ZipEntry ne = new ZipEntry(name);
                if (repl != null) {
                    matchedCount++;
                    if (orig.getMethod() == ZipEntry.STORED) {
                        crc.reset();
                        crc.update(repl);
                        ne.setMethod(ZipEntry.STORED);
                        ne.setSize(repl.length);
                        ne.setCompressedSize(repl.length);
                        ne.setCrc(crc.getValue());
                    } else {
                        ne.setMethod(ZipEntry.DEFLATED);
                    }
                    zos.putNextEntry(ne);
                    zos.write(repl);
                    zos.closeEntry();
                } else {
                    if (orig.getMethod() == ZipEntry.STORED) {
                        byte[] data;
                        try (InputStream is = zf.getInputStream(orig)) {
                            data = readAllBytes(is);
                        }
                        crc.reset();
                        crc.update(data);
                        ne.setMethod(ZipEntry.STORED);
                        ne.setSize(data.length);
                        ne.setCompressedSize(data.length);
                        ne.setCrc(crc.getValue());
                        zos.putNextEntry(ne);
                        zos.write(data);
                        zos.closeEntry();
                    } else {
                        ne.setMethod(ZipEntry.DEFLATED);
                        zos.putNextEntry(ne);
                        try (InputStream is = zf.getInputStream(orig)) {
                            int n;
                            while ((n = is.read(buf)) >= 0) {
                                zos.write(buf, 0, n);
                            }
                        }
                        zos.closeEntry();
                    }
                }
            }
        }
        if (matchedCount == 0) {
            //noinspection ResultOfMethodCallIgnored
            outTmpApk.delete();
            throw new IllegalStateException("原厂 APK 未命中任何可替换资源: " + srcApk.getName());
        }
        return matchedCount;
    }

    private static byte[] readAllBytes(InputStream is) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) >= 0) {
            baos.write(buf, 0, n);
        }
        return baos.toByteArray();
    }
}
