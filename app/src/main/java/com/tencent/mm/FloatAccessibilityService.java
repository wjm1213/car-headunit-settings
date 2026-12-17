package com.tencent.mm;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;

/**
 * 系统级无障碍常驻与悬浮层承载服务：
 * 1) 由 Android system_server 在每次车机冷启动或进程恢复时主动绑定拉起，彻底绕开原厂车机对第三方应用 BOOT_COMPLETED 广播的拦截；
 * 2) 为 FloatBubble 提供免 SYSTEM_ALERT_WINDOW 权限重置影响的 TYPE_ACCESSIBILITY_OVERLAY 高优先级悬浮窗口上下文；
 * 3) 提供毫秒级原生全局返回键 (GLOBAL_ACTION_BACK) 与桌面键能力。
 */
public class FloatAccessibilityService extends AccessibilityService {
    private static volatile FloatAccessibilityService instance;
    private static volatile boolean coldBootTriggered;

    public static FloatAccessibilityService getInstance() {
        return instance;
    }

    public static boolean isRunning() {
        return instance != null;
    }

    public boolean performBackAction() {
        try {
            return performGlobalAction(GLOBAL_ACTION_BACK);
        } catch (Throwable unused) {
            return false;
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Context appCtx = getApplicationContext();
        FloatBubble.app = appCtx;
        long upMs = SystemClock.elapsedRealtime();
        AppLog.i(appCtx, "a11y: 系统无障碍服务已连接 (uptime=" + upMs + "ms)");

        // 车机冷启动前 3 分钟内首次绑定：即使原厂拦截了 BOOT_COMPLETED，也自动补发开机启动与 ADB/浮球自启序列
        if (!coldBootTriggered && upMs < 180000L) {
            coldBootTriggered = true;
            if (UiPrefs.needBackgroundDaemon(appCtx)) {
                KeepAliveService.startFromBoot(appCtx, UiPrefs.isBootStart(appCtx));
            }
        } else {
            KeepAliveService.sync(appCtx);
        }

        // 将悬浮球平滑升级至无障碍高优悬浮层
        FloatBubble.onAccessibilityConnected(this);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // 已在 accessibility_float.xml 将 eventTypes 置空，零事件开销
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(Intent intent) {
        if (instance == this) {
            instance = null;
        }
        FloatBubble.onAccessibilityDisconnected();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        if (instance == this) {
            instance = null;
        }
        FloatBubble.onAccessibilityDisconnected();
        super.onDestroy();
    }
}
