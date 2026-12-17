package com.tencent.mm;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

/**
 * 桌面一体化悬浮监控球组件（v6.5）：
 * - 优先承载于系统级无障碍悬浮层 (TYPE_ACCESSIBILITY_OVERLAY)，免权限重置且天然高于原厂车机桌面；
 * - 性能态：极简银环圆形三行实时监控球（CPU 44% / RAM 31% / 38°C）；
 * - 图标态：深空蓝圆形小车悬浮球 + 锁定角标；
 * - 支持 100%/125%/150% 缩放、100%/80%/60% 透明度、应用内预览显示开关，以及系统页一体化“◀ 返回 | ✕”胶囊。
 */
public class FloatBubble {
    private static final String TAG = "FloatBubble";
    private static final int BASE_ICON_DP = 58;
    private static final int STATS_CIRCLE_DP = 72;
    private static final int NAV_EXT_W_DP = 88; // 6dp 间距 + 82dp 扩展胶囊
    private static final int NAV_PILL_W_DP = 82;
    private static final int NAV_PILL_H_DP = 46;
    private static final int[] PERCENTS = {100, 125, 150};
    private static final int[] ALPHAS = {100, 80, 60};

    private static final int COLOR_VALUE_NORMAL = 0xFFF8FAFC;
    private static final int COLOR_TEMP_MUTED = 0xFFE2E8F0;
    private static final int COLOR_WARN_RED = 0xFFFF5252;

    private static final int TYPE_APP_OVERLAY = Build.VERSION.SDK_INT >= 26
            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            : WindowManager.LayoutParams.TYPE_PHONE;

    static Context app;
    static volatile boolean mainActivityResumed;

    private static WindowManager activeWm;
    private static boolean usingAccessibilityLayer;
    private static WindowManager.LayoutParams boxLp;
    private static LinearLayout rootBox;
    private static FrameLayout circle;
    private static LinearLayout navPill;
    private static TextView navBackText;
    private static ImageView navBackIcon;
    private static ImageView navCloseIcon;
    private static ImageView carIcon;
    private static FrameLayout lockBadgeWrap;
    private static ImageView lockBadge;
    private static LinearLayout statsBox;

    private static TextView statLine1;
    private static TextView statLine2;
    private static TextView statLine3;

    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static HandlerThread statsThread;
    private static Handler statsHandler;

    private static boolean navToolsActive;
    private static boolean holdDone;
    private static int cpuMode;
    private static long prevTotal;
    private static long prevIdle;
    private static long prevSelfTicks;
    private static long prevSelfTime;
    private static int sCpu = -1;
    private static int sMem = -1;

    private static boolean tempScanned;
    private static File tempFile;

    private static final Runnable holdRunnable = new Runnable() {
        @Override
        public void run() {
            holdDone = true;
            boolean nextLocked = !locked();
            setLocked(nextLocked);
            if (lockBadgeWrap != null) {
                lockBadgeWrap.setVisibility(nextLocked ? View.VISIBLE : View.GONE);
            }
            toast(app, nextLocked ? "已锁定悬浮球位置" : "已解锁，可自由拖动");
        }
    };

    private static final Runnable statsTick = new Runnable() {
        @Override
        public void run() {
            if (statsBox == null || !statsOn()) {
                return;
            }
            final String cpuVal = cpuText();
            final int memPercent = readMemPercent();
            final String temp = readTemp();

            ui.post(new Runnable() {
                @Override
                public void run() {
                    if (statsBox == null) {
                        return;
                    }
                    String memStr = memPercent < 0 ? "--" : (memPercent + "%");
                    updateStatLine(statLine1, "CPU " + cpuVal, digits(cpuVal) >= 85);
                    updateStatLine(statLine2, "RAM " + memStr, memPercent >= 85);
                    updateStatLine(statLine3, temp, digits(temp) >= 85);
                }
            });

            Handler h = getStatsHandler();
            if (h != null) {
                h.postDelayed(this, 2000L);
            }
        }
    };

    private static synchronized Handler getStatsHandler() {
        if (statsThread == null || !statsThread.isAlive()) {
            statsThread = new HandlerThread("float-worker");
            statsThread.start();
            statsHandler = new Handler(statsThread.getLooper());
        }
        return statsHandler;
    }

    static boolean isEnabled() {
        try {
            return UiPrefs.sp(app).getBoolean("float_on", false);
        } catch (Throwable unused) {
            return false;
        }
    }

    static void setEnabled(boolean enabled) {
        try {
            UiPrefs.sp(app).edit().putBoolean("float_on", enabled).apply();
        } catch (Throwable unused) {
        }
    }

    static boolean isLocked() {
        return locked();
    }

    static void setLockedFromApp(Context context, boolean lockedState) {
        app = context.getApplicationContext();
        setLocked(lockedState);
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (lockBadgeWrap != null) {
                    lockBadgeWrap.setVisibility(locked() ? View.VISIBLE : View.GONE);
                }
            }
        });
    }

    private static boolean locked() {
        try {
            return UiPrefs.sp(app).getBoolean("float_locked", true);
        } catch (Throwable unused) {
            return true;
        }
    }

    private static void setLocked(boolean locked) {
        try {
            UiPrefs.sp(app).edit().putBoolean("float_locked", locked).apply();
        } catch (Throwable unused) {
        }
    }

    private static int percent() {
        try {
            int saved = UiPrefs.sp(app).getInt("float_percent", 100);
            for (int p : PERCENTS) {
                if (p == saved) {
                    return saved;
                }
            }
        } catch (Throwable unused) {
        }
        return 100;
    }

    private static void setPercent(int percent) {
        try {
            UiPrefs.sp(app).edit().putInt("float_percent", percent).apply();
        } catch (Throwable unused) {
        }
    }

    static int currentAlphaPercent() {
        try {
            int saved = UiPrefs.sp(app).getInt("float_alpha", 100);
            for (int a : ALPHAS) {
                if (a == saved) {
                    return saved;
                }
            }
        } catch (Throwable unused) {
        }
        return 100;
    }

    static void setAlphaPercentFromApp(Context context, int alphaPct) {
        app = context.getApplicationContext();
        try {
            UiPrefs.sp(app).edit().putInt("float_alpha", alphaPct).apply();
        } catch (Throwable unused) {
        }
        ui.post(new Runnable() {
            @Override
            public void run() {
                applyAlpha();
            }
        });
    }

    static boolean showInApp() {
        return UiPrefs.isFloatShowInApp(app);
    }

    static void setShowInApp(Context context, boolean show) {
        app = context.getApplicationContext();
        try {
            UiPrefs.sp(app).edit().putBoolean("float_show_in_app", show).apply();
        } catch (Throwable unused) {
        }
        syncVisibilityForCurrentScreen();
    }

    static boolean statsOn() {
        try {
            return UiPrefs.sp(app).getBoolean("float_stats", true);
        } catch (Throwable unused) {
            return true;
        }
    }

    static void setStatsOn(Context context, boolean on) {
        app = context.getApplicationContext();
        try {
            UiPrefs.sp(app).edit().putBoolean("float_stats", on).apply();
        } catch (Throwable unused) {
        }
        ui.post(new Runnable() {
            @Override
            public void run() {
                boolean activeStats = statsOn();
                if (statsBox != null) {
                    statsBox.setVisibility(activeStats ? View.VISIBLE : View.GONE);
                    if (carIcon != null) {
                        carIcon.setVisibility(activeStats ? View.GONE : View.VISIBLE);
                    }
                    updateBubbleBackground();
                    if (boxLp != null && rootBox != null && activeWm != null) {
                        applyBoxSize();
                        clampPositionAndUpdate();
                    }
                }
                if (activeStats) {
                    startStats();
                } else {
                    stopStats();
                }
            }
        });
    }

    public static String getActiveLayerName() {
        if (rootBox != null) {
            return usingAccessibilityLayer ? "无障碍高优悬浮层 (免权限)" : "标准应用悬浮层";
        }
        return FloatAccessibilityService.isRunning() ? "无障碍层就绪" : (hasOverlayOpPermission() ? "标准悬浮层就绪" : "等待授权");
    }

    private static int circleDiameterDp() {
        float scale = percent() / 100.0f;
        return Math.round(scale * (statsOn() ? STATS_CIRCLE_DP : BASE_ICON_DP));
    }

    private static int totalBoxWidthDp() {
        float scale = percent() / 100.0f;
        int w = circleDiameterDp();
        if (navToolsActive) {
            w += Math.round(NAV_EXT_W_DP * scale);
        }
        return w;
    }

    private static int totalBoxHeightDp() {
        return circleDiameterDp();
    }

    static void setPercentFromApp(Context context, int percent) {
        app = context.getApplicationContext();
        setPercent(percent);
        ui.post(new Runnable() {
            @Override
            public void run() {
                styleStatsLabel();
                updateBubbleBackground();
                if (boxLp != null && rootBox != null && activeWm != null) {
                    applyBoxSize();
                    clampPositionAndUpdate();
                }
            }
        });
    }

    static int currentPercent() {
        return percent();
    }

    private static int[] savedPos() {
        try {
            SharedPreferences sp = UiPrefs.sp(app);
            if (!sp.contains("float_x") && !sp.contains("float_y")) {
                int[] scr = screenSize();
                int defX = scr[0] > 0 ? Math.max(dp(16), scr[0] - dp(circleDiameterDp() + 22)) : dp(16);
                int defY = scr[1] > 0 ? Math.max(dp(40), scr[1] - dp(circleDiameterDp() + 24)) : dp(300);
                return new int[]{defX, defY};
            }
            return new int[]{sp.getInt("float_x", dp(16)), sp.getInt("float_y", dp(300))};
        } catch (Throwable unused) {
            return new int[]{dp(16), dp(300)};
        }
    }

    private static void savePos(int x, int y) {
        try {
            UiPrefs.sp(app).edit()
                    .putInt("float_x", x)
                    .putInt("float_y", y)
                    .apply();
        } catch (Throwable unused) {
        }
    }

    static boolean hasOverlayOpPermission() {
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                return app != null && Settings.canDrawOverlays(app);
            }
            return true;
        } catch (Throwable unused) {
            return false;
        }
    }

    static boolean hasPermission() {
        if (Build.VERSION.SDK_INT >= 22 && FloatAccessibilityService.isRunning()) {
            return true;
        }
        return hasOverlayOpPermission();
    }

    static void requestPermission(Context context) {
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + context.getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Throwable unused) {
            toast(context, "请在设置中允许显示在上层，或启用控制通道自动授权");
        }
    }

    private static boolean shouldShowNow() {
        if (navToolsActive) {
            return true;
        }
        if (!isEnabled()) {
            return false;
        }
        return !mainActivityResumed || showInApp();
    }

    static void syncVisibilityForCurrentScreen() {
        if (app == null) {
            return;
        }
        if (shouldShowNow()) {
            attach(app);
        } else {
            hide();
        }
    }

    static void onAccessibilityConnected(final FloatAccessibilityService service) {
        if (service != null) {
            app = service.getApplicationContext();
        }
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (!shouldShowNow()) {
                    return;
                }
                // 若此前挂在普通层，升级重建到无障碍高优悬浮层
                if (rootBox != null && !usingAccessibilityLayer) {
                    removeViewImmediate();
                }
                showBubble();
            }
        });
    }

    static void onAccessibilityDisconnected() {
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (usingAccessibilityLayer && rootBox != null) {
                    removeViewImmediate();
                    if (shouldShowNow() && hasOverlayOpPermission()) {
                        showBubble();
                    }
                }
            }
        });
    }

    /**
     * 开机/唤醒多轮巡检调用：确保悬浮窗未被销毁、未因早期 0x0 屏幕尺寸偏移，且置顶于原厂车机桌面之上。
     */
    static void ensureOnTop(Context context, final boolean forceReattach) {
        if (context != null) {
            app = context.getApplicationContext();
        }
        if (!hasPermission()) {
            return;
        }
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (!shouldShowNow()) {
                    return;
                }
                boolean detached = (rootBox != null && Build.VERSION.SDK_INT >= 19 && !rootBox.isAttachedToWindow());
                boolean canUpgradeLayer = (!usingAccessibilityLayer && FloatAccessibilityService.isRunning());
                if (rootBox == null || detached || canUpgradeLayer || forceReattach) {
                    removeViewImmediate();
                    showBubble();
                } else {
                    applyBoxSize();
                    clampPositionAndUpdate();
                }
            }
        });
    }

    static void attach(Context context) {
        if (context != null) {
            app = context.getApplicationContext();
        }
        if (!shouldShowNow()) {
            hide();
        } else if (!hasPermission()) {
            Log.i(TAG, "悬浮球：等待上层显示或无障碍权限");
        } else {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    if (shouldShowNow()) {
                        showBubble();
                    }
                }
            });
        }
    }

    /**
     * 从主界面跳往系统设置/应用管理/存储空间等无返回键页面时调用：
     * 强制显示悬浮球并一体化展开右侧“◀ 返回 | ✕”胶囊。
     */
    static void showWithNavTools(Context context) {
        if (context == null) {
            return;
        }
        app = context.getApplicationContext();
        if (!hasPermission()) {
            Log.i(TAG, "悬浮球：缺少上层显示权限");
            return;
        }
        ui.post(new Runnable() {
            @Override
            public void run() {
                navToolsActive = true;
                if (rootBox == null) {
                    showBubble();
                } else {
                    updateBubbleBackground();
                    applyBoxSize();
                    clampPositionAndUpdate();
                }
            }
        });
    }

    static void refresh() {
        syncVisibilityForCurrentScreen();
    }

    static void setVisible(boolean visible) {
        if (visible) {
            syncVisibilityForCurrentScreen();
        } else {
            navToolsActive = false;
            if (isEnabled() && mainActivityResumed && showInApp()) {
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (rootBox == null) {
                            showBubble();
                        } else {
                            updateBubbleBackground();
                            applyBoxSize();
                            clampPositionAndUpdate();
                        }
                    }
                });
            } else {
                hide();
            }
        }
    }

    static void hide() {
        navToolsActive = false;
        stopStats();
        ui.post(new Runnable() {
            @Override
            public void run() {
                removeViewImmediate();
            }
        });
    }

    private static void removeViewImmediate() {
        stopStats();
        try {
            if (rootBox != null && activeWm != null) {
                activeWm.removeView(rootBox);
            }
        } catch (Throwable unused) {
        }
        clearRefs();
    }

    private static void clearRefs() {
        rootBox = null;
        activeWm = null;
        usingAccessibilityLayer = false;
        circle = null;
        navPill = null;
        navBackText = null;
        navBackIcon = null;
        navCloseIcon = null;
        statsBox = null;
        statLine1 = null;
        statLine2 = null;
        statLine3 = null;
        carIcon = null;
        lockBadgeWrap = null;
        lockBadge = null;
    }

    private static void showBubble() {
        if (rootBox != null) {
            return;
        }
        FloatAccessibilityService a11y = FloatAccessibilityService.getInstance();
        if (Build.VERSION.SDK_INT >= 22 && a11y != null) {
            if (tryAddBubbleWindow(a11y, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, true)) {
                return;
            }
        }
        if (app != null && hasOverlayOpPermission()) {
            tryAddBubbleWindow(app, TYPE_APP_OVERLAY, false);
        }
    }

    private static boolean tryAddBubbleWindow(Context windowCtx, int windowType, boolean isA11y) {
        try {
            WindowManager targetWm = (WindowManager) windowCtx.getSystemService(Context.WINDOW_SERVICE);
            if (targetWm == null) {
                return false;
            }
            activeWm = targetWm;
            usingAccessibilityLayer = isA11y;
            buildBox();
            boxLp = new WindowManager.LayoutParams();
            boxLp.type = windowType;
            boxLp.format = PixelFormat.TRANSLUCENT;
            boxLp.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            boxLp.gravity = Gravity.TOP | Gravity.START;
            int[] pos = savedPos();
            boxLp.x = pos[0];
            boxLp.y = pos[1];
            applyBoxSize();
            clampPosition(boxLp);
            targetWm.addView(rootBox, boxLp);
            applyAlpha();
            if (statsOn()) {
                startStats();
            }
            AppLog.i(app, "float: 悬浮球已挂载 (" + (isA11y ? "ACCESSIBILITY_OVERLAY" : "APP_OVERLAY")
                    + " @ " + boxLp.x + "," + boxLp.y + ")");
            return true;
        } catch (Throwable th) {
            Log.i(TAG, "悬浮球挂载失败(" + windowType + "): " + th);
            clearRefs();
            return false;
        }
    }

    private static void applyAlpha() {
        if (rootBox != null) {
            float alpha = Math.max(0.35f, Math.min(1.0f, currentAlphaPercent() / 100.0f));
            rootBox.setAlpha(alpha);
        }
    }

    private static void applyBoxSize() {
        if (boxLp == null) {
            return;
        }
        boxLp.width = dp(totalBoxWidthDp());
        boxLp.height = dp(totalBoxHeightDp());
        resizeChildren();
    }

    private static void clampPosition(WindowManager.LayoutParams lp) {
        int[] screen = screenSize();
        int sw = screen[0];
        int sh = screen[1];
        int w = lp.width > 0 ? lp.width : dp(totalBoxWidthDp());
        int h = lp.height > 0 ? lp.height : dp(totalBoxHeightDp());
        if (lp.x < 0) {
            lp.x = 0;
        }
        if (lp.y < 0) {
            lp.y = 0;
        }
        if (sw > 0 && w > 0 && lp.x > sw - w) {
            lp.x = Math.max(0, sw - w);
        }
        if (sh > 0 && h > 0 && lp.y > sh - h) {
            lp.y = Math.max(0, sh - h);
        }
    }

    private static void clampPositionAndUpdate() {
        if (rootBox == null || boxLp == null || activeWm == null) {
            return;
        }
        clampPosition(boxLp);
        try {
            activeWm.updateViewLayout(rootBox, boxLp);
        } catch (Throwable unused) {
        }
    }

    private static void updateBubbleBackground() {
        if (circle == null) {
            return;
        }
        float scale = percent() / 100.0f;
        boolean stats = statsOn();
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                stats ? new int[]{0xEE141D2B, 0xEE0A0F18} : new int[]{0xEC1B283A, 0xEC0E1622}
        );
        bg.setShape(GradientDrawable.OVAL);
        bg.setStroke(Math.max(2, dpF(stats ? 1.6f : 1.8f)), stats ? 0xB8CBD5E1 : 0xAA3B82F6);
        circle.setBackground(bg);

        if (navPill != null) {
            GradientDrawable pillBg = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0xEE162233, 0xEE0C1420}
            );
            pillBg.setShape(GradientDrawable.RECTANGLE);
            pillBg.setCornerRadius(dp(Math.round(23 * scale)));
            pillBg.setStroke(Math.max(2, dpF(1.5f)), 0x883B82F6);
            navPill.setBackground(pillBg);
        }
    }

    private static void resizeChildren() {
        if (circle == null) {
            return;
        }
        float scale = percent() / 100.0f;
        int diaDp = circleDiameterDp();
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) circle.getLayoutParams();
        lp.width = dp(diaDp);
        lp.height = dp(diaDp);
        circle.setLayoutParams(lp);

        boolean showStats = statsOn();
        if (carIcon != null) {
            FrameLayout.LayoutParams iconLp = (FrameLayout.LayoutParams) carIcon.getLayoutParams();
            int margin = dp((int) (diaDp * 0.24f));
            iconLp.setMargins(margin, margin, margin, margin);
            carIcon.setLayoutParams(iconLp);
            carIcon.setVisibility(showStats ? View.GONE : View.VISIBLE);
        }
        if (statsBox != null) {
            int pad = dp(Math.round(6 * scale));
            statsBox.setPadding(pad, pad, pad, pad);
            statsBox.setVisibility(showStats ? View.VISIBLE : View.GONE);
        }
        if (lockBadgeWrap != null) {
            int badgeSize = dp(Math.round((showStats ? 16 : 19) * scale));
            FrameLayout.LayoutParams badgeLp = (FrameLayout.LayoutParams) lockBadgeWrap.getLayoutParams();
            badgeLp.width = badgeSize;
            badgeLp.height = badgeSize;
            badgeLp.gravity = Gravity.BOTTOM | Gravity.END;
            badgeLp.rightMargin = dp(Math.round(2 * scale));
            badgeLp.bottomMargin = dp(Math.round(2 * scale));
            lockBadgeWrap.setLayoutParams(badgeLp);
            if (lockBadge != null) {
                int iconSize = Math.max(dp(9), Math.round(badgeSize * 0.56f));
                lockBadge.setLayoutParams(new FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER));
            }
        }
        if (navPill != null) {
            navPill.setVisibility(navToolsActive ? View.VISIBLE : View.GONE);
            LinearLayout.LayoutParams pillLp = (LinearLayout.LayoutParams) navPill.getLayoutParams();
            pillLp.width = dp(Math.round(NAV_PILL_W_DP * scale));
            pillLp.height = dp(Math.round(NAV_PILL_H_DP * scale));
            pillLp.leftMargin = dp(Math.round(6 * scale));
            navPill.setLayoutParams(pillLp);

            if (navBackText != null) {
                navBackText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.0f * scale);
            }
            if (navBackIcon != null) {
                int s = dp(Math.round(16 * scale));
                LinearLayout.LayoutParams biLp = (LinearLayout.LayoutParams) navBackIcon.getLayoutParams();
                biLp.width = s;
                biLp.height = s;
                biLp.rightMargin = dp(Math.round(2 * scale));
                navBackIcon.setLayoutParams(biLp);
            }
            if (navCloseIcon != null) {
                int s = dp(Math.round(14 * scale));
                navCloseIcon.setLayoutParams(new LinearLayout.LayoutParams(s, s));
            }
        }
    }

    private static void buildBox() {
        rootBox = new LinearLayout(app);
        rootBox.setOrientation(LinearLayout.HORIZONTAL);
        rootBox.setGravity(Gravity.CENTER_VERTICAL);

        circle = new FrameLayout(app);

        carIcon = new ImageView(app);
        carIcon.setImageResource(R.drawable.ic_car_vector);
        carIcon.setColorFilter(0xFFF1F5F9, PorterDuff.Mode.SRC_IN);
        carIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        circle.addView(carIcon, new FrameLayout.LayoutParams(-1, -1));

        // 圆形三行居中性能监控 (CPU 44% / RAM 31% / 38°C)
        statsBox = new LinearLayout(app);
        statsBox.setOrientation(LinearLayout.VERTICAL);
        statsBox.setGravity(Gravity.CENTER);

        statLine1 = makeCenteredStatLine("CPU --", COLOR_VALUE_NORMAL);
        statLine2 = makeCenteredStatLine("RAM --", COLOR_VALUE_NORMAL);
        statLine3 = makeCenteredStatLine("--°C", COLOR_TEMP_MUTED);
        styleStatsLabel();

        FrameLayout.LayoutParams statsLp = new FrameLayout.LayoutParams(-1, -1);
        statsLp.gravity = Gravity.CENTER;
        circle.addView(statsBox, statsLp);

        lockBadgeWrap = new FrameLayout(app);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setShape(GradientDrawable.OVAL);
        badgeBg.setColor(0xEE0F172A);
        badgeBg.setStroke(Math.max(1, dpF(1.0f)), 0xBB64748B);
        lockBadgeWrap.setBackground(badgeBg);

        lockBadge = new ImageView(app);
        lockBadge.setImageResource(R.drawable.ic_lock_vector);
        lockBadge.setColorFilter(0xFFE2E8F0, PorterDuff.Mode.SRC_IN);
        lockBadge.setScaleType(ImageView.ScaleType.FIT_CENTER);
        lockBadgeWrap.addView(lockBadge, new FrameLayout.LayoutParams(dp(10), dp(10), Gravity.CENTER));
        lockBadgeWrap.setVisibility(locked() ? View.VISIBLE : View.GONE);

        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(dp(18), dp(18));
        badgeLp.gravity = Gravity.BOTTOM | Gravity.END;
        circle.addView(lockBadgeWrap, badgeLp);

        int dia = dp(circleDiameterDp());
        rootBox.addView(circle, new LinearLayout.LayoutParams(dia, dia));

        // 一体化扩展“◀ 返回 | ✕”胶囊（仅在系统设置等无返回键页面展开）
        navPill = new LinearLayout(app);
        navPill.setOrientation(LinearLayout.HORIZONTAL);
        navPill.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout backBtn = new LinearLayout(app);
        backBtn.setOrientation(LinearLayout.HORIZONTAL);
        backBtn.setGravity(Gravity.CENTER);
        backBtn.setBackground(makePillRipple(dp(20)));
        backBtn.setClickable(true);
        backBtn.setFocusable(true);
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                performBackKey();
            }
        });

        navBackIcon = new ImageView(app);
        navBackIcon.setImageResource(R.drawable.ic_arrow_back);
        navBackIcon.setColorFilter(0xFFF1F5F9, PorterDuff.Mode.SRC_IN);
        navBackIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams biLp = new LinearLayout.LayoutParams(dp(16), dp(16));
        biLp.rightMargin = dp(2);
        backBtn.addView(navBackIcon, biLp);

        navBackText = new TextView(app);
        navBackText.setText("返回");
        navBackText.setTextColor(0xFFF1F5F9);
        navBackText.setTypeface(Typeface.DEFAULT_BOLD);
        navBackText.setIncludeFontPadding(false);
        navBackText.setSingleLine(true);
        backBtn.addView(navBackText, new LinearLayout.LayoutParams(-2, -2));

        navPill.addView(backBtn, new LinearLayout.LayoutParams(0, -1, 1.0f));

        View div = new View(app);
        div.setBackgroundColor(0x26FFFFFF);
        navPill.addView(div, new LinearLayout.LayoutParams(1, dp(22)));

        LinearLayout closeBtn = new LinearLayout(app);
        closeBtn.setOrientation(LinearLayout.HORIZONTAL);
        closeBtn.setGravity(Gravity.CENTER);
        closeBtn.setBackground(makePillRipple(dp(20)));
        closeBtn.setClickable(true);
        closeBtn.setFocusable(true);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                collapseNavTools();
            }
        });

        navCloseIcon = new ImageView(app);
        navCloseIcon.setImageResource(R.drawable.ic_close);
        navCloseIcon.setColorFilter(0xFF94A3B8, PorterDuff.Mode.SRC_IN);
        navCloseIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        closeBtn.addView(navCloseIcon, new LinearLayout.LayoutParams(dp(14), dp(14)));

        navPill.addView(closeBtn, new LinearLayout.LayoutParams(dp(28), -1));

        LinearLayout.LayoutParams navLp = new LinearLayout.LayoutParams(dp(NAV_PILL_W_DP), dp(NAV_PILL_H_DP));
        navLp.leftMargin = dp(6);
        rootBox.addView(navPill, navLp);

        updateBubbleBackground();
        resizeChildren();

        circle.setOnTouchListener(new View.OnTouchListener() {
            private float downX;
            private float downY;
            private int startX;
            private int startY;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getRawX();
                        downY = event.getRawY();
                        startX = boxLp.x;
                        startY = boxLp.y;
                        moved = false;
                        holdDone = false;
                        ui.postDelayed(holdRunnable, 600L);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (event.getRawX() - downX);
                        int dy = (int) (event.getRawY() - downY);
                        if (!moved && (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6))) {
                            moved = true;
                            ui.removeCallbacks(holdRunnable);
                        }
                        if (moved && !locked()) {
                            boxLp.x = startX + dx;
                            boxLp.y = startY + dy;
                            clampPositionAndUpdate();
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        ui.removeCallbacks(holdRunnable);
                        if (holdDone) {
                            return true;
                        }
                        if (moved) {
                            if (!locked()) {
                                savePos(boxLp.x, boxLp.y);
                            }
                        } else {
                            openApp();
                        }
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    private static void collapseNavTools() {
        navToolsActive = false;
        if (!shouldShowNow()) {
            hide();
            return;
        }
        if (boxLp != null) {
            int[] pos = savedPos();
            boxLp.x = pos[0];
            boxLp.y = pos[1];
            applyBoxSize();
            clampPositionAndUpdate();
        }
    }

    private static void performBackKey() {
        // 1. 优先走无障碍原生全局返回，零延迟且无需启动外部 shell
        FloatAccessibilityService a11y = FloatAccessibilityService.getInstance();
        if (a11y != null && a11y.performBackAction()) {
            return;
        }
        // 2. 回退控制通道 input keyevent 4
        final Context ctx = app;
        Handler h = getStatsHandler();
        if (h == null) {
            return;
        }
        h.post(new Runnable() {
            @Override
            public void run() {
                final boolean ok = AppControl.channelReady() && AppControl.exec("input keyevent 4");
                if (!ok && ctx != null) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            toast(ctx, "无全局返回权限（点击左侧悬浮球可回设置首页）");
                        }
                    });
                }
            }
        });
    }

    private static Drawable makePillRipple(int radiusPx) {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(radiusPx);
        GradientDrawable transparent = new GradientDrawable();
        transparent.setColor(0x00000000);
        if (Build.VERSION.SDK_INT >= 21) {
            return new RippleDrawable(ColorStateList.valueOf(0x3860A5FA), transparent, mask);
        }
        return transparent;
    }

    private static TextView makeCenteredStatLine(String defaultText, int color) {
        TextView tv = new TextView(app);
        tv.setText(defaultText);
        tv.setTextColor(color);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setIncludeFontPadding(false);
        tv.setSingleLine(true);
        tv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(1);
        lp.bottomMargin = dp(1);
        statsBox.addView(tv, lp);
        return tv;
    }

    private static void styleStatsLabel() {
        if (statsBox == null) {
            return;
        }
        float scale = percent() / 100.0f;
        float mainSp = 10.5f * scale;
        float subSp = 10.2f * scale;
        if (statLine1 != null) {
            statLine1.setTextSize(TypedValue.COMPLEX_UNIT_SP, mainSp);
        }
        if (statLine2 != null) {
            statLine2.setTextSize(TypedValue.COMPLEX_UNIT_SP, mainSp);
        }
        if (statLine3 != null) {
            statLine3.setTextSize(TypedValue.COMPLEX_UNIT_SP, subSp);
        }
    }

    private static void startStats() {
        Handler h = getStatsHandler();
        if (h != null && statsBox != null) {
            h.removeCallbacks(statsTick);
            h.postDelayed(statsTick, 120L);
        }
    }

    private static void stopStats() {
        if (statsHandler != null) {
            statsHandler.removeCallbacks(statsTick);
        }
    }

    private static void updateStatLine(TextView tv, String text, boolean warn) {
        if (tv == null) {
            return;
        }
        tv.setText(text);
        tv.setTextColor(warn ? COLOR_WARN_RED : (tv == statLine3 ? COLOR_TEMP_MUTED : COLOR_VALUE_NORMAL));
    }

    private static int digits(String s) {
        if (s == null) {
            return -1;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') {
                sb.append(c);
            } else if (sb.length() > 0) {
                break;
            }
        }
        if (sb.length() == 0) {
            return -1;
        }
        try {
            return Integer.parseInt(sb.toString());
        } catch (Throwable unused) {
            return -1;
        }
    }

    private static String cpuText() {
        try {
            if (cpuMode == 0) {
                cpuMode = 1;
                if (statCpu() < 0) {
                    cpuMode = 2;
                    if (loadCpu() < 0) {
                        cpuMode = 3;
                        if (selfCpu() < 0) {
                            cpuMode = -1;
                        }
                    }
                }
            }
            if (cpuMode == 1) {
                int v = statCpu();
                return v < 0 ? "--" : (v + "%");
            }
            if (cpuMode == 2) {
                int v = loadCpu();
                return v < 0 ? "--" : (v + "%");
            }
            if (cpuMode == 3) {
                int v = selfCpu();
                if (v >= 0) {
                    return v + "%";
                }
            }
            return "--";
        } catch (Throwable unused) {
            return sCpu < 0 ? "--" : (sCpu + "%");
        }
    }

    private static int statCpu() {
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/stat"))) {
            String line = br.readLine();
            if (line != null && line.startsWith("cpu")) {
                String[] parts = line.trim().split("\\s+");
                long total = 0;
                for (int i = 1; i < parts.length; i++) {
                    total += Long.parseLong(parts[i]);
                }
                long idle = Long.parseLong(parts[4]);
                if (parts.length > 5) {
                    idle += Long.parseLong(parts[5]);
                }
                long dTotal = total - prevTotal;
                long dIdle = idle - prevIdle;
                prevTotal = total;
                prevIdle = idle;
                if (dTotal <= 0) {
                    return sCpu;
                }
                int pct = Math.max(0, Math.min(100, (int) Math.round(((dTotal - dIdle) * 100.0d) / dTotal)));
                sCpu = pct;
                return pct;
            }
        } catch (Throwable unused) {
        }
        return -1;
    }

    private static int loadCpu() {
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/loadavg"))) {
            String line = br.readLine();
            if (line == null) {
                return -1;
            }
            double load1 = Float.parseFloat(line.trim().split("\\s+")[0]);
            int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
            int pct = Math.max(0, Math.min(100, (int) Math.round((load1 * 100.0d) / cores)));
            sCpu = pct;
            return pct;
        } catch (Throwable unused) {
            return -1;
        }
    }

    private static int selfCpu() {
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/self/stat"))) {
            String line = br.readLine();
            int rparen = line == null ? -1 : line.lastIndexOf(')');
            if (rparen < 0) {
                return -1;
            }
            String[] parts = line.substring(rparen + 2).trim().split("\\s+");
            long ticks = Long.parseLong(parts[11]) + Long.parseLong(parts[12]);
            long now = System.currentTimeMillis();
            long dTicks = ticks - prevSelfTicks;
            long dTime = now - prevSelfTime;
            prevSelfTicks = ticks;
            prevSelfTime = now;
            if (dTime <= 0) {
                return sCpu;
            }
            int pct = Math.max(0, Math.min(100, (int) Math.round((dTicks * 100.0d) / (dTime / 10.0d))));
            sCpu = pct;
            return pct;
        } catch (Throwable unused) {
            return -1;
        }
    }

    private static int readMemPercent() {
        try {
            ActivityManager am = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(info);
            if (info.totalMem <= 0) {
                return -1;
            }
            int pct = (int) Math.round(((info.totalMem - info.availMem) * 100.0d) / info.totalMem);
            sMem = pct;
            return pct;
        } catch (Throwable unused) {
            return sMem;
        }
    }

    private static String readTemp() {
        try {
            if (!tempScanned) {
                tempScanned = true;
                File[] zones = new File("/sys/class/thermal").listFiles();
                if (zones != null) {
                    File fallback = null;
                    for (File zone : zones) {
                        if (!zone.getName().startsWith("thermal_zone")) {
                            continue;
                        }
                        File tf = new File(zone, "temp");
                        if (!tf.exists()) {
                            continue;
                        }
                        String type = "";
                        try (BufferedReader br = new BufferedReader(new FileReader(new File(zone, "type")))) {
                            String line = br.readLine();
                            if (line != null) {
                                type = line.toLowerCase();
                            }
                        } catch (Throwable unused) {
                        }
                        if (type.contains("cpu") || type.contains("soc") || type.contains("tsens")
                                || type.contains("ap-") || type.contains("big") || type.contains("little")) {
                            tempFile = tf;
                            break;
                        } else if (fallback == null) {
                            fallback = tf;
                        }
                    }
                    if (tempFile == null) {
                        tempFile = fallback;
                    }
                }
            }
            if (tempFile == null) {
                return "--°C";
            }
            try (BufferedReader br = new BufferedReader(new FileReader(tempFile))) {
                String line = br.readLine();
                if (line == null) {
                    return "--°C";
                }
                int raw = Integer.parseInt(line.trim());
                float celsius = raw > 1000 ? raw / 1000.0f : raw;
                if (celsius > 0.0f && celsius <= 150.0f) {
                    return Math.round(celsius) + "°C";
                }
            }
        } catch (Throwable unused) {
        }
        return "--°C";
    }

    private static int[] screenSize() {
        try {
            WindowManager wm = activeWm != null
                    ? activeWm
                    : (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
            DisplayMetrics dm = new DisplayMetrics();
            wm.getDefaultDisplay().getMetrics(dm);
            return new int[]{dm.widthPixels, dm.heightPixels};
        } catch (Throwable unused) {
            return new int[2];
        }
    }

    private static void openApp() {
        try {
            Intent intent = new Intent();
            intent.setClassName(app.getPackageName(), MainActivity.class.getName());
            intent.putExtra("skip_auto_jump", true);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            app.startActivity(intent);
            return;
        } catch (Throwable unused) {
        }
        try {
            Intent launch = app.getPackageManager().getLaunchIntentForPackage(app.getPackageName());
            if (launch != null) {
                launch.putExtra("skip_auto_jump", true);
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                app.startActivity(launch);
            }
        } catch (Throwable unused) {
        }
    }

    private static void toast(Context context, String msg) {
        try {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show();
        } catch (Throwable unused) {
        }
    }

    private static int dp(int dp) {
        float density = app == null ? 1.0f : app.getResources().getDisplayMetrics().density;
        return Math.round(dp * density);
    }

    private static int dpF(float dp) {
        float density = app == null ? 1.0f : app.getResources().getDisplayMetrics().density;
        return Math.round(dp * density);
    }
}
