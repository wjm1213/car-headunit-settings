package com.tencent.mm;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 车机设置主界面（v6.5 全功能深空仪表盘 + 无障碍自启守护版）：
 * - 左栏：快捷入口（工程页面 / 系统设置 / 应用与存储 / 原生桌面）+ 应用与悬浮（停用程序 / 自启动应用 / 悬浮监控）+ 实时运行日志面板
 * - 右栏：互联与系统操作（进入 CarPlay / 收音机 / 重启车机）+ 调试通道（无线 ADB / 有线 ADB / 车机热点 / 自启守护）+ 蓝牙/WiFi(2.4G·5G)配置
 * - 完整兼容横屏全尺寸自适应撑满及分屏/窄窗单栏滚动模式
 */
public class MainActivity extends Activity {
    private static final String FENGYUN_PKG = "com.gtmc.app.fengyunyx.b819";
    private static final int[] AUTO_JUMP_SECS = {2, 3, 5};
    private static final int[] FLOAT_PERCENTS = {100, 125, 150};
    private static final int[] FLOAT_ALPHAS = {100, 80, 60};

    static volatile boolean bootLaunchSatisfied;

    // 仪表盘深空配色规范
    private static final int COLOR_CARD_BG = 0xD4121B28;
    private static final int COLOR_CARD_BORDER = 0x24FFFFFF;
    private static final int COLOR_GREEN_BG = 0x2216A34A;
    private static final int COLOR_GREEN_BORDER = 0x9922C55E;
    private static final int COLOR_ACTIVE_BLUE_BORDER = 0x773B82F6;
    private static final int COLOR_RIPPLE = 0x3060A5FA;
    private static final int COLOR_RIPPLE_RED = 0x38EF4444;

    private static final int COLOR_TEXT_PRIMARY = 0xFFF1F5F9;
    private static final int COLOR_TEXT_SECONDARY = 0xFF94A3B8;
    private static final int COLOR_TEXT_MUTED = 0xFF64748B;

    private static final int COLOR_BLUE = 0xFF3B82F6;
    private static final int COLOR_GREEN = 0xFF22C55E;
    private static final int COLOR_GREEN_LIGHT = 0xFF4ADE80;
    private static final int COLOR_AMBER = 0xFFF59E0B;
    private static final int COLOR_PURPLE = 0xFF8B5CF6;
    private static final int COLOR_SKY = 0xFF0EA5E9;
    private static final int COLOR_ORANGE = 0xFFFB923C;
    private static final int COLOR_RED = 0xFFEF4444;
    private static final int COLOR_CORAL = 0xFFF87171;

    private static final String[] APP_MANAGER = {
            "com.android.settings/com.android.settings.applications.ManageApplications",
            "com.android.settings/com.android.settings.apps.ManageApplicationsActivity",
            "com.android.settings/com.android.settings.Settings$ManageApplicationsActivity",
            "com.android.settings/com.android.settings.applications.ManageApplicationsActivity"
    };
    private static final String[] WIFI = {
            "com.android.settings/com.android.settings.wifi.WifiSettings",
            "com.android.settings/com.android.settings.Settings$WifiSettingsActivity",
            "com.android.settings/com.android.settings.wifi.WifiSettingsActivity"
    };
    private static final String[] BLUETOOTH = {
            "com.android.settings/com.android.settings.bluetooth.BluetoothSettings",
            "com.android.settings/com.android.settings.Settings$BluetoothSettingsActivity",
            "com.android.settings/com.android.settings.bluetooth.BluetoothSettingsActivity",
            "com.android.settings/com.android.settings.Settings$ConnectedDeviceDashboardActivity"
    };
    private static final String[] STORAGE = {
            "com.android.settings/com.android.settings.deviceinfo.StorageSettings",
            "com.android.settings/com.android.settings.Settings$StorageDashboardActivity",
            "com.android.settings/com.android.settings.deviceinfo.Memory"
    };
    private static final String[] SETTINGS_MAIN = {
            "com.android.settings/com.android.settings.Settings",
            "com.android.settings/com.android.settings.SettingsActivity",
            "com.android.settings/com.android.settings.Settings$TopLevelSettingsActivity"
    };
    private static final String[] TETHER_SETTINGS = {
            "com.android.settings/com.android.settings.TetherSettings",
            "com.android.settings/com.android.settings.Settings$TetherSettingsActivity",
            "com.android.settings/com.android.settings.wifi.tether.WifiTetherSettings"
    };
    private static final String[] DEV_SETTINGS = {
            "com.android.settings/com.android.settings.DevelopmentSettings",
            "com.android.settings/com.android.settings.Settings$DevelopmentSettingsDashboardActivity",
            "com.android.settings/com.android.settings.Settings$DevelopmentSettingsActivity"
    };
    private static final String[] TESTING_SETTINGS = {
            "com.android.settings/com.android.settings.TestingSettings",
            "com.android.settings/com.android.settings.RadioInfo"
    };

    private static final String[] CTRL_PKGS = {
            "com.autonavi.amapauto",
            "com.tencent.wecarnavi",
            "com.tencent.wecarspeech",
            "com.tencent.wecarflow"
    };
    private static final String[] CTRL_LABELS = {"高德地图", "腾讯地图车机版", "叮当语音", "爱趣听"};

    private static final float HEADER_H = 22.0f;
    private static final float HEADER_GAP = 8.0f;
    private static final float QUICK_ROW_H = 80.0f;
    private static final float MID_BLOCK_H = 232.0f;
    private static final float BOTTOM_BLOCK_H = 196.0f;
    private static final float SECTION_GAP = 14.0f;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor();
    private final SimpleDateFormat clockFmt = new SimpleDateFormat("yyyy-MM-dd  HH:mm:ss", Locale.US);

    private float scale;
    private int lastLayoutW;
    private int lastLayoutH;
    private FrameLayout rootView;
    private View activeOverlay;

    // 顶栏视图
    private LinearLayout channelBadge;
    private View channelDot;
    private TextView channelText;
    private TextView clockTv;
    private TextView countLabel;

    // 左栏动态状态引用
    private TextView storageQuickSubTv;
    private TextView disableTagTv;
    private TextView disableSubTv;
    private TextView autostartTagTv;
    private TextView autostartSubTv;
    private TextView floatTagTv;
    private TextView floatSubTv;
    private TextView homeCardTagTv;
    private TextView homeCardSubTv;
    private TextView logContentTv;
    private ScrollView logScrollView;

    // 右栏动态状态引用
    private LinearLayout radioCard;
    private TextView radioSubTv;
    private LinearLayout wirelessAdbCard;
    private TextView wirelessAdbTagTv;
    private TextView wirelessAdbSubTv;
    private TextView wirelessAdbBootChip;

    private LinearLayout usbAdbCard;
    private TextView usbAdbTagTv;
    private TextView usbAdbSubTv;
    private TextView usbAdbBootChip;

    private LinearLayout hotspotCard;
    private TextView hotspotTagTv;
    private TextView hotspotSubTv;

    private LinearLayout guardCard;
    private TextView guardTagTv;
    private TextView guardSubTv;

    private LinearLayout btCard;
    private TextView btTagTv;
    private TextView btSubTv;
    private PillSwitch btQuickSwitch;

    private LinearLayout wifiCard;
    private TextView wifiTagTv;
    private TextView wifiSubTv;
    private PillSwitch wifiQuickSwitch;

    private TextView hwSummarySubTv;

    private boolean syncingQuickNet;
    private boolean allowAutoJumpOnce;
    private boolean waitingOverlayPerm;
    private boolean countdownRunning;
    private long endAt;

    private static final class AppCandidate {
        final String pkg;
        final String cls;
        final String label;
        final Drawable icon;
        final boolean highlightMatch;

        AppCandidate(String pkg, String cls, String label, Drawable icon, boolean highlightMatch) {
            this.pkg = pkg;
            this.cls = cls;
            this.label = label;
            this.icon = icon;
            this.highlightMatch = highlightMatch;
        }
    }

    private final Runnable markBootSatisfiedRunnable = new Runnable() {
        @Override
        public void run() {
            bootLaunchSatisfied = true;
        }
    };

    private final Runnable clockTicker = new Runnable() {
        @Override
        public void run() {
            if (clockTv != null) {
                clockTv.setText(clockFmt.format(new Date()));
            }
            handler.postDelayed(this, 1000L);
        }
    };

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!countdownRunning || isFinishing()) {
                return;
            }
            long remain = endAt - System.currentTimeMillis();
            if (remain <= 0) {
                countdownRunning = false;
                hideCountLabel();
                launchFengyun();
            } else {
                int sec = (int) Math.ceil(remain / 1000.0d);
                if (countLabel != null) {
                    countLabel.setText(sec + "s 后进 CarPlay · 点击取消");
                }
                handler.postDelayed(this, 100L);
            }
        }
    };

    private final AppLog.Listener logListener = new AppLog.Listener() {
        @Override
        public void onLogChanged(String fullText) {
            if (logContentTv != null) {
                logContentTv.setText(fullText);
                scrollLogToBottom();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applyFullscreen();
        Intent initIntent = getIntent();
        allowAutoJumpOnce = (initIntent == null || !initIntent.getBooleanExtra("skip_auto_jump", false));
        try {
            Context appCtx = getApplicationContext();
            FloatBubble.app = appCtx;
            AppLog.ensureLoaded(appCtx);
            String logVer = "7.0";
            try {
                String pv = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
                if (pv != null && !pv.isEmpty()) {
                    logVer = pv;
                }
            } catch (Throwable unused) {
            }
            AppLog.i(appCtx, "ui: 打开车机设置 v" + logVer + " (uptime=" + SystemClock.elapsedRealtime() + "ms)");
            buildUi();
            if (UiPrefs.needBackgroundDaemon(this)) {
                KeepAliveService.sync(this);
            }
        } catch (Throwable th) {
            toast("界面初始化失败：" + th.getClass().getSimpleName());
            finish();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.getBooleanExtra("skip_auto_jump", false)) {
            allowAutoJumpOnce = false;
            cancelCountdown();
        } else {
            allowAutoJumpOnce = true;
        }
    }

    private void applyFullscreen() {
        try {
            getWindow().setFlags(1024, 1024);
            getWindow().getDecorView().setSystemUiVisibility(5894);
        } catch (Throwable unused) {
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        applyFullscreen();
        dismissOverlay();
        DisplayMetrics dm = getResources().getDisplayMetrics();
        buildUiForSize(dm.widthPixels, dm.heightPixels);
        refreshAllDashboardAsync();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            applyFullscreen();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        Context appCtx = getApplicationContext();
        FloatBubble.app = appCtx;
        FloatBubble.mainActivityResumed = true;
        FloatBubble.setVisible(false);

        AppLog.setListener(logListener);
        if (logContentTv != null) {
            logContentTv.setText(AppLog.getText(appCtx));
            scrollLogToBottom();
        }

        handler.removeCallbacks(clockTicker);
        handler.post(clockTicker);

        handler.removeCallbacks(markBootSatisfiedRunnable);
        handler.postDelayed(markBootSatisfiedRunnable, 1000L);

        if (waitingOverlayPerm) {
            waitingOverlayPerm = false;
            if (FloatBubble.hasPermission()) {
                KeepAliveService.sync(this);
                FloatBubble.syncVisibilityForCurrentScreen();
                toast("已获得悬浮权限");
            } else {
                UiPrefs.sp(this).edit().putBoolean("float_on", false).apply();
                KeepAliveService.sync(this);
                toast("未授予上层显示权限，悬浮监控未开启");
            }
        }

        updateLocalSummaryViews();
        refreshAllDashboardAsync();

        if (autoJumpEnabled() && allowAutoJumpOnce) {
            allowAutoJumpOnce = false;
            startCountdown();
        } else {
            allowAutoJumpOnce = false;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        AppLog.setListener(null);
        handler.removeCallbacks(clockTicker);
        handler.removeCallbacks(markBootSatisfiedRunnable);
        cancelCountdown();
        FloatBubble.app = getApplicationContext();
        FloatBubble.mainActivityResumed = false;
        if (floatEnabledPref()) {
            FloatBubble.setVisible(true);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        AppLog.setListener(null);
        handler.removeCallbacks(clockTicker);
        handler.removeCallbacks(markBootSatisfiedRunnable);
        cancelCountdown();
        dismissOverlay();
        FloatBubble.mainActivityResumed = false;
        bgExecutor.shutdownNow();
    }

    @Override
    public void onBackPressed() {
        if (activeOverlay != null) {
            dismissOverlay();
            return;
        }
        bootLaunchSatisfied = true;
        super.onBackPressed();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getAction() == MotionEvent.ACTION_DOWN) {
            bootLaunchSatisfied = true;
            cancelCountdown();
        }
        return super.dispatchTouchEvent(ev);
    }

    private int px(float v) {
        return Math.max(1, Math.round(v * scale));
    }

    private int sp(float v) {
        return Math.round(v * scale);
    }

    private void scrollLogToBottom() {
        if (logScrollView != null) {
            logScrollView.post(new Runnable() {
                @Override
                public void run() {
                    if (logScrollView != null) {
                        logScrollView.fullScroll(View.FOCUS_DOWN);
                    }
                }
            });
        }
    }

    // ==================== 响应式双栏 / 单栏仪表盘构建 ====================

    private void buildUi() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        buildUiForSize(dm.widthPixels, dm.heightPixels);
    }

    private void buildUiForSize(int rawW, int rawH) {
        final int sw = rawW > 0 ? rawW : 1280;
        final int sh = rawH > 0 ? rawH : 720;
        lastLayoutW = sw;
        lastLayoutH = sh;

        boolean dualColumn = (sw / (float) sh) >= 1.22f;
        if (dualColumn) {
            scale = Math.max(0.65f, Math.min(sw / 1280.0f, sh / 720.0f));
        } else {
            scale = Math.max(0.72f, Math.min(sw / 640.0f, sh / 720.0f));
        }

        if (rootView == null) {
            rootView = new FrameLayout(this);
            rootView.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                           int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    final int w = right - left;
                    final int h = bottom - top;
                    if (w > 0 && h > 0 && (Math.abs(w - lastLayoutW) > 8 || Math.abs(h - lastLayoutH) > 8)) {
                        rootView.post(new Runnable() {
                            @Override
                            public void run() {
                                if (!isFinishing() && (Math.abs(w - lastLayoutW) > 8 || Math.abs(h - lastLayoutH) > 8)) {
                                    dismissOverlay();
                                    buildUiForSize(w, h);
                                    refreshAllDashboardAsync();
                                }
                            }
                        });
                    }
                }
            });
            setContentView(rootView);
        } else {
            rootView.removeAllViews();
        }

        ImageView bgDecor = new ImageView(this);
        bgDecor.setImageResource(R.drawable.bg_theme);
        bgDecor.setScaleType(ImageView.ScaleType.FIT_END);
        rootView.addView(bgDecor, new FrameLayout.LayoutParams(-1, -1));

        int padH = dualColumn ? Math.max(px(20.0f), Math.round(sw * 0.018f)) : px(18.0f);
        int padV = dualColumn ? Math.max(px(14.0f), Math.round(sh * 0.022f)) : px(16.0f);
        boolean compactTop = (!dualColumn && sw < px(580.0f));

        if (dualColumn && sh >= px(560.0f)) {
            LinearLayout mainContainer = new LinearLayout(this);
            mainContainer.setOrientation(LinearLayout.VERTICAL);
            mainContainer.setPadding(padH, padV, padH, padV);

            mainContainer.addView(buildTopBar(compactTop), new LinearLayout.LayoutParams(-1, px(42.0f)));

            LinearLayout divLine = new LinearLayout(this);
            divLine.setBackgroundColor(0x18FFFFFF);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, 1);
            dlp.topMargin = px(8.0f);
            dlp.bottomMargin = px(10.0f);
            mainContainer.addView(divLine, dlp);

            LinearLayout columns = new LinearLayout(this);
            columns.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams colsLp = new LinearLayout.LayoutParams(-1, 0, 1.0f);

            int colGap = Math.max(px(16.0f), Math.round(sw * 0.015f));
            LinearLayout leftCol = buildLeftColumn(true);
            LinearLayout rightCol = buildRightColumn(true);

            LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, -1, 1.0f);
            leftLp.rightMargin = colGap;
            columns.addView(leftCol, leftLp);

            LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, -1, 1.0f);
            columns.addView(rightCol, rightLp);

            mainContainer.addView(columns, colsLp);
            rootView.addView(mainContainer, new FrameLayout.LayoutParams(-1, -1));
        } else if (dualColumn) {
            ScrollView scrollView = new ScrollView(this);
            scrollView.setFillViewport(true);
            scrollView.setVerticalScrollBarEnabled(false);

            LinearLayout mainContainer = new LinearLayout(this);
            mainContainer.setOrientation(LinearLayout.VERTICAL);
            mainContainer.setPadding(padH, padV, padH, padV);
            mainContainer.addView(buildTopBar(compactTop), new LinearLayout.LayoutParams(-1, px(42.0f)));

            LinearLayout columns = new LinearLayout(this);
            columns.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams colsLp = new LinearLayout.LayoutParams(-1, -2);
            colsLp.topMargin = px(12.0f);

            LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, -2, 1.0f);
            leftLp.rightMargin = px(16.0f);
            columns.addView(buildLeftColumn(false), leftLp);
            columns.addView(buildRightColumn(false), new LinearLayout.LayoutParams(0, -2, 1.0f));

            mainContainer.addView(columns, colsLp);
            scrollView.addView(mainContainer, new FrameLayout.LayoutParams(-1, -2));
            rootView.addView(scrollView, new FrameLayout.LayoutParams(-1, -1));
        } else {
            ScrollView scrollView = new ScrollView(this);
            scrollView.setFillViewport(true);
            scrollView.setVerticalScrollBarEnabled(false);

            LinearLayout singleCol = buildSingleColumnLayout(padH, padV, compactTop);
            scrollView.addView(singleCol, new FrameLayout.LayoutParams(-1, -2));
            rootView.addView(scrollView, new FrameLayout.LayoutParams(-1, -1));
        }

        if (countdownRunning && countLabel != null) {
            countLabel.setVisibility(View.VISIBLE);
        }
        if (logContentTv != null) {
            logContentTv.setText(AppLog.getText(this));
            scrollLogToBottom();
        }
        updateLocalSummaryViews();
    }

    private FrameLayout buildTopBar(boolean compact) {
        FrameLayout barWrap = new FrameLayout(this);

        // 左侧标题 + 通道状态
        LinearLayout leftRow = new LinearLayout(this);
        leftRow.setOrientation(LinearLayout.HORIZONTAL);
        leftRow.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout logoBox = makeIconBadge(R.drawable.ic_car_vector, 0xFFFFFFFF, COLOR_BLUE,
                px(32.0f), px(9.0f), px(18.0f));
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(px(32.0f), px(32.0f));
        logoLp.rightMargin = px(10.0f);
        leftRow.addView(logoBox, logoLp);

        TextView titleView = new TextView(this);
        titleView.setText("车机设置");
        titleView.setTextColor(COLOR_TEXT_PRIMARY);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(21.0f));
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setIncludeFontPadding(false);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(-2, -2);
        titleLp.rightMargin = px(12.0f);
        leftRow.addView(titleView, titleLp);

        channelBadge = new LinearLayout(this);
        channelBadge.setOrientation(LinearLayout.HORIZONTAL);
        channelBadge.setGravity(Gravity.CENTER_VERTICAL);
        channelBadge.setPadding(px(10.0f), px(4.0f), px(10.0f), px(4.0f));

        channelDot = new View(this);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(px(7.0f), px(7.0f));
        dotLp.rightMargin = px(6.0f);
        channelBadge.addView(channelDot, dotLp);

        channelText = new TextView(this);
        channelText.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(13.0f));
        channelText.setIncludeFontPadding(false);
        channelText.setSingleLine(true);
        channelBadge.addView(channelText);
        updateChannelBadge(false, false, true);

        if (!compact) {
            leftRow.addView(channelBadge, new LinearLayout.LayoutParams(-2, -2));
        }

        barWrap.addView(leftRow, new FrameLayout.LayoutParams(-2, -1, Gravity.START | Gravity.CENTER_VERTICAL));

        // 居中实时时间（同款仪表盘顶栏时钟）
        clockTv = new TextView(this);
        clockTv.setText(clockFmt.format(new Date()));
        clockTv.setTextColor(COLOR_TEXT_PRIMARY);
        clockTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(18.0f));
        clockTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        clockTv.setIncludeFontPadding(false);
        if (!compact) {
            barWrap.addView(clockTv, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        }

        // 右侧倒计时 + 版本诊断按钮
        LinearLayout rightRow = new LinearLayout(this);
        rightRow.setOrientation(LinearLayout.HORIZONTAL);
        rightRow.setGravity(Gravity.CENTER_VERTICAL);

        countLabel = new TextView(this);
        countLabel.setTextColor(0xFFFCA5A5);
        countLabel.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(14.0f));
        countLabel.setIncludeFontPadding(false);
        countLabel.setGravity(Gravity.CENTER);
        countLabel.setPadding(px(12.0f), px(5.0f), px(12.0f), px(5.0f));
        countLabel.setBackground(makeRoundedDrawable(0x2EEF4444, 0x77EF4444, px(999.0f)));
        countLabel.setVisibility(View.GONE);
        LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(-2, -2);
        countLp.rightMargin = px(10.0f);
        rightRow.addView(countLabel, countLp);

        String versionName = "7.0";
        try {
            String pkgVer = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            if (pkgVer != null && !pkgVer.isEmpty()) {
                versionName = pkgVer;
            }
        } catch (Exception ignored) {
        }

        LinearLayout verBtn = new LinearLayout(this);
        verBtn.setOrientation(LinearLayout.HORIZONTAL);
        verBtn.setGravity(Gravity.CENTER_VERTICAL);
        verBtn.setPadding(px(12.0f), px(5.0f), px(12.0f), px(5.0f));
        verBtn.setBackground(makeCardBackground(COLOR_CARD_BG, COLOR_CARD_BORDER, px(999.0f), COLOR_RIPPLE));
        verBtn.setClickable(true);
        verBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSystemInfoModal();
            }
        });

        TextView verText = new TextView(this);
        verText.setText("v" + versionName + " · 系统诊断");
        verText.setTextColor(COLOR_TEXT_SECONDARY);
        verText.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(14.0f));
        verText.setIncludeFontPadding(false);
        verBtn.addView(verText);

        rightRow.addView(verBtn, new LinearLayout.LayoutParams(-2, -2));
        barWrap.addView(rightRow, new FrameLayout.LayoutParams(-2, -1, Gravity.END | Gravity.CENTER_VERTICAL));

        return barWrap;
    }

    private LinearLayout buildLeftColumn(boolean elastic) {
        LinearLayout leftCol = new LinearLayout(this);
        leftCol.setOrientation(LinearLayout.VERTICAL);

        // 1. 快捷入口（工程页面 / 系统设置 / 应用存储 / 原生桌面）
        leftCol.addView(makeSectionHeader("快捷入口", COLOR_BLUE, null),
                makeMarginLp(-1, px(HEADER_H), 0, 0, 0, px(HEADER_GAP)));

        LinearLayout quickRow = buildLeftQuickRow();
        leftCol.addView(quickRow, elastic
                ? makeWeightLp(-1, 0, QUICK_ROW_H, 0, 0, 0, px(SECTION_GAP))
                : makeMarginLp(-1, px(QUICK_ROW_H), 0, 0, 0, px(SECTION_GAP)));

        // 2. 应用与悬浮（橙色竖条：停用程序 / 自启动应用 / 悬浮监控）
        leftCol.addView(makeSectionHeader("应用与悬浮", COLOR_AMBER, "点击行展开配置"),
                makeMarginLp(-1, px(HEADER_H), 0, 0, 0, px(HEADER_GAP)));

        LinearLayout appFloatGroup = buildAppAndFloatSection();
        leftCol.addView(appFloatGroup, elastic
                ? makeWeightLp(-1, 0, MID_BLOCK_H, 0, 0, 0, px(SECTION_GAP))
                : makeMarginLp(-1, px(MID_BLOCK_H), 0, 0, 0, px(SECTION_GAP)));

        // 3. 实时运行日志（带清空按钮）
        leftCol.addView(makeSectionHeader("日志", COLOR_BLUE, "开机自启与通道执行记录"),
                makeMarginLp(-1, px(HEADER_H), 0, 0, 0, px(HEADER_GAP)));

        FrameLayout logPanel = buildLogConsoleCard();
        leftCol.addView(logPanel, elastic
                ? makeWeightLp(-1, 0, BOTTOM_BLOCK_H, 0, 0, 0, 0)
                : new LinearLayout.LayoutParams(-1, px(BOTTOM_BLOCK_H)));

        return leftCol;
    }

    private LinearLayout buildRightColumn(boolean elastic) {
        LinearLayout rightCol = new LinearLayout(this);
        rightCol.setOrientation(LinearLayout.VERTICAL);

        // 1. 系统操作与互联（进入 CarPlay / 收音机 / 重启车机）
        rightCol.addView(makeSectionHeader("互联与系统操作", COLOR_BLUE, null),
                makeMarginLp(-1, px(HEADER_H), 0, 0, 0, px(HEADER_GAP)));

        LinearLayout sysOpRow = buildRightSysOpRow();
        rightCol.addView(sysOpRow, elastic
                ? makeWeightLp(-1, 0, QUICK_ROW_H, 0, 0, 0, px(SECTION_GAP))
                : makeMarginLp(-1, px(QUICK_ROW_H), 0, 0, 0, px(SECTION_GAP)));

        // 2. 调试通道（2×2：无线 ADB / 有线 ADB / 车机热点 / 自启守护）
        rightCol.addView(makeSectionHeader("调试通道", COLOR_BLUE, "支持自启勾选"),
                makeMarginLp(-1, px(HEADER_H), 0, 0, 0, px(HEADER_GAP)));

        LinearLayout debugGrid = buildDebugChannelsGrid();
        rightCol.addView(debugGrid, elastic
                ? makeWeightLp(-1, 0, MID_BLOCK_H, 0, 0, 0, px(SECTION_GAP))
                : makeMarginLp(-1, px(MID_BLOCK_H), 0, 0, 0, px(SECTION_GAP)));

        // 3. 蓝牙/WiFi 配置（蓝牙连接 + WiFi 5G/2.4G 连接 + 硬件/网络摘要行）
        rightCol.addView(makeSectionHeader("蓝牙/WiFi 配置", COLOR_BLUE, null),
                makeMarginLp(-1, px(HEADER_H), 0, 0, 0, px(HEADER_GAP)));

        LinearLayout netBlock = buildBtWifiSection();
        rightCol.addView(netBlock, elastic
                ? makeWeightLp(-1, 0, BOTTOM_BLOCK_H, 0, 0, 0, 0)
                : new LinearLayout.LayoutParams(-1, px(BOTTOM_BLOCK_H)));

        return rightCol;
    }

    private LinearLayout buildSingleColumnLayout(int padH, int padV, boolean compactTop) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(padH, padV, padH, padV);

        col.addView(buildTopBar(compactTop), makeMarginLp(-1, px(42.0f), 0, 0, 0, px(14.0f)));

        col.addView(makeSectionHeader("互联与系统操作", COLOR_BLUE, null),
                makeMarginLp(-1, px(HEADER_H), 0, 0, 0, px(HEADER_GAP)));
        col.addView(buildRightSysOpRow(), makeMarginLp(-1, px(82.0f), 0, 0, 0, px(14.0f)));

        col.addView(makeSectionHeader("快捷入口", COLOR_BLUE, null),
                makeMarginLp(-1, px(HEADER_H), 0, 0, 0, px(HEADER_GAP)));
        col.addView(buildLeftQuickRow(), makeMarginLp(-1, px(82.0f), 0, 0, 0, px(14.0f)));

        col.addView(makeSectionHeader("应用与悬浮", COLOR_AMBER, null),
                makeMarginLp(-1, px(HEADER_H), 0, 0, 0, px(HEADER_GAP)));
        col.addView(buildAppAndFloatSection(), makeMarginLp(-1, px(264.0f), 0, 0, 0, px(14.0f)));

        col.addView(makeSectionHeader("调试通道", COLOR_BLUE, null),
                makeMarginLp(-1, px(HEADER_H), 0, 0, 0, px(HEADER_GAP)));
        col.addView(buildDebugChannelsGrid(), makeMarginLp(-1, px(216.0f), 0, 0, 0, px(14.0f)));

        col.addView(makeSectionHeader("蓝牙/WiFi 配置", COLOR_BLUE, null),
                makeMarginLp(-1, px(HEADER_H), 0, 0, 0, px(HEADER_GAP)));
        col.addView(buildBtWifiSection(), makeMarginLp(-1, px(210.0f), 0, 0, 0, px(14.0f)));

        col.addView(makeSectionHeader("日志", COLOR_BLUE, null),
                makeMarginLp(-1, px(HEADER_H), 0, 0, 0, px(HEADER_GAP)));
        col.addView(buildLogConsoleCard(), new LinearLayout.LayoutParams(-1, px(200.0f)));
        return col;
    }

    // ==================== 左栏组件构建 ====================

    private LinearLayout buildLeftQuickRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        // 1. 工程页面
        LinearLayout engCard = makeCompactQuickTile(
                R.drawable.ic_engineering, 0xFFE2E8F0, "工程页面", "测试 / 诊断", null,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openEngineeringModal();
                    }
                }, null);
        row.addView(engCard, makeWeightLp(0, -1, 1.0f, 0, 0, px(10.0f), 0));

        // 2. 系统设置
        LinearLayout setCard = makeCompactQuickTile(
                R.drawable.ic_settings, 0xFF93C5FD, "系统设置", "安卓设置页", null,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        open(SETTINGS_MAIN, Settings.ACTION_SETTINGS, "系统设置");
                    }
                }, null);
        row.addView(setCard, makeWeightLp(0, -1, 1.0f, 0, 0, px(10.0f), 0));

        // 3. 应用 / 存储（实时容量 + 点击选择应用管理或存储空间）
        TextView[] storageSubOut = new TextView[1];
        LinearLayout appStoreCard = makeCompactQuickTile(
                R.drawable.ic_storage, 0xFFFCD34D, "应用/存储", "读取容量...", storageSubOut,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openAppsAndStorageModal();
                    }
                },
                new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        open(APP_MANAGER, Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS, "应用管理");
                        return true;
                    }
                });
        storageQuickSubTv = storageSubOut[0];
        row.addView(appStoreCard, makeWeightLp(0, -1, 1.05f, 0, 0, px(10.0f), 0));

        // 4. 原生桌面（单击回桌面，长按选默认桌面）
        LinearLayout homeCard = makeCompactQuickTile(
                R.drawable.ic_desktop, 0xFFA5F3FC, "原生桌面", "安卓/车机桌面", null,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        bootLaunchSatisfied = true;
                        if (!NavBarOverlay.goCarHome(MainActivity.this)) {
                            moveTaskToBack(true);
                        }
                    }
                },
                new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        openHomeLauncherPickerModal();
                        return true;
                    }
                });
        row.addView(homeCard, makeWeightLp(0, -1, 1.0f, 0, 0, 0, 0));

        return row;
    }

    private LinearLayout buildAppAndFloatSection() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        // 行 1：停用程序
        TextView[] disRefs = new TextView[2];
        LinearLayout disableRow = makeWideChevronCard(
                R.drawable.ic_block, 0xFFE2E8F0, "停用程序", "检测中...", "正在读取预装状态...",
                disRefs, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openDisableAppsModal();
                    }
                });
        disableTagTv = disRefs[0];
        disableSubTv = disRefs[1];
        box.addView(disableRow, makeWeightLp(-1, 0, 1.0f, 0, 0, 0, px(9.0f)));

        // 行 2：自启动应用
        TextView[] autoRefs = new TextView[2];
        LinearLayout autoRow = makeWideChevronCard(
                R.drawable.ic_boot, 0xFFC4B5FD, "自启动应用", "未启用", "未选择应用",
                autoRefs, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openAutostartModal();
                    }
                });
        autostartTagTv = autoRefs[0];
        autostartSubTv = autoRefs[1];
        box.addView(autoRow, makeWeightLp(-1, 0, 1.0f, 0, 0, 0, px(9.0f)));

        // 行 3：悬浮监控
        TextView[] floatRefs = new TextView[2];
        LinearLayout floatRow = makeWideChevronCard(
                R.drawable.ic_gauge, 0xFF86EFAC, "悬浮监控", "未开启", "大小 100% | 透明度 100%",
                floatRefs, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openFloatMonitorModal();
                    }
                });
        floatTagTv = floatRefs[0];
        floatSubTv = floatRefs[1];
        box.addView(floatRow, makeWeightLp(-1, 0, 1.0f, 0, 0, 0, px(8.0f)));

        // 行 4：桌面卡片（丰云→CarPlay / 爱趣听→CarPlay音乐 + 媒体桥接检测）
        TextView[] hcRefs = new TextView[2];
        LinearLayout hcRow = makeWideChevronCard(
                R.drawable.ic_desktop, 0xFF67E8F9, "桌面卡片", "检测中...", "原厂双卡片替换与媒体桥接",
                hcRefs, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openHomeCardModal();
                    }
                });
        homeCardTagTv = hcRefs[0];
        homeCardSubTv = hcRefs[1];
        box.addView(hcRow, makeWeightLp(-1, 0, 1.0f, 0, 0, 0, 0));

        return box;
    }

    private FrameLayout buildLogConsoleCard() {
        FrameLayout wrap = new FrameLayout(this);
        wrap.setBackground(makeRoundedDrawable(0xE00B111A, COLOR_CARD_BORDER, px(16.0f)));
        wrap.setPadding(px(14.0f), px(10.0f), px(14.0f), px(10.0f));

        logScrollView = new ScrollView(this);
        logScrollView.setVerticalScrollBarEnabled(true);

        logContentTv = new TextView(this);
        logContentTv.setText(AppLog.getText(this));
        logContentTv.setTextColor(0xFF94A3B8);
        logContentTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(12.5f));
        logContentTv.setTypeface(Typeface.MONOSPACE);
        logContentTv.setLineSpacing(px(3.0f), 1.0f);
        logContentTv.setPadding(0, 0, px(60.0f), 0);
        logScrollView.addView(logContentTv, new FrameLayout.LayoutParams(-1, -2));

        wrap.addView(logScrollView, new FrameLayout.LayoutParams(-1, -1));

        TextView clearBtn = new TextView(this);
        clearBtn.setText("清空");
        clearBtn.setTextColor(COLOR_TEXT_PRIMARY);
        clearBtn.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(13.0f));
        clearBtn.setTypeface(Typeface.DEFAULT_BOLD);
        clearBtn.setGravity(Gravity.CENTER);
        clearBtn.setIncludeFontPadding(false);
        clearBtn.setPadding(px(12.0f), px(5.0f), px(12.0f), px(5.0f));
        clearBtn.setBackground(makeCardBackground(0xCC1E293B, 0x38FFFFFF, px(10.0f), COLOR_RIPPLE));
        clearBtn.setClickable(true);
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AppLog.clear(MainActivity.this);
                toast("运行日志已清空");
            }
        });
        FrameLayout.LayoutParams cLp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        wrap.addView(clearBtn, cLp);

        return wrap;
    }

    // ==================== 右栏组件构建 ====================

    private LinearLayout buildRightSysOpRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        // 1. 进入 CarPlay（翠绿醒目主卡）
        LinearLayout carPlayCard = new LinearLayout(this);
        carPlayCard.setOrientation(LinearLayout.HORIZONTAL);
        carPlayCard.setGravity(Gravity.CENTER_VERTICAL);
        carPlayCard.setPadding(px(12.0f), 0, px(10.0f), 0);
        GradientDrawable cpGrad = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0xDD16A34A, 0xDD15803D}
        );
        cpGrad.setCornerRadius(px(16.0f));
        cpGrad.setStroke(Math.max(1, px(1.4f)), 0x994ADE80);
        carPlayCard.setBackground(wrapRipple(cpGrad, 0x40FFFFFF));
        carPlayCard.setClickable(true);
        carPlayCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchFengyun();
            }
        });

        ImageView cpIcon = new ImageView(this);
        cpIcon.setImageResource(R.drawable.ic_carplay_green);
        cpIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams cpIconLp = new LinearLayout.LayoutParams(px(40.0f), px(40.0f));
        cpIconLp.rightMargin = px(10.0f);
        carPlayCard.addView(cpIcon, cpIconLp);

        LinearLayout cpText = new LinearLayout(this);
        cpText.setOrientation(LinearLayout.VERTICAL);
        TextView cpTitle = new TextView(this);
        cpTitle.setText("进入 CarPlay");
        cpTitle.setTextColor(0xFFFFFFFF);
        cpTitle.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(17.5f));
        cpTitle.setTypeface(Typeface.DEFAULT_BOLD);
        cpTitle.setIncludeFontPadding(false);
        cpTitle.setSingleLine(true);
        cpText.addView(cpTitle);

        TextView cpSub = new TextView(this);
        cpSub.setText("丰云悦享互联");
        cpSub.setTextColor(0xFFDCFCE7);
        cpSub.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(12.5f));
        cpSub.setIncludeFontPadding(false);
        cpSub.setSingleLine(true);
        LinearLayout.LayoutParams cpsLp = new LinearLayout.LayoutParams(-2, -2);
        cpsLp.topMargin = px(3.0f);
        cpText.addView(cpSub, cpsLp);
        carPlayCard.addView(cpText, new LinearLayout.LayoutParams(0, -2, 1.0f));

        row.addView(carPlayCard, makeWeightLp(0, -1, 1.22f, 0, 0, px(10.0f), 0));

        // 2. 切换广播（支持先锋 MediaController 物理切源 + 401 焦点协同释放，长按打开广播音源配置/采集）
        TextView[] radioOut = new TextView[1];
        radioCard = makeCompactQuickTile(
                R.drawable.ic_radio, COLOR_ORANGE, "切换广播", "检测音源中...", radioOut,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        handleRadioClick();
                    }
                },
                new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        openPioneerRadioModal();
                        return true;
                    }
                });
        radioSubTv = radioOut[0];
        row.addView(radioCard, makeWeightLp(0, -1, 1.05f, 0, 0, px(10.0f), 0));

        // 3. 重启车机（软重启框架 / 冷重启车机）
        LinearLayout rebootCard = makeCompactQuickTile(
                R.drawable.ic_power_reboot, 0xFFFCA5A5, "重启车机", "重启框架 / 车机", null,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        confirmReboot();
                    }
                }, null);
        rebootCard.setBackground(makeCardBackground(0x22EF4444, 0x55EF4444, px(16.0f), COLOR_RIPPLE_RED));
        row.addView(rebootCard, makeWeightLp(0, -1, 1.0f, 0, 0, 0, 0));

        return row;
    }

    private LinearLayout buildDebugChannelsGrid() {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);

        // 第 1 行：无线 ADB | 有线 ADB
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);

        TextView[] wRefs = new TextView[3];
        wirelessAdbCard = makeDebugChannelCard(
                R.drawable.ic_terminal, "无线 ADB", "检测中", "正在检测端口...", true, wRefs,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        toggleWirelessAdb();
                    }
                },
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        boolean next = !UiPrefs.isWirelessAdbBoot(MainActivity.this);
                        UiPrefs.sp(MainActivity.this).edit().putBoolean("wireless_adb_boot", next).apply();
                        KeepAliveService.sync(MainActivity.this);
                        AppLog.i(MainActivity.this, "wireless_adb: 开机自启已设为 " + next);
                        updateBootChipStyle(wirelessAdbBootChip, next);
                        toast(next ? "已勾选：无线 ADB 开机自启" : "已取消无线 ADB 自启");
                    }
                });
        wirelessAdbTagTv = wRefs[0];
        wirelessAdbSubTv = wRefs[1];
        wirelessAdbBootChip = wRefs[2];
        row1.addView(wirelessAdbCard, makeWeightLp(0, -1, 1.0f, 0, 0, px(10.0f), 0));

        TextView[] uRefs = new TextView[3];
        usbAdbCard = makeDebugChannelCard(
                R.drawable.ic_usb, "有线 ADB", "检测中", "正在检测 USB...", true, uRefs,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        toggleUsbAdb();
                    }
                },
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        boolean next = !UiPrefs.isUsbAdbBoot(MainActivity.this);
                        UiPrefs.sp(MainActivity.this).edit().putBoolean("usb_adb_boot", next).apply();
                        KeepAliveService.sync(MainActivity.this);
                        AppLog.i(MainActivity.this, "usb_adb: 开机自启已设为 " + next);
                        updateBootChipStyle(usbAdbBootChip, next);
                        toast(next ? "已勾选：有线 ADB 开机自启" : "已取消有线 ADB 自启");
                    }
                });
        usbAdbTagTv = uRefs[0];
        usbAdbSubTv = uRefs[1];
        usbAdbBootChip = uRefs[2];
        row1.addView(usbAdbCard, makeWeightLp(0, -1, 1.0f, 0, 0, 0, 0));

        grid.addView(row1, makeWeightLp(-1, 0, 1.0f, 0, 0, 0, px(10.0f)));

        // 第 2 行：车机热点 | 无障碍自启守护
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);

        TextView[] hRefs = new TextView[3];
        hotspotCard = makeDebugChannelCard(
                R.drawable.ic_hotspot, "车机热点", "2.4G", "检测热点状态...", false, hRefs,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        toggleHotspot();
                    }
                }, null);
        hotspotCard.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                open(TETHER_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS, "热点与网络共享设置");
                return true;
            }
        });
        hotspotTagTv = hRefs[0];
        hotspotSubTv = hRefs[1];
        row2.addView(hotspotCard, makeWeightLp(0, -1, 1.0f, 0, 0, px(10.0f), 0));

        TextView[] gRefs = new TextView[3];
        guardCard = makeDebugChannelCard(
                R.drawable.ic_float, "无障碍守护", "检测中", "系统级开机与悬浮球守护", false, gRefs,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        repairAccessibilityGuard();
                    }
                }, null);
        guardTagTv = gRefs[0];
        guardSubTv = gRefs[1];
        row2.addView(guardCard, makeWeightLp(0, -1, 1.0f, 0, 0, 0, 0));

        grid.addView(row2, makeWeightLp(-1, 0, 1.0f, 0, 0, 0, 0));
        return grid;
    }

    private LinearLayout buildBtWifiSection() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);

        // 蓝牙连接卡片
        btQuickSwitch = new PillSwitch(this);
        btQuickSwitch.setOnCheckedChangeListener(new PillSwitch.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(PillSwitch view, final boolean isChecked) {
                if (syncingQuickNet) {
                    return;
                }
                bgExecutor.execute(new Runnable() {
                    @Override
                    public void run() {
                        AppControl.setBluetoothEnabled(MainActivity.this, isChecked);
                        handler.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                refreshAllDashboardAsync();
                            }
                        }, 600L);
                    }
                });
            }
        });
        TextView[] btRefs = new TextView[2];
        btCard = makeNetSwitchCard(R.drawable.ic_bluetooth, "蓝牙连接", "检测中", "点击进入配对页",
                btQuickSwitch, btRefs, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        open(BLUETOOTH, Settings.ACTION_BLUETOOTH_SETTINGS, "蓝牙连接");
                    }
                });
        btTagTv = btRefs[0];
        btSubTv = btRefs[1];
        topRow.addView(btCard, makeWeightLp(0, -1, 1.0f, 0, 0, px(10.0f), 0));

        // WiFi 连接卡片（含 5G / 2.4G 频段识别）
        wifiQuickSwitch = new PillSwitch(this);
        wifiQuickSwitch.setOnCheckedChangeListener(new PillSwitch.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(PillSwitch view, final boolean isChecked) {
                if (syncingQuickNet) {
                    return;
                }
                bgExecutor.execute(new Runnable() {
                    @Override
                    public void run() {
                        AppControl.setWifiEnabled(MainActivity.this, isChecked);
                        handler.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                refreshAllDashboardAsync();
                            }
                        }, 700L);
                    }
                });
            }
        });
        TextView[] wfRefs = new TextView[2];
        wifiCard = makeNetSwitchCard(R.drawable.ic_wifi, "WiFi 连接", "检测中", "正在读取频段...",
                wifiQuickSwitch, wfRefs, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        open(WIFI, Settings.ACTION_WIFI_SETTINGS, "Wi-Fi 设置");
                    }
                });
        wifiTagTv = wfRefs[0];
        wifiSubTv = wfRefs[1];
        topRow.addView(wifiCard, makeWeightLp(0, -1, 1.0f, 0, 0, 0, 0));

        box.addView(topRow, makeWeightLp(-1, 0, 1.15f, 0, 0, 0, px(10.0f)));

        // 底部硬件与蓝牙/WiFi配置摘要行
        TextView[] hwRefs = new TextView[2];
        LinearLayout hwRow = makeWideChevronCard(
                R.drawable.ic_tune, 0xFF93C5FD, "蓝牙/WiFi 与硬件配置", "", "正在读取车机底层属性...",
                hwRefs, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openSystemInfoModal();
                    }
                });
        hwSummarySubTv = hwRefs[1];
        box.addView(hwRow, makeWeightLp(-1, 0, 0.85f, 0, 0, 0, 0));

        return box;
    }

    // ==================== 通用卡片构造器 ====================

    private LinearLayout makeSectionHeader(String title, int barColor, String rightHint) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        View bar = new View(this);
        bar.setBackground(makeRoundedDrawable(barColor, 0, px(2.0f)));
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(px(3.5f), px(14.0f));
        barLp.rightMargin = px(7.0f);
        row.addView(bar, barLp);

        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextColor(COLOR_TEXT_PRIMARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(15.5f));
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setIncludeFontPadding(false);
        row.addView(tv, new LinearLayout.LayoutParams(0, -2, 1.0f));

        if (rightHint != null) {
            TextView hint = new TextView(this);
            hint.setText(rightHint);
            hint.setTextColor(COLOR_TEXT_MUTED);
            hint.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(12.5f));
            hint.setIncludeFontPadding(false);
            row.addView(hint);
        }
        return row;
    }

    private LinearLayout makeCompactQuickTile(int iconRes, int iconTint, String title, String sub,
                                              TextView[] subOut, View.OnClickListener click,
                                              View.OnLongClickListener longClick) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(px(11.0f), 0, px(9.0f), 0);
        card.setBackground(makeCardBackground(COLOR_CARD_BG, COLOR_CARD_BORDER, px(16.0f), COLOR_RIPPLE));
        card.setClickable(true);
        card.setOnClickListener(click);
        if (longClick != null) {
            card.setOnLongClickListener(longClick);
        }

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(iconTint, PorterDuff.Mode.SRC_IN);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(px(24.0f), px(24.0f));
        iLp.rightMargin = px(9.0f);
        card.addView(icon, iLp);

        LinearLayout tb = new LinearLayout(this);
        tb.setOrientation(LinearLayout.VERTICAL);

        TextView tTv = new TextView(this);
        tTv.setText(title);
        tTv.setTextColor(COLOR_TEXT_PRIMARY);
        tTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(16.5f));
        tTv.setTypeface(Typeface.DEFAULT_BOLD);
        tTv.setIncludeFontPadding(false);
        tTv.setSingleLine(true);
        tTv.setEllipsize(TextUtils.TruncateAt.END);
        tb.addView(tTv);

        TextView sTv = new TextView(this);
        sTv.setText(sub);
        sTv.setTextColor(COLOR_TEXT_SECONDARY);
        sTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(12.0f));
        sTv.setIncludeFontPadding(false);
        sTv.setSingleLine(true);
        sTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(-2, -2);
        sLp.topMargin = px(3.0f);
        tb.addView(sTv, sLp);
        if (subOut != null && subOut.length > 0) {
            subOut[0] = sTv;
        }

        card.addView(tb, new LinearLayout.LayoutParams(0, -2, 1.0f));
        return card;
    }

    private LinearLayout makeWideChevronCard(int iconRes, int iconTint, String title, String tag,
                                             String sub, TextView[] outRefs, View.OnClickListener click) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(px(14.0f), 0, px(12.0f), 0);
        card.setBackground(makeCardBackground(COLOR_CARD_BG, COLOR_CARD_BORDER, px(16.0f), COLOR_RIPPLE));
        card.setClickable(true);
        card.setOnClickListener(click);

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(iconTint, PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(px(23.0f), px(23.0f));
        iLp.rightMargin = px(12.0f);
        card.addView(icon, iLp);

        LinearLayout tb = new LinearLayout(this);
        tb.setOrientation(LinearLayout.VERTICAL);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tTv = new TextView(this);
        tTv.setText(title);
        tTv.setTextColor(COLOR_TEXT_PRIMARY);
        tTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(17.0f));
        tTv.setTypeface(Typeface.DEFAULT_BOLD);
        tTv.setIncludeFontPadding(false);
        tTv.setSingleLine(true);
        titleRow.addView(tTv);

        TextView tagTv = new TextView(this);
        tagTv.setText(tag);
        tagTv.setTextColor(COLOR_TEXT_SECONDARY);
        tagTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(12.5f));
        tagTv.setIncludeFontPadding(false);
        tagTv.setSingleLine(true);
        LinearLayout.LayoutParams tgLp = new LinearLayout.LayoutParams(-2, -2);
        tgLp.leftMargin = px(8.0f);
        titleRow.addView(tagTv, tgLp);
        tb.addView(titleRow);

        TextView sTv = new TextView(this);
        sTv.setText(sub);
        sTv.setTextColor(COLOR_TEXT_SECONDARY);
        sTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(12.5f));
        sTv.setIncludeFontPadding(false);
        sTv.setSingleLine(true);
        sTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(-2, -2);
        sLp.topMargin = px(3.0f);
        tb.addView(sTv, sLp);

        if (outRefs != null && outRefs.length >= 2) {
            outRefs[0] = tagTv;
            outRefs[1] = sTv;
        }

        card.addView(tb, new LinearLayout.LayoutParams(0, -2, 1.0f));

        FrameLayout circleArrow = new FrameLayout(this);
        circleArrow.setBackground(makeRoundedDrawable(0x18FFFFFF, 0x1EFFFFFF, px(999.0f)));
        ImageView chev = new ImageView(this);
        chev.setImageResource(R.drawable.ic_chevron_right);
        chev.setColorFilter(COLOR_TEXT_SECONDARY, PorterDuff.Mode.SRC_IN);
        circleArrow.addView(chev, new FrameLayout.LayoutParams(px(16.0f), px(16.0f), Gravity.CENTER));
        card.addView(circleArrow, new LinearLayout.LayoutParams(px(30.0f), px(30.0f)));

        return card;
    }

    private LinearLayout makeDebugChannelCard(int iconRes, String title, String tag, String sub,
                                              boolean withBootChip, TextView[] outRefs,
                                              View.OnClickListener cardClick,
                                              View.OnClickListener bootChipClick) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(px(12.0f), 0, px(10.0f), 0);
        card.setBackground(makeCardBackground(COLOR_CARD_BG, COLOR_CARD_BORDER, px(16.0f), COLOR_RIPPLE));
        card.setClickable(true);
        card.setOnClickListener(cardClick);

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(0xFFE2E8F0, PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(px(22.0f), px(22.0f));
        iLp.rightMargin = px(10.0f);
        card.addView(icon, iLp);

        LinearLayout tb = new LinearLayout(this);
        tb.setOrientation(LinearLayout.VERTICAL);

        LinearLayout tr = new LinearLayout(this);
        tr.setOrientation(LinearLayout.HORIZONTAL);
        tr.setGravity(Gravity.CENTER_VERTICAL);

        TextView tTv = new TextView(this);
        tTv.setText(title);
        tTv.setTextColor(COLOR_TEXT_PRIMARY);
        tTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(16.5f));
        tTv.setTypeface(Typeface.DEFAULT_BOLD);
        tTv.setIncludeFontPadding(false);
        tTv.setSingleLine(true);
        tr.addView(tTv);

        TextView tagTv = new TextView(this);
        tagTv.setText(tag);
        tagTv.setTextColor(COLOR_TEXT_SECONDARY);
        tagTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(12.0f));
        tagTv.setIncludeFontPadding(false);
        tagTv.setSingleLine(true);
        LinearLayout.LayoutParams tgLp = new LinearLayout.LayoutParams(-2, -2);
        tgLp.leftMargin = px(6.0f);
        tr.addView(tagTv, tgLp);
        tb.addView(tr);

        TextView sTv = new TextView(this);
        sTv.setText(sub);
        sTv.setTextColor(COLOR_TEXT_SECONDARY);
        sTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(12.0f));
        sTv.setIncludeFontPadding(false);
        sTv.setSingleLine(true);
        sTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(-2, -2);
        sLp.topMargin = px(4.0f);
        tb.addView(sTv, sLp);

        card.addView(tb, new LinearLayout.LayoutParams(0, -2, 1.0f));

        if (outRefs != null && outRefs.length >= 2) {
            outRefs[0] = tagTv;
            outRefs[1] = sTv;
        }

        if (withBootChip) {
            TextView bootChip = new TextView(this);
            bootChip.setText("自启");
            bootChip.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(12.0f));
            bootChip.setTypeface(Typeface.DEFAULT_BOLD);
            bootChip.setGravity(Gravity.CENTER);
            bootChip.setIncludeFontPadding(false);
            bootChip.setPadding(px(8.0f), px(5.0f), px(8.0f), px(5.0f));
            bootChip.setClickable(true);
            bootChip.setOnClickListener(bootChipClick);
            updateBootChipStyle(bootChip, false);
            LinearLayout.LayoutParams bcLp = new LinearLayout.LayoutParams(-2, -2);
            bcLp.leftMargin = px(6.0f);
            card.addView(bootChip, bcLp);
            if (outRefs != null && outRefs.length >= 3) {
                outRefs[2] = bootChip;
            }
        } else {
            FrameLayout circleArrow = new FrameLayout(this);
            circleArrow.setBackground(makeRoundedDrawable(0x18FFFFFF, 0x1EFFFFFF, px(999.0f)));
            ImageView chev = new ImageView(this);
            chev.setImageResource(R.drawable.ic_chevron_right);
            chev.setColorFilter(COLOR_TEXT_SECONDARY, PorterDuff.Mode.SRC_IN);
            circleArrow.addView(chev, new FrameLayout.LayoutParams(px(15.0f), px(15.0f), Gravity.CENTER));
            card.addView(circleArrow, new LinearLayout.LayoutParams(px(28.0f), px(28.0f)));
        }

        return card;
    }

    private LinearLayout makeNetSwitchCard(int iconRes, String title, String tag, String sub,
                                           PillSwitch sw, TextView[] outRefs, View.OnClickListener click) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(px(12.0f), 0, px(11.0f), 0);
        card.setBackground(makeCardBackground(COLOR_CARD_BG, COLOR_CARD_BORDER, px(16.0f), COLOR_RIPPLE));
        card.setClickable(true);
        card.setOnClickListener(click);

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(0xFFE2E8F0, PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(px(22.0f), px(22.0f));
        iLp.rightMargin = px(10.0f);
        card.addView(icon, iLp);

        LinearLayout tb = new LinearLayout(this);
        tb.setOrientation(LinearLayout.VERTICAL);

        LinearLayout tr = new LinearLayout(this);
        tr.setOrientation(LinearLayout.HORIZONTAL);
        tr.setGravity(Gravity.CENTER_VERTICAL);

        TextView tTv = new TextView(this);
        tTv.setText(title);
        tTv.setTextColor(COLOR_TEXT_PRIMARY);
        tTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(16.5f));
        tTv.setTypeface(Typeface.DEFAULT_BOLD);
        tTv.setIncludeFontPadding(false);
        tTv.setSingleLine(true);
        tr.addView(tTv);

        TextView tagTv = new TextView(this);
        tagTv.setText(tag);
        tagTv.setTextColor(COLOR_TEXT_SECONDARY);
        tagTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(12.0f));
        tagTv.setIncludeFontPadding(false);
        tagTv.setSingleLine(true);
        LinearLayout.LayoutParams tgLp = new LinearLayout.LayoutParams(-2, -2);
        tgLp.leftMargin = px(6.0f);
        tr.addView(tagTv, tgLp);
        tb.addView(tr);

        TextView sTv = new TextView(this);
        sTv.setText(sub);
        sTv.setTextColor(COLOR_TEXT_SECONDARY);
        sTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(12.0f));
        sTv.setIncludeFontPadding(false);
        sTv.setSingleLine(true);
        sTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(-2, -2);
        sLp.topMargin = px(4.0f);
        tb.addView(sTv, sLp);

        if (outRefs != null && outRefs.length >= 2) {
            outRefs[0] = tagTv;
            outRefs[1] = sTv;
        }

        card.addView(tb, new LinearLayout.LayoutParams(0, -2, 1.0f));
        card.addView(sw, new LinearLayout.LayoutParams(px(46.0f), px(26.0f)));
        return card;
    }

    private void updateBootChipStyle(TextView chip, boolean checked) {
        if (chip == null) {
            return;
        }
        chip.setText(checked ? "✓ 自启" : "□ 自启");
        chip.setTextColor(checked ? 0xFFFFFFFF : COLOR_TEXT_SECONDARY);
        chip.setBackground(makeCardBackground(
                checked ? 0xCC7C3AED : 0x1AFFFFFF,
                checked ? 0xCCA78BFA : 0x26FFFFFF,
                px(8.0f), COLOR_RIPPLE));
    }

    private void applyHighlightCardBorder(LinearLayout card, boolean activeGreen) {
        if (card == null) {
            return;
        }
        card.setBackground(makeCardBackground(
                activeGreen ? COLOR_GREEN_BG : COLOR_CARD_BG,
                activeGreen ? COLOR_GREEN_BORDER : COLOR_CARD_BORDER,
                px(16.0f), COLOR_RIPPLE));
    }

    // ==================== 状态刷新与数据汇总 ====================

    private void updateLocalSummaryViews() {
        // 1. 自启动应用汇总
        boolean bootOn = UiPrefs.isBootStart(this);
        boolean autoCp = autoJumpEnabled();
        String targetPkg = UiPrefs.getAutostartPkg(this);
        String targetLabel = UiPrefs.getAutostartLabel(this);

        if (autostartTagTv != null) {
            boolean anyOn = bootOn || autoCp;
            autostartTagTv.setText(anyOn ? "已启用" : "未启用");
            autostartTagTv.setTextColor(anyOn ? COLOR_GREEN_LIGHT : COLOR_TEXT_MUTED);
        }
        if (autostartSubTv != null) {
            StringBuilder sb = new StringBuilder();
            if (bootOn) {
                if (!targetPkg.isEmpty() && !targetPkg.equals(getPackageName())) {
                    sb.append("开机直接拉起: ").append(targetLabel.isEmpty() ? targetPkg : targetLabel);
                } else {
                    sb.append("开机/唤醒拉起: 车机设置主界面");
                }
            } else {
                sb.append("开机不弹主界面");
            }
            if (autoCp) {
                sb.append(" | 打开 ").append(autoJumpSec()).append("s 自动进 CarPlay");
            }
            autostartSubTv.setText(sb.toString());
            autostartSubTv.setTextColor((bootOn || autoCp) ? COLOR_GREEN_LIGHT : COLOR_TEXT_SECONDARY);
        }

        // 2. 悬浮监控汇总
        boolean fOn = floatEnabledPref();
        if (floatTagTv != null) {
            floatTagTv.setText(fOn ? "已开启" : "未开启");
            floatTagTv.setTextColor(fOn ? COLOR_GREEN_LIGHT : COLOR_TEXT_MUTED);
        }
        if (floatSubTv != null) {
            String summary = "大小 " + FloatBubble.currentPercent() + "% | 透明度 "
                    + FloatBubble.currentAlphaPercent() + "% | "
                    + (FloatBubble.isLocked() ? "已锁定位置" : "可拖动") + " | "
                    + (FloatBubble.showInApp() ? "应用内显示" : "主界面隐藏");
            floatSubTv.setText(summary);
            floatSubTv.setTextColor(fOn ? COLOR_GREEN_LIGHT : COLOR_TEXT_SECONDARY);
        }

        // 3. 收音机与 ADB 自启勾选
        updateRadioSubtitle();
        updateBootChipStyle(wirelessAdbBootChip, UiPrefs.isWirelessAdbBoot(this));
        updateBootChipStyle(usbAdbBootChip, UiPrefs.isUsbAdbBoot(this));
    }

    private void refreshAllDashboardAsync() {
        final Context appCtx = getApplicationContext();
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final boolean channelOk = AppControl.channelReady();
                final boolean a11yOk = AppControl.isAccessibilityEnabled(appCtx);
                final int[] ctrlStates = new int[CTRL_PKGS.length];
                for (int i = 0; i < CTRL_PKGS.length; i++) {
                    ctrlStates[i] = AppControl.state(appCtx, CTRL_PKGS[i]);
                }

                final String storageText = queryStorageSummary();
                final boolean wAdbOn = AppControl.isWirelessAdbEnabled();
                final String ip = AppControl.getDeviceIpv4(appCtx);

                final boolean uAdbOn = AppControl.isUsbAdbEnabled();
                final String usbDetail = AppControl.getUsbStatusDetail();

                final boolean apOn = AppControl.isHotspotEnabled(appCtx);
                final String apBandSsid = AppControl.getHotspotBandAndSsid(appCtx);

                final boolean btOn = AppControl.isBluetoothEnabled();
                final boolean wfOn = AppControl.isWifiEnabled(appCtx);
                final String wfDetail = AppControl.getWifiDetailSummary(appCtx);
                final String hwSummary = AppControl.getHardwareConfigSummary(appCtx);

                final boolean mcOk = PioneerRadioBridge.isControllerAvailable();
                final int curAudioSrc = mcOk ? PioneerRadioBridge.getCurSource() : -1;
                final int effFmId = PioneerRadioBridge.resolveEffectiveFmSourceId(appCtx);

                final boolean homeCardMounted = HomeCardMod.isMounted();
                final boolean homeCardBoot = UiPrefs.isHomeCardBoot(appCtx);
                final int bridgeSt = HomeCardMod.getBridgeStatus(appCtx);

                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || (Build.VERSION.SDK_INT >= 17 && isDestroyed())) {
                            return;
                        }
                        updateChannelBadge(channelOk, a11yOk, false);
                        if (storageQuickSubTv != null) {
                            storageQuickSubTv.setText(storageText);
                        }

                        // 原车广播物理音源状态
                        if (mcOk && radioSubTv != null) {
                            boolean onFm = (effFmId >= 0 && curAudioSrc == effFmId);
                            applyHighlightCardBorder(radioCard, onFm);
                            if (onFm) {
                                radioSubTv.setText("广播中(源" + curAudioSrc + ")·长按配置");
                                radioSubTv.setTextColor(COLOR_GREEN_LIGHT);
                            } else if (effFmId >= 0) {
                                String curTag = (curAudioSrc == PioneerRadioBridge.SOURCE_ONLINE_MEDIA)
                                        ? "媒体300"
                                        : ("源" + curAudioSrc);
                                radioSubTv.setText(curTag + " → 点切源" + effFmId);
                                radioSubTv.setTextColor(COLOR_TEXT_SECONDARY);
                            } else {
                                String curTag = (curAudioSrc == PioneerRadioBridge.SOURCE_ONLINE_MEDIA)
                                        ? "当前300"
                                        : ("当前源" + curAudioSrc);
                                radioSubTv.setText(curTag + "·点此采集广播ID");
                                radioSubTv.setTextColor(COLOR_AMBER);
                            }
                        } else {
                            applyHighlightCardBorder(radioCard, false);
                            updateRadioSubtitle();
                        }

                        // 停用程序状态汇总
                        List<String> disabledNames = new ArrayList<>();
                        for (int i = 0; i < CTRL_PKGS.length; i++) {
                            if (ctrlStates[i] == AppControl.STATE_DISABLED) {
                                disabledNames.add(CTRL_LABELS[i]);
                            }
                        }
                        if (disableTagTv != null) {
                            disableTagTv.setText(disabledNames.isEmpty() ? "全部启用" : ("已停用 " + disabledNames.size() + " 项"));
                            disableTagTv.setTextColor(disabledNames.isEmpty() ? COLOR_TEXT_MUTED : COLOR_CORAL);
                        }
                        if (disableSubTv != null) {
                            if (disabledNames.isEmpty()) {
                                disableSubTv.setText("高德 / 腾讯 / 语音 / 爱趣听 均处于启用状态");
                                disableSubTv.setTextColor(COLOR_TEXT_SECONDARY);
                            } else {
                                disableSubTv.setText("已停用：" + TextUtils.join(" | ", disabledNames));
                                disableSubTv.setTextColor(COLOR_CORAL);
                            }
                        }

                        // 无线 ADB
                        applyHighlightCardBorder(wirelessAdbCard, wAdbOn);
                        if (wirelessAdbTagTv != null) {
                            wirelessAdbTagTv.setText(wAdbOn ? "已开启" : "未开启 | WiFi");
                            wirelessAdbTagTv.setTextColor(wAdbOn ? COLOR_GREEN_LIGHT : COLOR_TEXT_SECONDARY);
                        }
                        if (wirelessAdbSubTv != null) {
                            if (wAdbOn) {
                                wirelessAdbSubTv.setText(ip != null ? ("adb connect " + ip + ":5555") : "5555 端口已开启");
                                wirelessAdbSubTv.setTextColor(COLOR_GREEN_LIGHT);
                            } else {
                                wirelessAdbSubTv.setText(ip != null ? ("本机 IP: " + ip) : "点击开启 5555 调试端口");
                                wirelessAdbSubTv.setTextColor(COLOR_TEXT_SECONDARY);
                            }
                        }

                        // 有线 ADB
                        applyHighlightCardBorder(usbAdbCard, uAdbOn);
                        if (usbAdbTagTv != null) {
                            usbAdbTagTv.setText(uAdbOn ? "已开启" : "未开启");
                            usbAdbTagTv.setTextColor(uAdbOn ? COLOR_GREEN_LIGHT : COLOR_TEXT_SECONDARY);
                        }
                        if (usbAdbSubTv != null) {
                            usbAdbSubTv.setText(usbDetail);
                            usbAdbSubTv.setTextColor(uAdbOn ? COLOR_GREEN_LIGHT : COLOR_TEXT_SECONDARY);
                        }

                        // 车机热点
                        applyHighlightCardBorder(hotspotCard, apOn);
                        if (hotspotTagTv != null) {
                            hotspotTagTv.setText(apBandSsid);
                            hotspotTagTv.setTextColor(apOn ? COLOR_GREEN_LIGHT : COLOR_TEXT_SECONDARY);
                        }
                        if (hotspotSubTv != null) {
                            hotspotSubTv.setText(apOn ? "车机热点已开启 (长按设密码)" : "车机热点未开启 (长按进设置)");
                            hotspotSubTv.setTextColor(apOn ? COLOR_GREEN_LIGHT : COLOR_TEXT_SECONDARY);
                        }

                        // 无障碍守护
                        boolean guardActive = FloatAccessibilityService.isRunning() || a11yOk;
                        applyHighlightCardBorder(guardCard, guardActive);
                        if (guardTagTv != null) {
                            guardTagTv.setText(FloatAccessibilityService.isRunning()
                                    ? "运行中"
                                    : (a11yOk ? "已配置" : "点击激活"));
                            guardTagTv.setTextColor(guardActive ? COLOR_GREEN_LIGHT : COLOR_AMBER);
                        }
                        if (guardSubTv != null) {
                            guardSubTv.setText(FloatBubble.getActiveLayerName());
                            guardSubTv.setTextColor(guardActive ? COLOR_GREEN_LIGHT : COLOR_TEXT_SECONDARY);
                        }

                        // 蓝牙与 WiFi
                        syncingQuickNet = true;
                        if (btQuickSwitch != null) {
                            btQuickSwitch.setCheckedSilently(btOn);
                        }
                        if (wifiQuickSwitch != null) {
                            wifiQuickSwitch.setCheckedSilently(wfOn);
                        }
                        syncingQuickNet = false;

                        applyHighlightCardBorder(btCard, btOn);
                        if (btTagTv != null) {
                            btTagTv.setText(btOn ? "已开启" : "未开启");
                            btTagTv.setTextColor(btOn ? COLOR_GREEN_LIGHT : COLOR_CORAL);
                        }
                        if (btSubTv != null) {
                            btSubTv.setText(btOn ? "蓝牙模块已就绪 · 点击配对" : "蓝牙未开启");
                            btSubTv.setTextColor(btOn ? COLOR_GREEN_LIGHT : COLOR_TEXT_SECONDARY);
                        }

                        applyHighlightCardBorder(wifiCard, wfOn);
                        if (wifiTagTv != null) {
                            wifiTagTv.setText(wfOn ? "已开启" : "未开启");
                            wifiTagTv.setTextColor(wfOn ? COLOR_GREEN_LIGHT : COLOR_CORAL);
                        }
                        if (wifiSubTv != null) {
                            wifiSubTv.setText(wfDetail);
                            wifiSubTv.setTextColor(wfOn ? COLOR_GREEN_LIGHT : COLOR_TEXT_SECONDARY);
                        }

                        if (hwSummarySubTv != null) {
                            hwSummarySubTv.setText(hwSummary);
                        }

                        // 桌面双卡片状态
                        if (homeCardTagTv != null) {
                            if (homeCardMounted) {
                                homeCardTagTv.setText(homeCardBoot ? "已替换·自启" : "已替换");
                                homeCardTagTv.setTextColor(COLOR_GREEN_LIGHT);
                            } else {
                                homeCardTagTv.setText(homeCardBoot ? "原厂·待自启" : "原厂样式");
                                homeCardTagTv.setTextColor(COLOR_TEXT_MUTED);
                            }
                        }
                        if (homeCardSubTv != null) {
                            homeCardSubTv.setText((homeCardMounted ? "双卡片挂载中 · " : "点击切换 CarPlay 双卡片 · ")
                                    + HomeCardMod.getBridgeStatusLabel(bridgeSt));
                            homeCardSubTv.setTextColor((homeCardMounted || bridgeSt == HomeCardMod.BRIDGE_READY)
                                    ? COLOR_GREEN_LIGHT : COLOR_TEXT_SECONDARY);
                        }
                    }
                });
            }
        });
    }

    private void updateChannelBadge(boolean channelReady, boolean a11yOk, boolean checking) {
        if (channelBadge == null || channelDot == null || channelText == null) {
            return;
        }
        if (checking) {
            channelBadge.setBackground(makeRoundedDrawable(0x1AFFFFFF, COLOR_CARD_BORDER, px(999.0f)));
            channelDot.setBackground(makeRoundedDrawable(COLOR_TEXT_MUTED, 0, px(999.0f)));
            channelText.setText("检测通道中...");
            channelText.setTextColor(COLOR_TEXT_SECONDARY);
        } else if (channelReady) {
            channelBadge.setBackground(makeRoundedDrawable(0x2022C55E, 0x5522C55E, px(999.0f)));
            channelDot.setBackground(makeRoundedDrawable(COLOR_GREEN, 0, px(999.0f)));
            channelText.setText(a11yOk ? "控制通道 & 无障碍已就绪" : "先锋控制通道已就绪");
            channelText.setTextColor(0xFF86EFAC);
        } else {
            channelBadge.setBackground(makeRoundedDrawable(0x1AFFFFFF, COLOR_CARD_BORDER, px(999.0f)));
            channelDot.setBackground(makeRoundedDrawable(COLOR_TEXT_MUTED, 0, px(999.0f)));
            channelText.setText("基础模式 (无控制通道)");
            channelText.setTextColor(COLOR_TEXT_SECONDARY);
        }
    }

    private String queryStorageSummary() {
        try {
            StatFs stat = new StatFs(Environment.getDataDirectory().getPath());
            double availGb = stat.getAvailableBytes() / (1024.0 * 1024.0 * 1024.0);
            double totalGb = stat.getTotalBytes() / (1024.0 * 1024.0 * 1024.0);
            if (totalGb > 0.1) {
                return String.format(Locale.US, "剩余 %.1fG / %.0fG", availGb, totalGb);
            }
        } catch (Throwable unused) {
        }
        return "应用与存储";
    }

    // ==================== 快捷通道动作（无线ADB / 有线ADB / 热点 / 无障碍修复） ====================

    private void toggleWirelessAdb() {
        final Context appCtx = getApplicationContext();
        toast("正在切换无线 ADB (5555)...");
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                if (!AppControl.channelReady()) {
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            toast("无车机控制通道，无法切换无线 ADB");
                        }
                    });
                    return;
                }
                final boolean target = !AppControl.isWirelessAdbEnabled();
                final boolean ok = AppControl.setWirelessAdbEnabled(appCtx, target);
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        toast(ok ? (target ? "无线 ADB (5555) 已开启" : "无线 ADB 已关闭") : "无线 ADB 切换失败");
                        refreshAllDashboardAsync();
                    }
                });
            }
        });
    }

    private void toggleUsbAdb() {
        final Context appCtx = getApplicationContext();
        toast("正在切换有线 USB ADB...");
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                if (!AppControl.channelReady()) {
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            toast("无车机控制通道，无法切换有线 ADB");
                        }
                    });
                    return;
                }
                final boolean target = !AppControl.isUsbAdbEnabled();
                final boolean ok = AppControl.setUsbAdbEnabled(appCtx, target);
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        toast(target
                                ? "有线 ADB 已开启（注：USB 设备模式期间可能暂停 U 盘/有线互联）"
                                : (ok ? "有线 ADB 已关闭，已恢复 USB 主机模式" : "已发送关闭指令"));
                        refreshAllDashboardAsync();
                    }
                });
            }
        });
    }

    private void toggleHotspot() {
        final Context appCtx = getApplicationContext();
        toast("正在切换车机热点...");
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final boolean target = !AppControl.isHotspotEnabled(appCtx);
                final boolean ok = AppControl.setHotspotEnabled(appCtx, target);
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (ok) {
                            toast(target ? "车机热点已开启" : "车机热点已关闭");
                        } else {
                            toast("直接切换受限，已为你打开系统热点设置页");
                            open(TETHER_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS, "车机热点");
                        }
                        refreshAllDashboardAsync();
                    }
                });
            }
        });
    }

    private void repairAccessibilityGuard() {
        final Context appCtx = getApplicationContext();
        toast("正在同步无障碍高优守护与白名单...");
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final boolean ok = AppControl.ensureSystemPrivileges(appCtx, true);
                KeepAliveService.sync(appCtx);
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        FloatBubble.syncVisibilityForCurrentScreen();
                        refreshAllDashboardAsync();
                        toast(ok ? "无障碍自启与悬浮层守护已激活" : "未检测到控制通道，请手动授予悬浮窗权限");
                    }
                }, 400L);
            }
        });
    }

    // ==================== 弹窗 1：工程页面与隐藏调试页 ====================

    private void openEngineeringModal() {
        toast("正在扫描工程与调试入口...");
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final List<AppCandidate> engPages = scanEngineeringActivities();
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || (Build.VERSION.SDK_INT >= 17 && isDestroyed())) {
                            return;
                        }
                        showEngineeringModalUi(engPages);
                    }
                });
            }
        });
    }

    private List<AppCandidate> scanEngineeringActivities() {
        List<AppCandidate> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        PackageManager pm = getPackageManager();
        try {
            List<PackageInfo> pkgs = pm.getInstalledPackages(PackageManager.GET_ACTIVITIES);
            if (pkgs != null) {
                for (PackageInfo pi : pkgs) {
                    if (pi.packageName == null || pi.packageName.equals(getPackageName()) || pi.activities == null) {
                        continue;
                    }
                    String pLow = pi.packageName.toLowerCase(Locale.US);
                    boolean interestingPkg = pLow.contains("pioneer") || pLow.contains("gtmc")
                            || pLow.contains("engineer") || pLow.contains("factory")
                            || pLow.contains("diag") || pLow.contains("test")
                            || pLow.contains("autochips") || pLow.contains("qualcomm");
                    if (!interestingPkg) {
                        continue;
                    }
                    for (ActivityInfo ai : pi.activities) {
                        if (ai == null || ai.name == null) {
                            continue;
                        }
                        String cLow = ai.name.toLowerCase(Locale.US);
                        if (cLow.contains("engineer") || cLow.contains("factory") || cLow.contains("diag")
                                || cLow.contains("service") || cLow.contains("test") || cLow.contains("debug")
                                || cLow.contains("menu") || cLow.contains("calib")) {
                            String key = pi.packageName + "/" + ai.name;
                            if (seen.add(key)) {
                                CharSequence cs = ai.loadLabel(pm);
                                String label = (cs != null && cs.length() > 0) ? cs.toString().trim() : ai.name;
                                int dot = label.lastIndexOf('.');
                                if (dot > 0 && dot < label.length() - 1) {
                                    label = label.substring(dot + 1);
                                }
                                out.add(new AppCandidate(pi.packageName, ai.name, label, null, true));
                                if (out.size() >= 18) {
                                    return out;
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable unused) {
        }
        return out;
    }

    private void showEngineeringModalUi(List<AppCandidate> engPages) {
        dismissOverlay();
        FrameLayout overlay = createModalOverlay();
        LinearLayout card = createModalCard(px(640.0f));

        card.addView(makeModalTitle("工程页面与系统调试", "通过控制通道直达隐藏工程页、开发者选项与系统测试页"),
                makeMarginLp(-1, -2, 0, 0, 0, px(12.0f)));

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);

        list.addView(makeModalOptionCard("安卓开发者选项", "DevelopmentSettings · USB调试 / 布局边界 / 动画缩放",
                COLOR_BLUE, 0x203B82F6, 0x553B82F6, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismissOverlay();
                        openWithRootFallback(DEV_SETTINGS, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, "开发者选项");
                    }
                }), makeMarginLp(-1, px(66.0f), 0, 0, 0, px(8.0f)));

        list.addView(makeModalOptionCard("安卓系统测试页 (Testing)", "TestingSettings · 硬件与网络底层状态信息",
                COLOR_SKY, 0x200EA5E9, 0x550EA5E9, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismissOverlay();
                        openWithRootFallback(TESTING_SETTINGS, null, "系统测试页");
                    }
                }), makeMarginLp(-1, px(66.0f), 0, 0, 0, px(8.0f)));

        if (engPages != null && !engPages.isEmpty()) {
            for (final AppCandidate c : engPages) {
                list.addView(makeModalOptionCard("★ " + c.label, c.pkg + "/" + c.cls,
                        COLOR_AMBER, 0x1EF59E0B, 0x44F59E0B, new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                dismissOverlay();
                                launchEngineeringComponent(c.pkg, c.cls, c.label);
                            }
                        }), makeMarginLp(-1, px(66.0f), 0, 0, 0, px(8.0f)));
            }
        } else {
            TextView tip = new TextView(this);
            tip.setText("未额外扫描到独立工程 APK，可直接进入上方开发者选项或查看系统硬件诊断");
            tip.setTextColor(COLOR_TEXT_MUTED);
            tip.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(13.5f));
            tip.setPadding(px(4.0f), px(8.0f), px(4.0f), px(8.0f));
            list.addView(tip);
        }

        scroll.addView(list);
        card.addView(scroll, makeMarginLp(-1, px(310.0f), 0, 0, 0, px(14.0f)));

        card.addView(makePanelButton("关闭", COLOR_TEXT_PRIMARY, 0x1AFFFFFF, 0x33FFFFFF,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismissOverlay();
                    }
                }), new LinearLayout.LayoutParams(-1, px(46.0f)));

        showModal(overlay, card);
    }

    private void openWithRootFallback(final String[] comps, final String fallbackAction, final String title) {
        bootLaunchSatisfied = true;
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                if (AppControl.channelReady()) {
                    for (String comp : comps) {
                        if (AppControl.exec("am start -n " + comp + " -f 0x10020000")) {
                            AppLog.i(MainActivity.this, "eng: root 拉起 " + comp + " -> OK");
                            handler.post(new Runnable() {
                                @Override
                                public void run() {
                                    showNavBarAfterLaunch();
                                }
                            });
                            return;
                        }
                    }
                }
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        open(comps, fallbackAction, title);
                    }
                });
            }
        });
    }

    private void launchEngineeringComponent(final String pkg, final String cls, final String label) {
        bootLaunchSatisfied = true;
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final boolean ok = AppControl.launchPackageOrComponent(MainActivity.this, pkg, cls);
                AppLog.i(MainActivity.this, "eng: 启动 [" + label + "] " + pkg + "/" + cls + " -> " + (ok ? "OK" : "FAIL"));
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (ok) {
                            showNavBarAfterLaunch();
                        } else {
                            toast("该工程页面无法直接拉起：" + label);
                        }
                    }
                });
            }
        });
    }

    // ==================== 弹窗 2：应用管理与存储空间 ====================

    private void openAppsAndStorageModal() {
        dismissOverlay();
        FrameLayout overlay = createModalOverlay();
        LinearLayout card = createModalCard(px(520.0f));

        card.addView(makeModalTitle("应用管理与存储空间", queryStorageSummary()),
                makeMarginLp(-1, -2, 0, 0, 0, px(14.0f)));

        card.addView(makeModalOptionCard("应用管理", "查看、强行停止、清理缓存与卸载已安装应用",
                COLOR_BLUE, 0x223B82F6, 0x553B82F6, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismissOverlay();
                        open(APP_MANAGER, Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS, "应用管理");
                    }
                }), makeMarginLp(-1, px(74.0f), 0, 0, 0, px(10.0f)));

        card.addView(makeModalOptionCard("存储空间", "查看车机内部存储占用详情与空间清理",
                COLOR_AMBER, 0x22F59E0B, 0x55F59E0B, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismissOverlay();
                        open(STORAGE, Settings.ACTION_INTERNAL_STORAGE_SETTINGS, "存储空间");
                    }
                }), makeMarginLp(-1, px(74.0f), 0, 0, 0, px(16.0f)));

        card.addView(makePanelButton("关闭", COLOR_TEXT_SECONDARY, 0x1AFFFFFF, 0x22FFFFFF,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismissOverlay();
                    }
                }), new LinearLayout.LayoutParams(-1, px(46.0f)));

        showModal(overlay, card);
    }

    // ==================== 弹窗 3：停用程序管理 ====================

    private void openDisableAppsModal() {
        dismissOverlay();
        FrameLayout overlay = createModalOverlay();
        final LinearLayout card = createModalCard(px(580.0f));

        card.addView(makeModalTitle("停用程序管理", "通过先锋底层通道冻结或恢复车机预装程序，释放后台运存"),
                makeMarginLp(-1, -2, 0, 0, 0, px(12.0f)));

        final TextView[] rowSubs = new TextView[CTRL_PKGS.length];
        final PillSwitch[] rowSwitches = new PillSwitch[CTRL_PKGS.length];
        final boolean[] syncingModal = {false};

        for (int i = 0; i < CTRL_PKGS.length; i++) {
            final int idx = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(px(16.0f), px(10.0f), px(16.0f), px(10.0f));
            row.setBackground(makeCardBackground(0x16FFFFFF, 0x22FFFFFF, px(14.0f), COLOR_RIPPLE));

            LinearLayout tb = new LinearLayout(this);
            tb.setOrientation(LinearLayout.VERTICAL);

            TextView tTv = new TextView(this);
            tTv.setText(CTRL_LABELS[i]);
            tTv.setTextColor(COLOR_TEXT_PRIMARY);
            tTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(17.0f));
            tTv.setTypeface(Typeface.DEFAULT_BOLD);
            tTv.setIncludeFontPadding(false);
            tb.addView(tTv);

            TextView sTv = new TextView(this);
            sTv.setText(CTRL_PKGS[i]);
            sTv.setTextColor(COLOR_TEXT_SECONDARY);
            sTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(12.5f));
            sTv.setIncludeFontPadding(false);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(-2, -2);
            sLp.topMargin = px(2.0f);
            tb.addView(sTv, sLp);
            rowSubs[i] = sTv;

            row.addView(tb, new LinearLayout.LayoutParams(0, -2, 1.0f));

            final PillSwitch sw = new PillSwitch(this);
            sw.setEnabled(false);
            rowSwitches[i] = sw;
            sw.setOnCheckedChangeListener(new PillSwitch.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(PillSwitch view, final boolean isChecked) {
                    if (syncingModal[0]) {
                        return;
                    }
                    sw.setEnabled(false);
                    rowSubs[idx].setText("正在切换状态...");
                    bgExecutor.execute(new Runnable() {
                        @Override
                        public void run() {
                            final boolean ok = AppControl.setEnabled(getApplicationContext(), CTRL_PKGS[idx], isChecked);
                            handler.post(new Runnable() {
                                @Override
                                public void run() {
                                    toast(CTRL_LABELS[idx] + (ok ? (isChecked ? " 已启用" : " 已停用") : " 切换失败"));
                                    refreshDisableModalRows(rowSubs, rowSwitches, syncingModal);
                                    refreshAllDashboardAsync();
                                }
                            });
                        }
                    });
                }
            });
            row.addView(sw, new LinearLayout.LayoutParams(px(50.0f), px(28.0f)));
            row.setClickable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (sw.isEnabled()) {
                        sw.toggle();
                    }
                }
            });

            card.addView(row, makeMarginLp(-1, -2, 0, 0, 0, px(8.0f)));
        }

        refreshDisableModalRows(rowSubs, rowSwitches, syncingModal);

        card.addView(makePanelButton("完成", COLOR_TEXT_PRIMARY, 0x1AFFFFFF, 0x33FFFFFF,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismissOverlay();
                    }
                }), makeMarginLp(-1, px(46.0f), 0, px(8.0f), 0, 0));

        showModal(overlay, card);
    }

    private void refreshDisableModalRows(final TextView[] subs, final PillSwitch[] switches, final boolean[] syncing) {
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final boolean ready = AppControl.channelReady();
                final int bridgeSt = HomeCardMod.getBridgeStatus(getApplicationContext());
                final int mapBridgeSt = HomeCardMod.getMapBridgeStatus(getApplicationContext());
                final int[] st = new int[CTRL_PKGS.length];
                for (int i = 0; i < CTRL_PKGS.length; i++) {
                    st[i] = AppControl.state(getApplicationContext(), CTRL_PKGS[i]);
                }
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        syncing[0] = true;
                        for (int i = 0; i < CTRL_PKGS.length; i++) {
                            if (switches[i] == null || subs[i] == null) {
                                continue;
                            }
                            boolean isBridgeRow = HomeCardMod.WECARFLOW_PKG.equals(CTRL_PKGS[i])
                                    && (bridgeSt == HomeCardMod.BRIDGE_READY || bridgeSt == HomeCardMod.BRIDGE_DISABLED);
                            boolean isMapBridgeRow = HomeCardMod.WECARNAVI_PKG.equals(CTRL_PKGS[i])
                                    && (mapBridgeSt == HomeCardMod.BRIDGE_READY || mapBridgeSt == HomeCardMod.BRIDGE_DISABLED);
                            boolean en = (st[i] == AppControl.STATE_ENABLED);
                            switches[i].setCheckedSilently(en);
                            switches[i].setEnabled(ready && st[i] != AppControl.STATE_MISSING);
                            if (st[i] == AppControl.STATE_MISSING) {
                                subs[i].setText("未安装 · " + CTRL_PKGS[i]);
                                subs[i].setTextColor(COLOR_TEXT_MUTED);
                            } else if (en) {
                                subs[i].setText(isBridgeRow
                                        ? "爱趣听 (CarPlay 媒体桥接) · 已启用，请勿停用"
                                        : (isMapBridgeRow
                                                ? "腾讯地图 (CarPlay 地图/看板桥接) · 已启用，请勿停用"
                                                : "当前状态：已启用 (开关关闭即可冻结停用)"));
                                subs[i].setTextColor(COLOR_GREEN_LIGHT);
                            } else {
                                subs[i].setText(isBridgeRow
                                        ? "爱趣听 (CarPlay 媒体桥接) · 已停用，建议开启"
                                        : (isMapBridgeRow
                                                ? "腾讯地图 (CarPlay 地图/看板桥接) · 已停用，建议开启"
                                                : "当前状态：已停用"));
                                subs[i].setTextColor(COLOR_CORAL);
                            }
                        }
                        syncing[0] = false;
                    }
                });
            }
        });
    }

    // ==================== 弹窗 4：自启动应用与 CarPlay 延时配置 ====================

    private void openAutostartModal() {
        dismissOverlay();
        FrameLayout overlay = createModalOverlay();
        LinearLayout card = createModalCard(px(620.0f));

        card.addView(makeModalTitle("自启动应用配置", "支持冷开机与熄火唤醒自动拉起本软件或任意指定车机应用"),
                makeMarginLp(-1, -2, 0, 0, 0, px(14.0f)));

        // 1. 开机/唤醒自动拉起开关
        final PillSwitch bootSw = new PillSwitch(this);
        bootSw.setCheckedSilently(UiPrefs.isBootStart(this));
        bootSw.setOnCheckedChangeListener(new PillSwitch.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(PillSwitch view, boolean isChecked) {
                setBootStart(isChecked);
                updateLocalSummaryViews();
                toast(isChecked ? "已开启开机与唤醒自动拉起" : "已关闭开机拉起界面（不影响悬浮球后台自启）");
            }
        });
        card.addView(makeModalSwitchRow("开机 / 熄火唤醒自动拉起",
                "冷启动及息屏 ≥5 秒重新点火时自动拉起下方所选目标应用", bootSw),
                makeMarginLp(-1, px(64.0f), 0, 0, 0, px(10.0f)));

        // 2. 自启目标应用选择
        final TextView targetDescTv = new TextView(this);
        updateAutostartTargetDesc(targetDescTv);
        targetDescTv.setTextColor(COLOR_GREEN_LIGHT);
        targetDescTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(14.0f));
        card.addView(targetDescTv, makeMarginLp(-1, -2, px(4.0f), 0, 0, px(8.0f)));

        LinearLayout targetBtns = new LinearLayout(this);
        targetBtns.setOrientation(LinearLayout.HORIZONTAL);

        targetBtns.addView(makePanelButton("选：本软件主界面", COLOR_TEXT_PRIMARY, 0x1E3B82F6, 0x553B82F6,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        saveAutostartTarget("", "", "本软件 (车机设置)");
                        updateAutostartTargetDesc(targetDescTv);
                        updateLocalSummaryViews();
                        toast("已设为开机拉起：车机设置主界面");
                    }
                }), makeWeightLp(0, px(42.0f), 1.0f, 0, 0, px(8.0f), 0));

        targetBtns.addView(makePanelButton("选：直接进 CarPlay", 0xFFDCFCE7, 0x2416A34A, 0x6622C55E,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        saveAutostartTarget(FENGYUN_PKG, "", "CarPlay (丰云悦享)");
                        if (!UiPrefs.isBootStart(MainActivity.this)) {
                            bootSw.setChecked(true);
                        }
                        updateAutostartTargetDesc(targetDescTv);
                        updateLocalSummaryViews();
                        toast("已设为开机直接拉起：CarPlay (丰云悦享)");
                    }
                }), makeWeightLp(0, px(42.0f), 1.0f, 0, 0, px(8.0f), 0));

        targetBtns.addView(makePanelButton("选其他应用...", 0xFFFDE68A, 0x22F59E0B, 0x55F59E0B,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openAppPickerForTarget(true);
                    }
                }), makeWeightLp(0, px(42.0f), 1.0f, 0, 0, 0, 0));

        card.addView(targetBtns, makeMarginLp(-1, -2, 0, 0, 0, px(14.0f)));

        // 3. 打开本软件主界面 N 秒自动跳 CarPlay
        final PillSwitch autoCpSw = new PillSwitch(this);
        autoCpSw.setCheckedSilently(autoJumpEnabled());
        autoCpSw.setOnCheckedChangeListener(new PillSwitch.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(PillSwitch view, boolean isChecked) {
                setAutoJump(isChecked);
                updateLocalSummaryViews();
                if (!isChecked) {
                    cancelCountdown();
                }
                toast(isChecked ? ("已开启：打开主界面 " + autoJumpSec() + "s 无操作进 CarPlay") : "已关闭主界面自动跳 CarPlay");
            }
        });
        card.addView(makeModalSwitchRow("进入本软件后延时跳 CarPlay",
                "打开车机设置无触屏操作时自动切入丰云悦享（悬浮球返回不触发）", autoCpSw),
                makeMarginLp(-1, px(64.0f), 0, 0, 0, px(8.0f)));

        LinearLayout delayRow = new LinearLayout(this);
        delayRow.setOrientation(LinearLayout.HORIZONTAL);
        delayRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView dlLabel = new TextView(this);
        dlLabel.setText("自动跳 CarPlay 倒计时档位：");
        dlLabel.setTextColor(COLOR_TEXT_SECONDARY);
        dlLabel.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(14.5f));
        delayRow.addView(dlLabel, new LinearLayout.LayoutParams(0, -2, 1.0f));

        final TextView[] delayChips = new TextView[AUTO_JUMP_SECS.length];
        for (int i = 0; i < AUTO_JUMP_SECS.length; i++) {
            final int sec = AUTO_JUMP_SECS[i];
            TextView chip = new TextView(this);
            chip.setText(sec + " 秒");
            chip.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(14.0f));
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(px(14.0f), px(6.0f), px(14.0f), px(6.0f));
            chip.setClickable(true);
            delayChips[i] = chip;
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    UiPrefs.sp(MainActivity.this).edit().putInt("auto_jump_sec", sec).apply();
                    styleSegmentChips(delayChips, AUTO_JUMP_SECS, sec);
                    updateLocalSummaryViews();
                    toast("倒计时延时已设为 " + sec + " 秒");
                }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
            clp.leftMargin = px(8.0f);
            delayRow.addView(chip, clp);
        }
        styleSegmentChips(delayChips, AUTO_JUMP_SECS, autoJumpSec());
        card.addView(delayRow, makeMarginLp(-1, -2, 0, 0, 0, px(18.0f)));

        card.addView(makePanelButton("完成", COLOR_TEXT_PRIMARY, 0x1AFFFFFF, 0x33FFFFFF,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismissOverlay();
                    }
                }), new LinearLayout.LayoutParams(-1, px(46.0f)));

        showModal(overlay, card);
    }

    private void updateAutostartTargetDesc(TextView tv) {
        String pkg = UiPrefs.getAutostartPkg(this);
        String label = UiPrefs.getAutostartLabel(this);
        if (pkg.isEmpty() || pkg.equals(getPackageName())) {
            tv.setText("当前自启目标：本软件（车机设置主界面）");
        } else {
            tv.setText("当前自启目标：" + (label.isEmpty() ? pkg : label) + " (" + pkg + ")");
        }
    }

    private void saveAutostartTarget(String pkg, String cls, String label) {
        UiPrefs.sp(this).edit()
                .putString("autostart_pkg", pkg)
                .putString("autostart_cls", cls)
                .putString("autostart_label", label)
                .apply();
        AppLog.i(this, "autostart: 目标应用已设为 " + label + (pkg.isEmpty() ? "" : (" [" + pkg + "]")));
    }

    // ==================== 弹窗 5：悬浮监控设置（大小 / 透明度 / 锁定 / 应用内显示） ====================

    private void openFloatMonitorModal() {
        dismissOverlay();
        FrameLayout overlay = createModalOverlay();
        LinearLayout card = createModalCard(px(620.0f));

        card.addView(makeModalTitle("悬浮监控设置",
                "当前悬浮层：" + FloatBubble.getActiveLayerName() + "（开机由无障碍服务自动挂载，免广播拦截）"),
                makeMarginLp(-1, -2, 0, 0, 0, px(12.0f)));

        // 1. 悬浮监控总开关
        final PillSwitch enableSw = new PillSwitch(this);
        enableSw.setCheckedSilently(floatEnabledPref());
        enableSw.setOnCheckedChangeListener(new PillSwitch.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(PillSwitch view, boolean isChecked) {
                setFloatEnabled(isChecked);
                updateLocalSummaryViews();
            }
        });
        card.addView(makeModalSwitchRow("开启桌面悬浮监控球",
                "单击回设置首页；进入系统设置页时右侧自动展开“返回 | 收起”胶囊", enableSw),
                makeMarginLp(-1, px(60.0f), 0, 0, 0, px(8.0f)));

        // 2. 圆形三行性能监控开关
        final PillSwitch statsSw = new PillSwitch(this);
        statsSw.setCheckedSilently(FloatBubble.statsOn());
        statsSw.setOnCheckedChangeListener(new PillSwitch.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(PillSwitch view, boolean isChecked) {
                FloatBubble.setStatsOn(MainActivity.this, isChecked);
                updateLocalSummaryViews();
            }
        });
        card.addView(makeModalSwitchRow("实时圆形性能监控 (CPU / RAM / 温度)",
                "开启显示三行性能圆环，关闭显示精简小车图标球", statsSw),
                makeMarginLp(-1, px(60.0f), 0, 0, 0, px(8.0f)));

        // 3. 锁定位置 & 应用内显示（双列开关）
        LinearLayout twoSwitches = new LinearLayout(this);
        twoSwitches.setOrientation(LinearLayout.HORIZONTAL);

        final PillSwitch lockSw = new PillSwitch(this);
        lockSw.setCheckedSilently(FloatBubble.isLocked());
        lockSw.setOnCheckedChangeListener(new PillSwitch.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(PillSwitch view, boolean isChecked) {
                FloatBubble.setLockedFromApp(MainActivity.this, isChecked);
                updateLocalSummaryViews();
            }
        });
        twoSwitches.addView(makeModalSwitchRow("锁定位置", "防误触 (长按浮球0.6s也可切)", lockSw),
                makeWeightLp(0, px(60.0f), 1.0f, 0, 0, px(8.0f), 0));

        final PillSwitch inAppSw = new PillSwitch(this);
        inAppSw.setCheckedSilently(FloatBubble.showInApp());
        inAppSw.setOnCheckedChangeListener(new PillSwitch.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(PillSwitch view, boolean isChecked) {
                FloatBubble.setShowInApp(MainActivity.this, isChecked);
                updateLocalSummaryViews();
            }
        });
        twoSwitches.addView(makeModalSwitchRow("应用内显示", "在本界面内也实时显示悬浮球", inAppSw),
                makeWeightLp(0, px(60.0f), 1.0f, 0, 0, 0, 0));

        card.addView(twoSwitches, makeMarginLp(-1, -2, 0, 0, 0, px(12.0f)));

        // 4. 大小档位 (100% / 125% / 150%)
        LinearLayout sizeRow = new LinearLayout(this);
        sizeRow.setOrientation(LinearLayout.HORIZONTAL);
        sizeRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView szLabel = new TextView(this);
        szLabel.setText("悬浮球大小：");
        szLabel.setTextColor(COLOR_TEXT_SECONDARY);
        szLabel.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(14.5f));
        sizeRow.addView(szLabel, new LinearLayout.LayoutParams(0, -2, 1.0f));

        final TextView[] szChips = new TextView[FLOAT_PERCENTS.length];
        for (int i = 0; i < FLOAT_PERCENTS.length; i++) {
            final int pct = FLOAT_PERCENTS[i];
            TextView chip = new TextView(this);
            chip.setText(pct + "%");
            chip.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(14.0f));
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(px(14.0f), px(6.0f), px(14.0f), px(6.0f));
            chip.setClickable(true);
            szChips[i] = chip;
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    FloatBubble.setPercentFromApp(MainActivity.this, pct);
                    styleSegmentChips(szChips, FLOAT_PERCENTS, pct);
                    updateLocalSummaryViews();
                }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
            clp.leftMargin = px(8.0f);
            sizeRow.addView(chip, clp);
        }
        styleSegmentChips(szChips, FLOAT_PERCENTS, FloatBubble.currentPercent());
        card.addView(sizeRow, makeMarginLp(-1, -2, 0, 0, 0, px(10.0f)));

        // 5. 透明度档位 (100% / 80% / 60%)
        LinearLayout alphaRow = new LinearLayout(this);
        alphaRow.setOrientation(LinearLayout.HORIZONTAL);
        alphaRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView alLabel = new TextView(this);
        alLabel.setText("不透明度：");
        alLabel.setTextColor(COLOR_TEXT_SECONDARY);
        alLabel.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(14.5f));
        alphaRow.addView(alLabel, new LinearLayout.LayoutParams(0, -2, 1.0f));

        final TextView[] alChips = new TextView[FLOAT_ALPHAS.length];
        for (int i = 0; i < FLOAT_ALPHAS.length; i++) {
            final int al = FLOAT_ALPHAS[i];
            TextView chip = new TextView(this);
            chip.setText(al + "%");
            chip.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(14.0f));
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(px(14.0f), px(6.0f), px(14.0f), px(6.0f));
            chip.setClickable(true);
            alChips[i] = chip;
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    FloatBubble.setAlphaPercentFromApp(MainActivity.this, al);
                    styleSegmentChips(alChips, FLOAT_ALPHAS, al);
                    updateLocalSummaryViews();
                }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
            clp.leftMargin = px(8.0f);
            alphaRow.addView(chip, clp);
        }
        styleSegmentChips(alChips, FLOAT_ALPHAS, FloatBubble.currentAlphaPercent());
        card.addView(alphaRow, makeMarginLp(-1, -2, 0, 0, 0, px(16.0f)));

        card.addView(makePanelButton("完成", COLOR_TEXT_PRIMARY, 0x1AFFFFFF, 0x33FFFFFF,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismissOverlay();
                    }
                }), new LinearLayout.LayoutParams(-1, px(46.0f)));

        showModal(overlay, card);
    }

    private void styleSegmentChips(TextView[] chips, int[] values, int selectedValue) {
        for (int i = 0; i < chips.length; i++) {
            if (chips[i] == null) {
                continue;
            }
            boolean sel = (values[i] == selectedValue);
            chips[i].setTextColor(sel ? 0xFFFFFFFF : COLOR_TEXT_SECONDARY);
            chips[i].setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            chips[i].setBackground(makeCardBackground(
                    sel ? COLOR_BLUE : 0x16FFFFFF,
                    sel ? 0x8893C5FD : 0x24FFFFFF,
                    px(9.0f), COLOR_RIPPLE));
        }
    }

    private LinearLayout makeModalSwitchRow(String title, String sub, final PillSwitch sw) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(14.0f), 0, px(12.0f), 0);
        row.setBackground(makeCardBackground(0x16FFFFFF, 0x22FFFFFF, px(13.0f), COLOR_RIPPLE));
        row.setClickable(true);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (sw.isEnabled()) {
                    sw.toggle();
                }
            }
        });

        LinearLayout tb = new LinearLayout(this);
        tb.setOrientation(LinearLayout.VERTICAL);

        TextView tTv = new TextView(this);
        tTv.setText(title);
        tTv.setTextColor(COLOR_TEXT_PRIMARY);
        tTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(15.5f));
        tTv.setTypeface(Typeface.DEFAULT_BOLD);
        tTv.setIncludeFontPadding(false);
        tTv.setSingleLine(true);
        tTv.setEllipsize(TextUtils.TruncateAt.END);
        tb.addView(tTv);

        TextView sTv = new TextView(this);
        sTv.setText(sub);
        sTv.setTextColor(COLOR_TEXT_SECONDARY);
        sTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(12.0f));
        sTv.setIncludeFontPadding(false);
        sTv.setSingleLine(true);
        sTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(-2, -2);
        sLp.topMargin = px(2.0f);
        tb.addView(sTv, sLp);

        row.addView(tb, new LinearLayout.LayoutParams(0, -2, 1.0f));
        row.addView(sw, new LinearLayout.LayoutParams(px(46.0f), px(26.0f)));
        return row;
    }

    // ==================== 弹窗 5.5：桌面双卡片替换与 CarPlay 媒体桥接 ====================

    private void styleStringSegmentChips(TextView[] chips, String[] values, String selectedValue) {
        for (int i = 0; i < chips.length; i++) {
            if (chips[i] == null) {
                continue;
            }
            boolean sel = values[i].equals(selectedValue);
            chips[i].setTextColor(sel ? 0xFFFFFFFF : COLOR_TEXT_SECONDARY);
            chips[i].setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            chips[i].setBackground(makeCardBackground(
                    sel ? COLOR_BLUE : 0x16FFFFFF,
                    sel ? 0x8893C5FD : 0x24FFFFFF,
                    px(9.0f), COLOR_RIPPLE));
        }
    }

    private void openHomeCardModal() {
        dismissOverlay();
        FrameLayout overlay = createModalOverlay();
        final LinearLayout card = createModalCard(px(660.0f));

        final boolean mountedNow = HomeCardMod.isMounted();
        final int bridgeSt = HomeCardMod.getBridgeStatus(this);
        final int mapBridgeSt = HomeCardMod.getMapBridgeStatus(this);
        final String statusLine = "挂载：" + (mountedNow ? "已替换" : "原厂")
                + "  |  音乐桥：" + HomeCardMod.getBridgeStatusLabel(bridgeSt)
                + "  |  地图桥：" + HomeCardMod.getMapBridgeStatusLabel(mapBridgeSt);

        card.addView(makeModalTitle("原厂桌面卡片美化与联动 · v7.0", statusLine),
                makeMarginLp(-1, -2, 0, 0, 0, px(10.0f)));

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);

        final PillSwitch fySw = new PillSwitch(this);
        fySw.setCheckedSilently(UiPrefs.isHomeCardFengyun(this));
        fySw.setOnCheckedChangeListener(new PillSwitch.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(PillSwitch view, boolean isChecked) {
                UiPrefs.sp(MainActivity.this).edit().putBoolean("home_card_fengyun", isChecked).apply();
            }
        });
        body.addView(makeModalSwitchRow(
                "下方卡片：丰云悦享 → Apple CarPlay",
                "仅替换左上角 Logo，底图与动态圆环全部保留原厂", fySw),
                makeMarginLp(-1, px(56.0f), 0, 0, 0, px(8.0f)));

        // 右侧圆环显示内容选择（实时广播生效）
        LinearLayout ringRow = new LinearLayout(this);
        ringRow.setOrientation(LinearLayout.HORIZONTAL);
        ringRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView ringLbl = new TextView(this);
        ringLbl.setText("右侧圆环显示：");
        ringLbl.setTextColor(COLOR_TEXT_SECONDARY);
        ringLbl.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(13.5f));
        ringRow.addView(ringLbl, new LinearLayout.LayoutParams(0, -2, 1.0f));

        final String[] ringVals = {"smart", "clock", "date_time", "speed"};
        final String[] ringLabels = {"智能", "时间/日期", "日期/时间", "车速"};
        final TextView[] ringChips = new TextView[ringVals.length];
        for (int i = 0; i < ringVals.length; i++) {
            final String val = ringVals[i];
            TextView chip = new TextView(this);
            chip.setText(ringLabels[i]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(12.5f));
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(px(10.0f), px(6.0f), px(10.0f), px(6.0f));
            chip.setClickable(true);
            ringChips[i] = chip;
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    UiPrefs.setFengYunRingMode(MainActivity.this, val);
                    UiPrefs.pushWidgetConfigToCarPlay(MainActivity.this);
                    styleStringSegmentChips(ringChips, ringVals, val);
                    toast("圆环显示模式已实时同步至 OpenCamryPlay");
                }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
            clp.leftMargin = px(6.0f);
            ringRow.addView(chip, clp);
        }
        styleStringSegmentChips(ringChips, ringVals, UiPrefs.getFengYunRingMode(this));
        body.addView(ringRow, makeMarginLp(-1, -2, px(4.0f), 0, px(4.0f), px(10.0f)));

        // 左侧 715x510 地图卡片模式（com.tencent.wecarnavi 桥接）
        LinearLayout mapBox = new LinearLayout(this);
        mapBox.setOrientation(LinearLayout.VERTICAL);
        mapBox.setPadding(px(12.0f), px(9.0f), px(12.0f), px(9.0f));
        mapBox.setBackground(makeRoundedDrawable(0x1810B981, 0x4410B981, px(12.0f)));

        LinearLayout mapRow = new LinearLayout(this);
        mapRow.setOrientation(LinearLayout.HORIZONTAL);
        mapRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView mapLbl = new TextView(this);
        mapLbl.setText("左侧地图卡片模式：");
        mapLbl.setTextColor(COLOR_TEXT_PRIMARY);
        mapLbl.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(14.0f));
        mapLbl.setTypeface(Typeface.DEFAULT_BOLD);
        mapRow.addView(mapLbl, new LinearLayout.LayoutParams(0, -2, 1.0f));

        final String[] mapVals = {"auto", "carplay", "dashboard"};
        final String[] mapLabels = {"智能自动", "CarPlay 小窗", "大屏看板"};
        final TextView[] mapChips = new TextView[mapVals.length];
        for (int i = 0; i < mapVals.length; i++) {
            final String val = mapVals[i];
            TextView chip = new TextView(this);
            chip.setText(mapLabels[i]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(12.5f));
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(px(11.0f), px(6.0f), px(11.0f), px(6.0f));
            chip.setClickable(true);
            mapChips[i] = chip;
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    UiPrefs.setMapCardMode(MainActivity.this, val);
                    UiPrefs.pushMapModeToBridge(MainActivity.this);
                    styleStringSegmentChips(mapChips, mapVals, val);
                    toast("左侧 715×510 地图模式已切换：" + chip.getText());
                }
            });
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
            clp.leftMargin = px(6.0f);
            mapRow.addView(chip, clp);
        }
        styleStringSegmentChips(mapChips, mapVals, UiPrefs.getMapCardMode(this));
        mapBox.addView(mapRow);

        TextView mapHint = new TextView(this);
        mapHint.setText("原车【导航设置】选「腾讯地图」生效，切回「高德地图」随时恢复原厂高德（也可点卡片右下角切换）");
        mapHint.setTextColor(COLOR_TEXT_SECONDARY);
        mapHint.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(11.5f));
        LinearLayout.LayoutParams mhLp = new LinearLayout.LayoutParams(-2, -2);
        mhLp.topMargin = px(5.0f);
        mapBox.addView(mapHint, mhLp);
        body.addView(mapBox, makeMarginLp(-1, -2, 0, 0, 0, px(8.0f)));

        final PillSwitch iqtSw = new PillSwitch(this);
        iqtSw.setCheckedSilently(UiPrefs.isHomeCardIqt(this));
        iqtSw.setOnCheckedChangeListener(new PillSwitch.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(PillSwitch view, boolean isChecked) {
                UiPrefs.sp(MainActivity.this).edit().putBoolean("home_card_iqt", isChecked).apply();
            }
        });
        body.addView(makeModalSwitchRow(
                "上方卡片：爱趣听 → CarPlay 音乐",
                "仅替换左上角 Logo，底图与唱片/切歌按钮全部保留原厂", iqtSw),
                makeMarginLp(-1, px(56.0f), 0, 0, 0, px(6.0f)));

        final PillSwitch bootSw = new PillSwitch(this);
        bootSw.setCheckedSilently(UiPrefs.isHomeCardBoot(this));
        bootSw.setOnCheckedChangeListener(new PillSwitch.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(PillSwitch view, final boolean isChecked) {
                UiPrefs.sp(MainActivity.this).edit().putBoolean("home_card_boot", isChecked).apply();
                if (isChecked) {
                    KeepAliveService.resetHomeCardBootState();
                    bgExecutor.execute(new Runnable() {
                        @Override
                        public void run() {
                            AppControl.ensureSystemPrivileges(getApplicationContext(), true);
                            handler.post(new Runnable() {
                                @Override
                                public void run() {
                                    refreshAllDashboardAsync();
                                }
                            });
                        }
                    });
                }
                KeepAliveService.sync(MainActivity.this);
                AppLog.i(MainActivity.this, "home_card: 开机自动应用卡片替换已设为 " + isChecked);
                refreshAllDashboardAsync();
            }
        });
        body.addView(makeModalSwitchRow(
                "开机自动应用卡片替换",
                "冷启动通道就绪后自动 mount --bind 并同步圆环与地图看板模式", bootSw),
                makeMarginLp(-1, px(56.0f), 0, 0, 0, px(4.0f)));

        scroll.addView(body);
        card.addView(scroll, makeMarginLp(-1, px(360.0f), 0, 0, 0, px(10.0f)));

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        btnRow.addView(makePanelButton("立即应用替换", 0xFFFFFFFF, 0xCC16A34A, 0x994ADE80,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        final boolean enFy = UiPrefs.isHomeCardFengyun(MainActivity.this);
                        final boolean enIqt = UiPrefs.isHomeCardIqt(MainActivity.this);
                        toast(enFy || enIqt ? "正在打包并挂载桌面卡片，请稍候..." : "未勾选卡片，将恢复原厂样式...");
                        dismissOverlay();
                        bgExecutor.execute(new Runnable() {
                            @Override
                            public void run() {
                                final boolean ok = HomeCardMod.apply(getApplicationContext(), enFy, enIqt, true, false);
                                UiPrefs.pushWidgetConfigToCarPlay(getApplicationContext());
                                UiPrefs.pushMapModeToBridge(getApplicationContext());
                                handler.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        toast(ok ? "桌面卡片已应用并刷新原厂桌面" : "应用失败，请查看底部日志");
                                        refreshAllDashboardAsync();
                                    }
                                });
                            }
                        });
                    }
                }), makeWeightLp(0, px(44.0f), 1.0f, 0, 0, px(8.0f), 0));

        btnRow.addView(makePanelButton("恢复原厂样式", COLOR_TEXT_PRIMARY, 0x22EF4444, 0x55EF4444,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        toast("正在卸载挂载并恢复原厂桌面...");
                        dismissOverlay();
                        bgExecutor.execute(new Runnable() {
                            @Override
                            public void run() {
                                final boolean ok = HomeCardMod.revert(getApplicationContext(), true);
                                if (ok) {
                                    KeepAliveService.markHomeCardUserReverted();
                                }
                                handler.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        toast(ok ? "已恢复原厂桌面样式" : "还原失败，请查看底部日志");
                                        refreshAllDashboardAsync();
                                    }
                                });
                            }
                        });
                    }
                }), makeWeightLp(0, px(44.0f), 1.0f, 0, 0, 0, 0));

        card.addView(btnRow, makeMarginLp(-1, -2, 0, 0, 0, px(6.0f)));

        card.addView(makePanelButton("关闭", COLOR_TEXT_SECONDARY, 0x1AFFFFFF, 0x2EFFFFFF,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismissOverlay();
                    }
                }), makeMarginLp(-1, px(42.0f), 0, 0, 0, 0));

        showModal(overlay, card);
    }

    // ==================== 弹窗 6：原生桌面启动器选择 ====================

    private void openHomeLauncherPickerModal() {
        List<NavBarOverlay.HomeEntry> homes = NavBarOverlay.queryHomeLaunchers(this);
        dismissOverlay();
        FrameLayout overlay = createModalOverlay();
        LinearLayout card = createModalCard(px(540.0f));

        card.addView(makeModalTitle("选择「原生桌面」启动器", "点选后即自动记住，单击主界面「原生桌面」直达该桌面"),
                makeMarginLp(-1, -2, 0, 0, 0, px(12.0f)));

        if (homes.isEmpty()) {
            TextView tv = new TextView(this);
            tv.setText("未查询到第三方/系统桌面列表，将直接发送系统 HOME 指令");
            tv.setTextColor(COLOR_TEXT_SECONDARY);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(14.5f));
            card.addView(tv, makeMarginLp(-1, -2, 0, px(12.0f), 0, px(16.0f)));
        } else {
            ScrollView sc = new ScrollView(this);
            LinearLayout list = new LinearLayout(this);
            list.setOrientation(LinearLayout.VERTICAL);
            for (final NavBarOverlay.HomeEntry he : homes) {
                list.addView(makeModalOptionCard(he.label, he.pkg + "/" + he.cls,
                        COLOR_TEXT_PRIMARY, 0x18FFFFFF, 0x28FFFFFF, new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                UiPrefs.sp(MainActivity.this).edit()
                                        .putString("preferred_home_pkg", he.pkg)
                                        .putString("preferred_home_cls", he.cls)
                                        .apply();
                                dismissOverlay();
                                bootLaunchSatisfied = true;
                                NavBarOverlay.launchHomeEntry(MainActivity.this, he);
                            }
                        }), makeMarginLp(-1, px(66.0f), 0, 0, 0, px(8.0f)));
            }
            sc.addView(list);
            card.addView(sc, makeMarginLp(-1, px(240.0f), 0, 0, 0, px(14.0f)));
        }

        card.addView(makePanelButton("取消", COLOR_TEXT_SECONDARY, 0x1AFFFFFF, 0x22FFFFFF,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismissOverlay();
                    }
                }), new LinearLayout.LayoutParams(-1, px(46.0f)));
        showModal(overlay, card);
    }

    // ==================== 弹窗 7：系统诊断与硬件属性 ====================

    private void openSystemInfoModal() {
        dismissOverlay();
        FrameLayout overlay = createModalOverlay();
        LinearLayout card = createModalCard(px(640.0f));

        card.addView(makeModalTitle("车机系统诊断 · v7.0", "先锋底层服务、物理音源/401焦点、无障碍自启层与硬件属性快照"),
                makeMarginLp(-1, -2, 0, 0, 0, px(12.0f)));

        StringBuilder sb = new StringBuilder();
        sb.append("· 控制服务 (pioneer.pfilesdoperator)：")
                .append(AppControl.servicePresent() ? "已连接" : "未检测到").append("\n");
        sb.append("· 先锋音源控制 (MediaController)：")
                .append(PioneerRadioBridge.isControllerAvailable()
                        ? ("已就绪 | getCurSource(1)=" + PioneerRadioBridge.getCurSource()
                        + " | 已存广播ID=" + UiPrefs.getFmSourceId(this))
                        : "未检测到").append("\n");
        sb.append("· 先锋 401 媒体焦点接口 (usage=17)：")
                .append(PioneerRadioBridge.isTai401FocusSupported() ? "已支持 (4参数隐藏API)" : "标准焦点回退").append("\n");
        sb.append("· 无障碍高优服务 (FloatAccessibilityService)：")
                .append(FloatAccessibilityService.isRunning() ? "已绑定运行中（开机必出悬浮窗）" : "未绑定（点右侧「无障碍守护」卡片可一键激活）").append("\n");
        sb.append("· 当前悬浮球承载层：").append(FloatBubble.getActiveLayerName()).append("\n");
        sb.append("· Android 系统版本：Android ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("· 固件构建版本：").append(Build.DISPLAY).append("\n");
        sb.append("· 硬件平台 / 主板：").append(AppControl.getSysProp("ro.board.platform"))
                .append(" / ").append(Build.HARDWARE).append("\n");
        sb.append("· 屏幕分辨率：").append(lastLayoutW).append(" × ").append(lastLayoutH).append("\n");
        sb.append("· USB / ADB 状态：").append(AppControl.getUsbStatusDetail())
                .append(" | tcp.port=").append(AppControl.getSysProp("service.adb.tcp.port")).append("\n");
        sb.append("· 本机局域网 IP：").append(AppControl.getDeviceIpv4(this)).append("\n");
        sb.append("· 本次开机运行时长：").append(SystemClock.elapsedRealtime() / 1000L).append(" 秒");

        ScrollView scroll = new ScrollView(this);
        TextView infoTv = new TextView(this);
        infoTv.setText(sb.toString());
        infoTv.setTextColor(COLOR_TEXT_SECONDARY);
        infoTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(14.5f));
        infoTv.setLineSpacing(px(5.0f), 1.0f);
        scroll.addView(infoTv);
        card.addView(scroll, makeMarginLp(-1, px(260.0f), 0, 0, 0, px(16.0f)));

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        btnRow.addView(makePanelButton("恢复默认设置", 0xFFFCA5A5, 0x24EF4444, 0x55EF4444,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        clearAllData();
                        dismissOverlay();
                        toast("已重置所有配置为默认值");
                    }
                }), makeWeightLp(0, px(46.0f), 1.0f, 0, 0, px(12.0f), 0));

        btnRow.addView(makePanelButton("关闭", COLOR_TEXT_PRIMARY, 0x1AFFFFFF, 0x33FFFFFF,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismissOverlay();
                    }
                }), new LinearLayout.LayoutParams(px(160.0f), px(46.0f)));

        card.addView(btnRow, new LinearLayout.LayoutParams(-1, -2));
        showModal(overlay, card);
    }

    // ==================== 收音机与通用应用扫描选择器 ====================

    private void updateRadioSubtitle() {
        if (radioSubTv == null) {
            return;
        }
        try {
            SharedPreferences sp = UiPrefs.sp(this);
            String pkg = sp.getString("radio_pkg", "");
            String label = sp.getString("radio_label", "");
            if (pkg != null && !pkg.isEmpty()) {
                String name = (label != null && !label.isEmpty()) ? label : pkg;
                radioSubTv.setText(name + "·长按重绑");
                return;
            }
        } catch (Throwable unused) {
        }
        radioSubTv.setText("点击打开·长按重绑");
    }

    private void handleRadioClick() {
        final Context appCtx = getApplicationContext();
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final boolean mcOk = PioneerRadioBridge.isControllerAvailable();
                if (mcOk) {
                    final int fmId = PioneerRadioBridge.resolveEffectiveFmSourceId(appCtx);
                    if (fmId >= 0) {
                        final PioneerRadioBridge.SwitchResult res = PioneerRadioBridge.switchToSource(appCtx, fmId);
                        handler.post(new Runnable() {
                            @Override
                            public void run() {
                                if (isFinishing() || (Build.VERSION.SDK_INT >= 17 && isDestroyed())) {
                                    return;
                                }
                                toast(res.message);
                                refreshAllDashboardAsync();
                                if (UiPrefs.isRadioLaunchUiAlso(MainActivity.this)) {
                                    SharedPreferences sp = UiPrefs.sp(MainActivity.this);
                                    String savedPkg = sp.getString("radio_pkg", "");
                                    String savedCls = sp.getString("radio_cls", "");
                                    if (savedPkg != null && !savedPkg.isEmpty()) {
                                        launchCandidate(savedPkg, savedCls);
                                        return;
                                    }
                                }
                                if (res.success && UiPrefs.isRadioAutoReturn(MainActivity.this)) {
                                    bootLaunchSatisfied = true;
                                    handler.postDelayed(new Runnable() {
                                        @Override
                                        public void run() {
                                            if (!isFinishing()) {
                                                moveTaskToBack(true);
                                            }
                                        }
                                    }, 220L);
                                }
                            }
                        });
                        return;
                    }
                    // 尚未采集到广播音源 ID：打开广播音源采集与试切面板
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!isFinishing()) {
                                openPioneerRadioModal();
                            }
                        }
                    });
                    return;
                }

                // 非先锋 MediaController 环境回退：启动已绑定的收音机应用，未绑定则打开配置弹窗
                SharedPreferences sp = UiPrefs.sp(appCtx);
                final String savedPkg = sp.getString("radio_pkg", "");
                final String savedCls = sp.getString("radio_cls", "");
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || (Build.VERSION.SDK_INT >= 17 && isDestroyed())) {
                            return;
                        }
                        if (savedPkg != null && !savedPkg.isEmpty() && launchCandidate(savedPkg, savedCls)) {
                            return;
                        }
                        openPioneerRadioModal();
                    }
                });
            }
        });
    }

    private void openPioneerRadioModal() {
        dismissOverlay();
        final Context appCtx = getApplicationContext();
        FrameLayout overlay = createModalOverlay();
        LinearLayout card = createModalCard(px(650.0f));

        card.addView(makeModalTitle("原车广播物理音源切换 (MediaController + 401焦点协同)",
                "切广播前自动释放 401 (CONTENT_TYPE_TAI_WECARFLOW_MEDIA) 媒体焦点，再调 change2Source(1, fmId)"),
                makeMarginLp(-1, -2, 0, 0, 0, px(10.0f)));

        // 1. 实时状态横幅 + 刷新按钮
        LinearLayout statusBox = new LinearLayout(this);
        statusBox.setOrientation(LinearLayout.HORIZONTAL);
        statusBox.setGravity(Gravity.CENTER_VERTICAL);
        statusBox.setPadding(px(14.0f), px(10.0f), px(12.0f), px(10.0f));
        statusBox.setBackground(makeRoundedDrawable(0x1E0EA5E9, 0x440EA5E9, px(13.0f)));

        final TextView statusInfoTv = new TextView(this);
        statusInfoTv.setText("正在读取 MediaController.getCurSource(1)...");
        statusInfoTv.setTextColor(COLOR_TEXT_PRIMARY);
        statusInfoTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(13.5f));
        statusInfoTv.setLineSpacing(px(3.0f), 1.0f);
        statusBox.addView(statusInfoTv, new LinearLayout.LayoutParams(0, -2, 1.0f));

        TextView refreshBtn = makePanelButton("刷新状态", 0xFFBAE6FD, 0x260EA5E9, 0x550EA5E9,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        refreshRadioModalStatusAsync(statusInfoTv);
                        refreshAllDashboardAsync();
                    }
                });
        refreshBtn.setPadding(px(12.0f), 0, px(12.0f), 0);
        statusBox.addView(refreshBtn, makeMarginLp(-2, px(36.0f), px(10.0f), 0, 0, 0));
        card.addView(statusBox, makeMarginLp(-1, -2, 0, 0, 0, px(10.0f)));

        refreshRadioModalStatusAsync(statusInfoTv);

        // 2. 三大核心操作按钮：采集当前电台源 / 立即切广播 / 切回媒体 300
        LinearLayout mainBtns = new LinearLayout(this);
        mainBtns.setOrientation(LinearLayout.HORIZONTAL);

        mainBtns.addView(makePanelButton("采集当前源设为广播", 0xFFDCFCE7, 0x2816A34A, 0x7722C55E,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        bgExecutor.execute(new Runnable() {
                            @Override
                            public void run() {
                                final boolean mcOk = PioneerRadioBridge.isControllerAvailable();
                                final int cur = PioneerRadioBridge.getCurSource();
                                handler.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (!mcOk || cur < 0) {
                                            toast("未读取到先锋 MediaController 当前音源");
                                            return;
                                        }
                                        if (cur == PioneerRadioBridge.SOURCE_ONLINE_MEDIA
                                                || cur == PioneerRadioBridge.SOURCE_PHONE) {
                                            toast("当前音源为 " + cur + " (媒体/电话)，请先按方向盘 MODE 键放响 FM 电台后再点采集");
                                            return;
                                        }
                                        UiPrefs.setFmSourceId(MainActivity.this, cur);
                                        AppLog.i(MainActivity.this, "radio: 已采集并保存广播音源 ID = " + cur);
                                        refreshRadioModalStatusAsync(statusInfoTv);
                                        refreshAllDashboardAsync();
                                        toast("采集成功！已保存广播音源 ID: " + cur);
                                    }
                                });
                            }
                        });
                    }
                }), makeWeightLp(0, px(42.0f), 1.15f, 0, 0, px(8.0f), 0));

        mainBtns.addView(makePanelButton("立即切广播", 0xFFFED7AA, 0x28FB923C, 0x77FB923C,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        final int fmId = PioneerRadioBridge.resolveEffectiveFmSourceId(appCtx);
                        if (fmId < 0) {
                            toast("尚未保存广播音源 ID：可先放响电台点左侧采集，或直接点下方候选音源试切");
                            return;
                        }
                        triggerTestSwitchSource(fmId, false, statusInfoTv);
                    }
                }), makeWeightLp(0, px(42.0f), 0.9f, 0, 0, px(8.0f), 0));

        mainBtns.addView(makePanelButton("切回媒体 (300)", 0xFFDBEAFE, 0x243B82F6, 0x663B82F6,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        triggerTestSwitchSource(PioneerRadioBridge.SOURCE_ONLINE_MEDIA, false, statusInfoTv);
                    }
                }), makeWeightLp(0, px(42.0f), 0.95f, 0, 0, 0, 0));

        card.addView(mainBtns, makeMarginLp(-1, -2, 0, 0, 0, px(10.0f)));

        // 3. 候选音源 ID 一键试切并绑定（优先展示反射发现的常量 + 常见先锋电台源 ID）
        TextView probeTitle = new TextView(this);
        probeTitle.setText("快捷试切并保存广播音源 ID（点击即释放 401 焦点并试切，听到广播即自动保存）：");
        probeTitle.setTextColor(COLOR_TEXT_SECONDARY);
        probeTitle.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(12.5f));
        card.addView(probeTitle, makeMarginLp(-1, -2, 0, 0, 0, px(6.0f)));

        List<PioneerRadioBridge.SourceConstant> candidates = buildRadioProbeCandidates();
        int idx = 0;
        for (int r = 0; r < 2 && idx < candidates.size(); r++) {
            LinearLayout chipRow = new LinearLayout(this);
            chipRow.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 4 && idx < candidates.size(); c++, idx++) {
                final PioneerRadioBridge.SourceConstant sc = candidates.get(idx);
                String btnLabel = sc.name.startsWith("ID ")
                        ? ("源 " + sc.id)
                        : (sc.name + "(" + sc.id + ")");
                TextView btn = makePanelButton(btnLabel,
                        sc.radioLikely ? 0xFFFDE68A : COLOR_TEXT_PRIMARY,
                        sc.radioLikely ? 0x22F59E0B : 0x16FFFFFF,
                        sc.radioLikely ? 0x55F59E0B : 0x28FFFFFF,
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                triggerTestSwitchSource(sc.id, true, statusInfoTv);
                            }
                        });
                btn.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(13.0f));
                chipRow.addView(btn, makeWeightLp(0, px(36.0f), 1.0f,
                        0, 0, c < 3 ? px(7.0f) : 0, 0));
            }
            card.addView(chipRow, makeMarginLp(-1, -2, 0, 0, 0, px(7.0f)));
        }

        // 4. 切源附加行为开关
        final PillSwitch autoBackSw = new PillSwitch(this);
        autoBackSw.setCheckedSilently(UiPrefs.isRadioAutoReturn(this));
        autoBackSw.setOnCheckedChangeListener(new PillSwitch.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(PillSwitch view, boolean isChecked) {
                UiPrefs.sp(MainActivity.this).edit().putBoolean("radio_auto_return", isChecked).apply();
            }
        });
        card.addView(makeModalSwitchRow("切广播后自动退回上一界面",
                "从导航/CarPlay 点悬浮球进来切广播后，自动退回原画面继续看地图", autoBackSw),
                makeMarginLp(-1, px(54.0f), 0, px(3.0f), 0, px(7.0f)));

        LinearLayout uiBindRow = new LinearLayout(this);
        uiBindRow.setOrientation(LinearLayout.HORIZONTAL);
        uiBindRow.setGravity(Gravity.CENTER_VERTICAL);

        final PillSwitch openUiSw = new PillSwitch(this);
        openUiSw.setCheckedSilently(UiPrefs.isRadioLaunchUiAlso(this));
        openUiSw.setOnCheckedChangeListener(new PillSwitch.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(PillSwitch view, boolean isChecked) {
                UiPrefs.sp(MainActivity.this).edit().putBoolean("radio_launch_ui_also", isChecked).apply();
            }
        });
        String boundLabel = UiPrefs.sp(this).getString("radio_label", "");
        String subUiText = (boundLabel != null && !boundLabel.isEmpty())
                ? ("已绑定界面：" + boundLabel)
                : "默认仅切底层物理声音，不跳走画面";
        uiBindRow.addView(makeModalSwitchRow("切源同时打开收音机画面", subUiText, openUiSw),
                makeWeightLp(0, px(54.0f), 1.0f, 0, 0, px(8.0f), 0));

        uiBindRow.addView(makePanelButton("绑定界面...", COLOR_TEXT_SECONDARY, 0x16FFFFFF, 0x28FFFFFF,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openAppPickerForTarget(false);
                    }
                }), new LinearLayout.LayoutParams(px(116.0f), px(54.0f)));

        card.addView(uiBindRow, makeMarginLp(-1, -2, 0, 0, 0, px(12.0f)));

        card.addView(makePanelButton("完成", COLOR_TEXT_PRIMARY, 0x1AFFFFFF, 0x33FFFFFF,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismissOverlay();
                    }
                }), new LinearLayout.LayoutParams(-1, px(44.0f)));

        showModal(overlay, card);
    }

    private List<PioneerRadioBridge.SourceConstant> buildRadioProbeCandidates() {
        List<PioneerRadioBridge.SourceConstant> out = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        seen.add(PioneerRadioBridge.SOURCE_ONLINE_MEDIA);
        seen.add(PioneerRadioBridge.SOURCE_PHONE);

        for (PioneerRadioBridge.SourceConstant sc : PioneerRadioBridge.discoverSourceConstants()) {
            if (seen.add(sc.id)) {
                out.add(sc);
                if (out.size() >= 8) {
                    return out;
                }
            }
        }
        int[] commonPioneerIds = {0, 1, 2, 3, 100, 101, 102, 200, 201};
        for (int id : commonPioneerIds) {
            if (seen.add(id)) {
                out.add(new PioneerRadioBridge.SourceConstant("ID " + id, id, id <= 2 || id == 100 || id == 101));
                if (out.size() >= 8) {
                    break;
                }
            }
        }
        return out;
    }

    private void refreshRadioModalStatusAsync(final TextView statusTv) {
        final Context appCtx = getApplicationContext();
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final boolean mcOk = PioneerRadioBridge.isControllerAvailable();
                final boolean tai401Ok = PioneerRadioBridge.isTai401FocusSupported();
                final int cur = mcOk ? PioneerRadioBridge.getCurSource() : -1;
                final int savedFm = UiPrefs.getFmSourceId(appCtx);
                final int effFm = PioneerRadioBridge.resolveEffectiveFmSourceId(appCtx);
                final String curDesc = PioneerRadioBridge.describeSource(appCtx, cur);
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (statusTv == null) {
                            return;
                        }
                        String line1 = "MediaController: " + (mcOk ? "已连接" : "未检测到")
                                + "  |  401焦点接口: " + (tai401Ok ? "已启用 (usage=17)" : "标准回退");
                        String line2 = "当前实时音源 getCurSource(1): " + (mcOk ? curDesc : "不可用")
                                + "  |  当前广播目标源 ID: "
                                + (savedFm >= 0 ? (savedFm + " (已采集)") : (effFm >= 0 ? (effFm + " (自动匹配)") : "未采集"));
                        statusTv.setText(line1 + "\n" + line2);
                    }
                });
            }
        });
    }

    private void triggerTestSwitchSource(final int targetId, final boolean saveAsFmIfNon300, final TextView statusTv) {
        final Context appCtx = getApplicationContext();
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final PioneerRadioBridge.SwitchResult res = PioneerRadioBridge.switchToSource(appCtx, targetId);
                if (saveAsFmIfNon300 && targetId != PioneerRadioBridge.SOURCE_ONLINE_MEDIA
                        && targetId != PioneerRadioBridge.SOURCE_PHONE && res.controllerAvailable) {
                    UiPrefs.setFmSourceId(appCtx, targetId);
                    AppLog.i(appCtx, "radio: 已将广播音源 ID 更新为 " + targetId);
                }
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        toast(res.message);
                        refreshRadioModalStatusAsync(statusTv);
                        refreshAllDashboardAsync();
                    }
                });
            }
        });
    }

    private void openAppPickerForTarget(final boolean forAutostart) {
        toast("正在扫描车机已安装应用...");
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final List<AppCandidate> all = scanCandidateApps();
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || (Build.VERSION.SDK_INT >= 17 && isDestroyed())) {
                            return;
                        }
                        showAppPickerModal(all, forAutostart);
                    }
                });
            }
        });
    }

    private List<AppCandidate> scanCandidateApps() {
        List<AppCandidate> result = new ArrayList<>();
        Set<String> seenPkgs = new HashSet<>();
        PackageManager pm = getPackageManager();
        String selfPkg = getPackageName();

        try {
            Intent mainIntent = new Intent(Intent.ACTION_MAIN);
            mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> list = pm.queryIntentActivities(mainIntent, 0);
            if (list != null) {
                for (ResolveInfo ri : list) {
                    if (ri.activityInfo == null) {
                        continue;
                    }
                    String pkg = ri.activityInfo.packageName;
                    String cls = ri.activityInfo.name;
                    if (pkg == null || pkg.equals(selfPkg) || seenPkgs.contains(pkg)) {
                        continue;
                    }
                    seenPkgs.add(pkg);
                    CharSequence cs = ri.loadLabel(pm);
                    String label = cs != null ? cs.toString().trim() : pkg;
                    Drawable icon = null;
                    try {
                        icon = ri.loadIcon(pm);
                    } catch (Throwable ignored) {
                    }
                    result.add(new AppCandidate(pkg, cls, label, icon, isRadioLike(pkg, label)));
                }
            }
        } catch (Throwable unused) {
        }

        try {
            Intent rawMain = new Intent(Intent.ACTION_MAIN);
            List<ResolveInfo> rawList = pm.queryIntentActivities(rawMain, 0);
            if (rawList != null) {
                for (ResolveInfo ri : rawList) {
                    if (ri.activityInfo == null || !ri.activityInfo.exported) {
                        continue;
                    }
                    String pkg = ri.activityInfo.packageName;
                    String cls = ri.activityInfo.name;
                    if (pkg == null || pkg.equals(selfPkg) || seenPkgs.contains(pkg)) {
                        continue;
                    }
                    CharSequence cs = ri.loadLabel(pm);
                    String label = cs != null ? cs.toString().trim() : pkg;
                    if (isRadioOrMediaPkg(pkg, label)) {
                        seenPkgs.add(pkg);
                        Drawable icon = null;
                        try {
                            icon = ri.loadIcon(pm);
                        } catch (Throwable ignored) {
                        }
                        result.add(new AppCandidate(pkg, cls, label, icon, isRadioLike(pkg, label)));
                    }
                }
            }
        } catch (Throwable unused) {
        }

        try {
            List<ApplicationInfo> apps = pm.getInstalledApplications(0);
            if (apps != null) {
                for (ApplicationInfo ai : apps) {
                    String pkg = ai.packageName;
                    if (pkg == null || pkg.equals(selfPkg) || seenPkgs.contains(pkg)) {
                        continue;
                    }
                    Intent launch = pm.getLaunchIntentForPackage(pkg);
                    if (launch != null && launch.getComponent() != null) {
                        seenPkgs.add(pkg);
                        CharSequence cs = pm.getApplicationLabel(ai);
                        String label = cs != null ? cs.toString().trim() : pkg;
                        Drawable icon = null;
                        try {
                            icon = pm.getApplicationIcon(ai);
                        } catch (Throwable ignored) {
                        }
                        result.add(new AppCandidate(pkg, launch.getComponent().getClassName(),
                                label, icon, isRadioLike(pkg, label)));
                    }
                }
            }
        } catch (Throwable unused) {
        }

        Collections.sort(result, new Comparator<AppCandidate>() {
            @Override
            public int compare(AppCandidate a, AppCandidate b) {
                if (a.highlightMatch != b.highlightMatch) {
                    return a.highlightMatch ? -1 : 1;
                }
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        return result;
    }

    private boolean isRadioLike(String pkg, String label) {
        String p = pkg == null ? "" : pkg.toLowerCase(Locale.US);
        String l = label == null ? "" : label.toLowerCase(Locale.US);
        return l.contains("收音") || l.contains("电台") || l.contains("广播")
                || l.contains("radio") || l.contains("tuner") || l.equals("fm")
                || p.contains("radio") || p.contains("tuner") || p.endsWith(".fm");
    }

    private boolean isRadioOrMediaPkg(String pkg, String label) {
        if (isRadioLike(pkg, label)) {
            return true;
        }
        String p = pkg == null ? "" : pkg.toLowerCase(Locale.US);
        String l = label == null ? "" : label.toLowerCase(Locale.US);
        return l.contains("多媒体") || l.contains("音乐") || l.contains("音源")
                || p.contains("pioneer") || p.contains("gtmc") || p.contains("media") || p.contains("music");
    }

    private void bindRadioApp(AppCandidate item) {
        try {
            UiPrefs.sp(this).edit()
                    .putString("radio_pkg", item.pkg)
                    .putString("radio_cls", item.cls != null ? item.cls : "")
                    .putString("radio_label", item.label != null ? item.label : item.pkg)
                    .apply();
        } catch (Throwable unused) {
        }
        updateRadioSubtitle();
    }

    private boolean launchCandidate(String pkg, String cls) {
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        bootLaunchSatisfied = true;
        return AppControl.launchPackageOrComponent(this, pkg, cls);
    }

    private void showAppPickerModal(List<AppCandidate> apps, final boolean forAutostart) {
        dismissOverlay();
        FrameLayout overlay = createModalOverlay();
        LinearLayout card = createModalCard(px(620.0f));

        card.addView(makeModalTitle(
                forAutostart ? "选择开机自启动目标应用" : "选择「收音机」快捷绑定应用",
                forAutostart ? "点选后开机与熄火唤醒将自动拉起该应用" : "点选一次即自动记住，后续点收音机卡片直达"),
                makeMarginLp(-1, -2, 0, 0, 0, px(12.0f)));

        ScrollView scroll = new ScrollView(this);
        LinearLayout listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);

        if (apps == null || apps.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("未扫描到可用应用");
            empty.setTextColor(COLOR_TEXT_MUTED);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(15.0f));
            empty.setPadding(0, px(20.0f), 0, px(20.0f));
            empty.setGravity(Gravity.CENTER);
            listBox.addView(empty, new LinearLayout.LayoutParams(-1, -2));
        } else {
            for (final AppCandidate item : apps) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(px(14.0f), px(9.0f), px(14.0f), px(9.0f));
                boolean hl = !forAutostart && item.highlightMatch;
                row.setBackground(makeCardBackground(hl ? 0x22FB923C : 0x14FFFFFF,
                        hl ? 0x66FB923C : 0x1EFFFFFF, px(13.0f), COLOR_RIPPLE));
                row.setClickable(true);
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (forAutostart) {
                            saveAutostartTarget(item.pkg, item.cls != null ? item.cls : "", item.label);
                            setBootStart(true);
                            updateLocalSummaryViews();
                            dismissOverlay();
                            toast("已设开机自启：" + item.label);
                        } else {
                            bindRadioApp(item);
                            UiPrefs.sp(MainActivity.this).edit().putBoolean("radio_launch_ui_also", true).apply();
                            toast("已绑定收音机界面：" + item.label);
                            openPioneerRadioModal();
                        }
                    }
                });

                ImageView iconView = new ImageView(this);
                if (item.icon != null) {
                    iconView.setImageDrawable(item.icon);
                } else {
                    iconView.setImageResource(R.drawable.ic_apps);
                    iconView.setColorFilter(COLOR_BLUE, PorterDuff.Mode.SRC_IN);
                }
                iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
                LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(px(36.0f), px(36.0f));
                iLp.rightMargin = px(12.0f);
                row.addView(iconView, iLp);

                LinearLayout tb = new LinearLayout(this);
                tb.setOrientation(LinearLayout.VERTICAL);

                TextView nameTv = new TextView(this);
                nameTv.setText(hl ? ("★ " + item.label + " (推荐)") : item.label);
                nameTv.setTextColor(hl ? 0xFFFED7AA : COLOR_TEXT_PRIMARY);
                nameTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(16.0f));
                nameTv.setTypeface(Typeface.DEFAULT_BOLD);
                nameTv.setIncludeFontPadding(false);
                nameTv.setSingleLine(true);
                tb.addView(nameTv);

                TextView pkgTv = new TextView(this);
                pkgTv.setText(item.pkg);
                pkgTv.setTextColor(COLOR_TEXT_MUTED);
                pkgTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(12.0f));
                pkgTv.setIncludeFontPadding(false);
                pkgTv.setSingleLine(true);
                tb.addView(pkgTv);

                row.addView(tb, new LinearLayout.LayoutParams(0, -2, 1.0f));
                listBox.addView(row, makeMarginLp(-1, -2, 0, 0, 0, px(7.0f)));
            }
        }

        scroll.addView(listBox);
        card.addView(scroll, makeMarginLp(-1, px(320.0f), 0, 0, 0, px(14.0f)));

        card.addView(makePanelButton("取消", COLOR_TEXT_PRIMARY, 0x1AFFFFFF, 0x33FFFFFF,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismissOverlay();
                    }
                }), new LinearLayout.LayoutParams(-1, px(46.0f)));

        showModal(overlay, card);
    }

    // ==================== 重启车机弹窗 ====================

    private void confirmReboot() {
        dismissOverlay();
        FrameLayout overlay = createModalOverlay();
        LinearLayout card = createModalCard(px(520.0f));

        card.addView(makeModalTitle("重启车机系统", "请选择重启方式"),
                makeMarginLp(-1, -2, 0, 0, 0, px(14.0f)));

        card.addView(makeModalOptionCard("快速重启（重启安卓框架）",
                "仅重启 Android 桌面与系统服务，耗时短",
                COLOR_BLUE, 0x223B82F6, 0x553B82F6, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismissOverlay();
                        executeReboot(true);
                    }
                }), makeMarginLp(-1, px(74.0f), 0, 0, 0, px(10.0f)));

        card.addView(makeModalOptionCard("完整重启（冷重启车机）",
                "彻底重启车机硬件与内核",
                COLOR_RED, 0x22EF4444, 0x55EF4444, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismissOverlay();
                        executeReboot(false);
                    }
                }), makeMarginLp(-1, px(74.0f), 0, 0, 0, px(16.0f)));

        card.addView(makePanelButton("取消", COLOR_TEXT_SECONDARY, 0x1AFFFFFF, 0x22FFFFFF,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismissOverlay();
                    }
                }), new LinearLayout.LayoutParams(-1, px(46.0f)));

        showModal(overlay, card);
    }

    private void executeReboot(final boolean soft) {
        toast(soft ? "正在请求快速重启..." : "正在请求完整冷重启...");
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final boolean ready = AppControl.channelReady();
                final boolean ok;
                if (!ready) {
                    ok = false;
                } else if (soft) {
                    AppLog.i(MainActivity.this, "reboot: 执行快速软重启 zygote");
                    ok = AppControl.exec("setprop ctl.restart zygote") || AppControl.exec("killall zygote");
                } else {
                    AppLog.i(MainActivity.this, "reboot: 执行完整冷重启");
                    ok = AppControl.exec("svc power reboot") || AppControl.exec("reboot");
                }
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!ready) {
                            toast("无控制通道，无法执行系统重启");
                        } else if (!ok) {
                            toast("重启指令被拒绝");
                        }
                    }
                });
            }
        });
    }

    // ==================== 偏好开关底层读写 ====================

    private boolean floatEnabledPref() {
        return UiPrefs.isFloatOn(this);
    }

    private void setFloatEnabled(boolean enabled) {
        final Context appCtx = getApplicationContext();
        FloatBubble.app = appCtx;
        if (!enabled) {
            UiPrefs.sp(this).edit().putBoolean("float_on", false).apply();
            KeepAliveService.sync(appCtx);
            FloatBubble.hide();
            AppLog.i(appCtx, "float: 用户关闭桌面悬浮监控");
            toast("悬浮监控已关闭");
            return;
        }

        UiPrefs.sp(this).edit().putBoolean("float_on", true).apply();
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final boolean granted = AppControl.ensureSystemPrivileges(appCtx, true);
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || (Build.VERSION.SDK_INT >= 17 && isDestroyed())) {
                            return;
                        }
                        if (granted || FloatBubble.hasPermission()) {
                            KeepAliveService.sync(appCtx);
                            FloatBubble.syncVisibilityForCurrentScreen();
                            updateLocalSummaryViews();
                            refreshAllDashboardAsync();
                            toast(FloatBubble.showInApp()
                                    ? "悬浮监控已开启"
                                    : "悬浮监控已开启（离开主界面自动显示，系统无障碍开机自启已就绪）");
                        } else {
                            waitingOverlayPerm = true;
                            toast("请在设置中允许显示在其他应用上层");
                            FloatBubble.requestPermission(MainActivity.this);
                        }
                    }
                });
            }
        });
    }

    private boolean autoJumpEnabled() {
        try {
            return UiPrefs.sp(this).getBoolean("auto_jump", false);
        } catch (Throwable unused) {
            return false;
        }
    }

    private void setAutoJump(boolean enabled) {
        UiPrefs.sp(this).edit().putBoolean("auto_jump", enabled).apply();
    }

    private int autoJumpSec() {
        try {
            int v = UiPrefs.sp(this).getInt("auto_jump_sec", 2);
            for (int s : AUTO_JUMP_SECS) {
                if (s == v) {
                    return v;
                }
            }
        } catch (Throwable unused) {
        }
        return 2;
    }

    private void setBootStart(boolean enabled) {
        final Context appCtx = getApplicationContext();
        UiPrefs.sp(this).edit().putBoolean("boot_start", enabled).apply();
        KeepAliveService.sync(appCtx);
        if (enabled) {
            bgExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    AppControl.ensureSystemPrivileges(appCtx, true);
                }
            });
        }
    }

    private void startCountdown() {
        if (countLabel == null) {
            return;
        }
        endAt = System.currentTimeMillis() + autoJumpSec() * 1000L;
        countdownRunning = true;
        countLabel.setVisibility(View.VISIBLE);
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    private void cancelCountdown() {
        if (countdownRunning) {
            countdownRunning = false;
            handler.removeCallbacks(ticker);
            hideCountLabel();
        }
    }

    private void hideCountLabel() {
        if (countLabel != null) {
            countLabel.setVisibility(View.GONE);
        }
    }

    // ==================== 页面跳转与弹窗底座 ====================

    private void launchFengyun() {
        bootLaunchSatisfied = true;
        String[] candidates = {
                FENGYUN_PKG + "/" + FENGYUN_PKG + ".MainActivity",
                FENGYUN_PKG + "/" + FENGYUN_PKG + ".ui.MainActivity",
                FENGYUN_PKG + "/" + FENGYUN_PKG + ".activity.MainActivity",
                FENGYUN_PKG + "/" + FENGYUN_PKG + ".activity.WelcomeActivity"
        };
        for (String comp : candidates) {
            int slash = comp.indexOf('/');
            try {
                Intent intent = new Intent();
                intent.setComponent(new ComponentName(comp.substring(0, slash), comp.substring(slash + 1)));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
                AppLog.i(this, "carplay: 启动丰云悦享 -> OK");
                return;
            } catch (Throwable unused) {
            }
        }
        if (AppControl.launchPackageOrComponent(this, FENGYUN_PKG, "")) {
            AppLog.i(this, "carplay: 启动丰云悦享 -> OK");
            return;
        }
        toast("丰云悦享启动失败（未找到 " + FENGYUN_PKG + "）");
    }

    private void open(String[] components, String fallbackAction, String title) {
        bootLaunchSatisfied = true;
        for (String comp : components) {
            int slash = comp.indexOf('/');
            if (slash > 0) {
                String pkg = comp.substring(0, slash);
                String cls = comp.substring(slash + 1);
                if (cls.startsWith(".")) {
                    cls = pkg + cls;
                }
                try {
                    Intent intent = new Intent();
                    intent.setComponent(new ComponentName(pkg, cls));
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(intent);
                    showNavBarAfterLaunch();
                    return;
                } catch (Throwable unused) {
                }
            }
        }
        if (fallbackAction != null) {
            try {
                Intent intent = new Intent(fallbackAction);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
                showNavBarAfterLaunch();
                return;
            } catch (Throwable unused) {
            }
        }
        toast("打开失败：" + title);
    }

    private void showNavBarAfterLaunch() {
        final Context appCtx = getApplicationContext();
        FloatBubble.app = appCtx;
        if (FloatBubble.hasPermission()) {
            FloatBubble.showWithNavTools(appCtx);
            return;
        }
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final boolean granted = AppControl.ensureSystemPrivileges(appCtx, true);
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (granted || FloatBubble.hasPermission()) {
                            FloatBubble.showWithNavTools(appCtx);
                        }
                    }
                });
            }
        });
    }

    private LinearLayout makeModalTitle(String title, String sub) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);

        TextView tTv = new TextView(this);
        tTv.setText(title);
        tTv.setTextColor(COLOR_TEXT_PRIMARY);
        tTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(21.0f));
        tTv.setTypeface(Typeface.DEFAULT_BOLD);
        tTv.setIncludeFontPadding(false);
        box.addView(tTv);

        if (sub != null && !sub.isEmpty()) {
            TextView sTv = new TextView(this);
            sTv.setText(sub);
            sTv.setTextColor(COLOR_TEXT_SECONDARY);
            sTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(13.5f));
            sTv.setIncludeFontPadding(false);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(-2, -2);
            sLp.topMargin = px(4.0f);
            box.addView(sTv, sLp);
        }
        return box;
    }

    private LinearLayout makeModalOptionCard(String title, String subtitle,
                                             int titleColor, int fillColor, int strokeColor,
                                             View.OnClickListener listener) {
        LinearLayout option = new LinearLayout(this);
        option.setOrientation(LinearLayout.HORIZONTAL);
        option.setGravity(Gravity.CENTER_VERTICAL);
        option.setPadding(px(16.0f), 0, px(14.0f), 0);
        option.setBackground(makeCardBackground(fillColor, strokeColor, px(13.0f), COLOR_RIPPLE));
        option.setClickable(true);
        option.setOnClickListener(listener);

        LinearLayout textBox = new LinearLayout(this);
        textBox.setOrientation(LinearLayout.VERTICAL);

        TextView tTv = new TextView(this);
        tTv.setText(title);
        tTv.setTextColor(titleColor);
        tTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(17.5f));
        tTv.setTypeface(Typeface.DEFAULT_BOLD);
        tTv.setIncludeFontPadding(false);
        tTv.setSingleLine(true);
        tTv.setEllipsize(TextUtils.TruncateAt.END);
        textBox.addView(tTv);

        TextView sTv = new TextView(this);
        sTv.setText(subtitle);
        sTv.setTextColor(COLOR_TEXT_SECONDARY);
        sTv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(12.5f));
        sTv.setIncludeFontPadding(false);
        sTv.setSingleLine(true);
        sTv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(-2, -2);
        sLp.topMargin = px(3.0f);
        textBox.addView(sTv, sLp);

        option.addView(textBox, new LinearLayout.LayoutParams(0, -2, 1.0f));

        ImageView arrow = new ImageView(this);
        arrow.setImageResource(R.drawable.ic_chevron_right);
        arrow.setColorFilter(titleColor, PorterDuff.Mode.SRC_IN);
        option.addView(arrow, new LinearLayout.LayoutParams(px(18.0f), px(18.0f)));
        return option;
    }

    private FrameLayout makeIconBadge(int iconRes, int iconTint, int bgColor,
                                      int boxSize, int cornerRadius, int iconSize) {
        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(makeRoundedDrawable(bgColor, 0, cornerRadius));
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(iconTint, PorterDuff.Mode.SRC_IN);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        badge.addView(icon, new FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER));
        badge.setMinimumWidth(boxSize);
        badge.setMinimumHeight(boxSize);
        return badge;
    }

    private FrameLayout createModalOverlay() {
        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(0xB805080F);
        overlay.setClickable(true);
        overlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismissOverlay();
            }
        });
        return overlay;
    }

    private LinearLayout createModalCard(int widthPx) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(px(22.0f), px(20.0f), px(22.0f), px(20.0f));
        card.setBackground(makeRoundedDrawable(0xF6101824, 0x33FFFFFF, px(20.0f)));
        card.setClickable(true);
        card.setMinimumWidth(widthPx);
        return card;
    }

    private void showModal(FrameLayout overlay, LinearLayout card) {
        int winW = lastLayoutW > 0 ? lastLayoutW : getResources().getDisplayMetrics().widthPixels;
        int maxW = winW > 0 ? Math.round(winW * 0.92f) : px(640.0f);
        int cardW = Math.min(maxW, Math.max(card.getMinimumWidth(), px(360.0f)));
        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(cardW, -2);
        cardLp.gravity = Gravity.CENTER;
        overlay.addView(card, cardLp);
        rootView.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        activeOverlay = overlay;
    }

    private void dismissOverlay() {
        if (activeOverlay != null && rootView != null) {
            try {
                rootView.removeView(activeOverlay);
            } catch (Throwable unused) {
            }
            activeOverlay = null;
        }
    }

    private TextView makePanelButton(String text, int textColor, int fillColor, int strokeColor,
                                     View.OnClickListener listener) {
        TextView btn = new TextView(this);
        btn.setText(text);
        btn.setTextColor(textColor);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(15.5f));
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setIncludeFontPadding(false);
        btn.setBackground(makeCardBackground(fillColor, strokeColor, px(11.0f), COLOR_RIPPLE));
        btn.setClickable(true);
        btn.setOnClickListener(listener);
        return btn;
    }

    private LinearLayout.LayoutParams makeMarginLp(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.setMargins(l, t, r, b);
        return lp;
    }

    private LinearLayout.LayoutParams makeWeightLp(int w, int h, float weight, int l, int t, int r, int b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h, weight);
        lp.setMargins(l, t, r, b);
        return lp;
    }

    private GradientDrawable makeRoundedDrawable(int fillColor, int strokeColor, int radiusPx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(fillColor);
        gd.setCornerRadius(radiusPx);
        if (strokeColor != 0) {
            gd.setStroke(Math.max(1, px(1.1f)), strokeColor);
        }
        return gd;
    }

    private Drawable makeCardBackground(int fillColor, int strokeColor, int radiusPx, int rippleColor) {
        return wrapRipple(makeRoundedDrawable(fillColor, strokeColor, radiusPx), rippleColor);
    }

    private Drawable wrapRipple(Drawable content, int rippleColor) {
        if (Build.VERSION.SDK_INT >= 21) {
            return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, null);
        }
        return content;
    }

    private void clearAllData() {
        try {
            UiPrefs.sp(this).edit().clear().putBoolean("_dp_migrated", true).apply();
        } catch (Throwable unused) {
        }
        AppLog.clear(this);
        cancelCountdown();
        updateLocalSummaryViews();
        KeepAliveService.sync(this);
        FloatBubble.setVisible(false);
        refreshAllDashboardAsync();
    }

    private void toast(String msg) {
        try {
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
        } catch (Throwable unused) {
        }
    }
}
