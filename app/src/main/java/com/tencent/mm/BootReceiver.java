package com.tencent.mm;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;

/**
 * 开机与覆盖升级广播接收器（与 FloatAccessibilityService 双通道互补）：
 * - 接收 LOCKED_BOOT_COMPLETED / BOOT_COMPLETED / QUICKBOOT_POWERON；
 * - 接收 MY_PACKAGE_REPLACED，在应用覆盖升级后自动恢复无障碍与前台守护。
 */
public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "BootReceiver";
    private static final String ACTION_LOCKED_BOOT = "android.intent.action.LOCKED_BOOT_COMPLETED";
    private static final String ACTION_QUICKBOOT_1 = "android.intent.action.QUICKBOOT_POWERON";
    private static final String ACTION_QUICKBOOT_2 = "com.htc.intent.action.QUICKBOOT_POWERON";
    private static final String ACTION_WECARFLOW_STARTED = "com.tencent.wecarflow.MEDIA_SERVICE_STARTED";
    private static final String ACTION_CARPLAY_MEDIA_STATE = "com.opencamry.carplay.ACTION_MEDIA_STATE";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        String action = intent.getAction();
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            AppLog.i(context, "pkg: 检测到覆盖升级，自动同步后台守护");
            KeepAliveService.sync(context);
            return;
        }
        boolean isBridgeWake = ACTION_WECARFLOW_STARTED.equals(action)
                || ACTION_CARPLAY_MEDIA_STATE.equals(action);
        if (isBridgeWake) {
            if (!UiPrefs.needBackgroundDaemon(context)) {
                return;
            }
            if (KeepAliveService.isBootWakeHandled()
                    && (!UiPrefs.isHomeCardBoot(context) || HomeCardMod.isFullyMounted())) {
                return;
            }
            AppLog.i(context, "boot_recv: 桥接/CarPlay 唤醒 (" + action
                    + ", uptime=" + SystemClock.elapsedRealtime() + "ms)");
            try {
                KeepAliveService.startFromBoot(context, UiPrefs.isBootStart(context));
            } catch (Throwable th) {
                Log.w(TAG, "桥接唤醒守护服务失败: " + th);
            }
            return;
        }
        if (!ACTION_LOCKED_BOOT.equals(action)
                && !Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !ACTION_QUICKBOOT_1.equals(action)
                && !ACTION_QUICKBOOT_2.equals(action)) {
            return;
        }

        AppLog.i(context, "boot_recv: 收到 " + action + " (uptime=" + SystemClock.elapsedRealtime() + "ms)");
        if (UiPrefs.needBackgroundDaemon(context)) {
            try {
                KeepAliveService.startFromBoot(context, UiPrefs.isBootStart(context));
            } catch (Throwable th) {
                Log.w(TAG, "开机守护服务启动失败: " + th);
            }
        }
    }
}
