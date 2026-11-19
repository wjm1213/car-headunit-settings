package com.tencent.mm;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.method.ScrollingMovementMethod;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 车机设置主界面：
 * - 系统设置快捷入口（应用 / 存储 / 设置 / Wi-Fi / 蓝牙）
 * - 开屏 2 秒自动跳转 CarPlay（丰云悦享），任意触摸即取消
 * - 桌面悬浮球开关与缩放/性能模式调节
 * - 预装车机应用（高德 / 腾讯 / 语音 / 爱趣听）启停控制
 */
public class MainActivity extends Activity {
    private static final long AUTO_JUMP_MS = 2000L;
    private static final String FENGYUN_PKG = "com.gtmc.app.fengyunyx.b819";
    private static final String PREF_UI = "ui_pref";

    private static final String[] APP_MANAGER = {
            "com.android.settings/com.android.settings.applications.ManageApplications",
            "com.android.settings/com.android.settings.apps.ManageApplicationsActivity",
            "com.android.settings/com.android.settings.Settings$ManageApplicationsActivity",
            "com.android.settings/com.android.settings.applications.ManageApplicationsActivity",
            "com.android.settings/com.android.settings.Settings$ManageApplicationsBatteryActivity",
            "com.android.settings/com.android.settings.applications.AppsFilterActivity"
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
            "com.android.settings/com.android.settings.deviceinfo.Memory",
            "com.android.settings/com.android.settings.deviceinfo.StorageVolumeSettingsActivity"
    };
    private static final String[] SETTINGS_MAIN = {
            "com.android.settings/com.android.settings.Settings",
            "com.android.settings/com.android.settings.SettingsActivity",
            "com.android.settings/com.android.settings.Settings$TopLevelSettingsActivity",
            "com.android.settings/com.android.settings.SubSettings"
    };

    private static final int[] FLOAT_PERCENTS = {100, 125, 150};
    private static final String[] FLOAT_PERCENT_NAMES = {"100%", "125%", "150%"};
    private static final String[] CTRL_PKGS = {
            "com.autonavi.amapauto",
            "com.tencent.wecarnavi",
            "com.tencent.wecarspeech",
            "com.tencent.wecarflow"
    };
    private static final String[] CTRL_LABELS = {"高德", "腾讯", "语音", "爱趣听"};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor();

    private final Switch[] ctrlSwitch = new Switch[CTRL_PKGS.length];
    private final TextView[] ctrlLabel = new TextView[CTRL_PKGS.length];
    private final LinearLayout[] ctrlUnit = new LinearLayout[CTRL_PKGS.length];

    private float scale;
    private FrameLayout rootView;
    private Switch autoSwitch;
    private Switch floatSwitch;
    private Switch bootSwitch;
    private TextView countLabel;
    private TextView sizeChip;
    private PopupWindow sizePopup;

    private boolean countdownRunning;
    private long endAt;
    private boolean syncingSwitch;
    private boolean syncingCtrl;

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
                    countLabel.setText(sec + "s 后进入 CarPlay（点击取消）");
                }
                handler.postDelayed(this, 100L);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applyFullscreen();
        try {
            FloatBubble.app = getApplicationContext();
            buildUi();
            FloatBubble.refresh();
        } catch (Throwable th) {
            toast("界面初始化失败：" + th.getClass().getSimpleName());
            finish();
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
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            applyFullscreen();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updatePillText();
        updateFloatPillText();
        updateBootPillText();
        updateSizeChip();
        syncSizeChip();
        refreshCtrlStatesAsync();
        FloatBubble.app = getApplicationContext();
        FloatBubble.setVisible(false);
        if (autoJumpEnabled()) {
            startCountdown();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        // 离开页面时取消倒计时，避免后台突然拉起 CarPlay 抢占前台
        cancelCountdown();
        FloatBubble.app = getApplicationContext();
        if (floatEnabledPref()) {
            FloatBubble.setVisible(true);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        cancelCountdown();
        if (sizePopup != null && sizePopup.isShowing()) {
            sizePopup.dismiss();
            sizePopup = null;
        }
        bgExecutor.shutdownNow();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getAction() == MotionEvent.ACTION_DOWN) {
            cancelCountdown();
        }
        return super.dispatchTouchEvent(ev);
    }

    private boolean floatEnabledPref() {
        try {
            return getSharedPreferences(PREF_UI, 0).getBoolean("float_on", false);
        } catch (Throwable unused) {
            return false;
        }
    }

    private void updateFloatPillText() {
        if (floatSwitch == null) {
            return;
        }
        syncingSwitch = true;
        floatSwitch.setChecked(floatEnabledPref());
        styleToggle(floatSwitch, floatSwitch.isChecked());
        syncingSwitch = false;
    }

    private void setFloatEnabled(boolean enabled) {
        try {
            getSharedPreferences(PREF_UI, 0).edit().putBoolean("float_on", enabled).apply();
        } catch (Throwable unused) {
        }
        updateFloatPillText();
        if (enabled) {
            if (!FloatBubble.hasPermission()) {
                toast("需要允许显示在上层");
                FloatBubble.requestPermission(this);
            } else {
                FloatBubble.app = getApplicationContext();
                FloatBubble.setVisible(false);
                toast("浮窗已开启（离开本界面后出现）");
            }
        } else {
            FloatBubble.hide();
            toast("浮窗已关闭");
        }
    }

    private boolean autoJumpEnabled() {
        try {
            return getSharedPreferences(PREF_UI, 0).getBoolean("auto_jump", false);
        } catch (Throwable unused) {
            return false;
        }
    }

    private void setAutoJump(boolean enabled) {
        try {
            getSharedPreferences(PREF_UI, 0).edit().putBoolean("auto_jump", enabled).apply();
        } catch (Throwable unused) {
        }
    }

    private void startCountdown() {
        if (countLabel == null) {
            return;
        }
        endAt = System.currentTimeMillis() + AUTO_JUMP_MS;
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

    private void updatePillText() {
        if (autoSwitch == null) {
            return;
        }
        syncingSwitch = true;
        autoSwitch.setChecked(autoJumpEnabled());
        styleToggle(autoSwitch, autoSwitch.isChecked());
        syncingSwitch = false;
    }

    private boolean bootStartEnabled() {
        try {
            return getSharedPreferences(PREF_UI, 0).getBoolean("boot_start", false);
        } catch (Throwable unused) {
            return false;
        }
    }

    private void setBootStart(boolean enabled) {
        try {
            getSharedPreferences(PREF_UI, 0).edit().putBoolean("boot_start", enabled).apply();
        } catch (Throwable unused) {
        }
    }

    private void updateBootPillText() {
        if (bootSwitch == null) {
            return;
        }
        syncingSwitch = true;
        bootSwitch.setChecked(bootStartEnabled());
        styleToggle(bootSwitch, bootSwitch.isChecked());
        syncingSwitch = false;
    }

    private int px(float v) {
        return Math.round(v * scale);
    }

    private int sp(float v) {
        return px(v);
    }

    private void buildUi() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int sw = dm.widthPixels > 0 ? dm.widthPixels : 1280;
        int sh = dm.heightPixels > 0 ? dm.heightPixels : 720;
        scale = Math.min(sw / 1280.0f, sh / 720.0f);

        rootView = new FrameLayout(this);

        // 右上角版本号（点击可打开诊断与重置面板）
        String versionName = "";
        try {
            versionName = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        if (versionName != null && !versionName.isEmpty()) {
            TextView verView = new TextView(this);
            verView.setText("v" + versionName);
            verView.setTextColor(0xFFB6BDC3);
            verView.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(26.0f));
            verView.setIncludeFontPadding(false);
            verView.setClickable(true);
            verView.setFocusable(true);
            verView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showProbe();
                }
            });
            FrameLayout.LayoutParams verLp = new FrameLayout.LayoutParams(-2, px(34.0f));
            verLp.gravity = Gravity.TOP | Gravity.END;
            verLp.rightMargin = px(40.0f);
            verLp.topMargin = px(30.0f);
            rootView.addView(verView, verLp);
        }

        // 倒计时提示标签
        countLabel = new TextView(this);
        countLabel.setTextColor(0xFFFF6B6B);
        countLabel.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(22.0f));
        countLabel.setIncludeFontPadding(false);
        countLabel.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        countLabel.setVisibility(View.GONE);
        FrameLayout.LayoutParams countLp = new FrameLayout.LayoutParams(-2, px(36.0f));
        countLp.gravity = Gravity.TOP | Gravity.END;
        countLp.rightMargin = px(130.0f);
        countLp.topMargin = px(30.0f);
        rootView.addView(countLabel, countLp);

        // 左侧功能卡片区
        int left = px(24.0f);
        int cardW = px(400.0f);
        int topStart = px(28.0f);
        int cardH = px(74.0f);
        int gap = px(12.0f);
        int step = cardH + gap;

        addCard(rootView, left, topStart, cardW, cardH, "应用", 0xFF3D7FFF,
                APP_MANAGER, Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS, 0xFFF2F5F6);
        addCard(rootView, left, topStart + step, cardW, cardH, "存储", 0xFF2E95E6,
                STORAGE, Settings.ACTION_INTERNAL_STORAGE_SETTINGS, 0xFFF2F5F6);
        addCard(rootView, left, topStart + step * 2, cardW, cardH, "设置", 0xFF6A8FFF,
                SETTINGS_MAIN, Settings.ACTION_SETTINGS, 0xFFF2F5F6);

        // 第 4 行：Wi-Fi 与蓝牙并排
        int halfW = px(190.0f);
        addCard(rootView, left, topStart + step * 3, halfW, cardH, "Wi-Fi", 0xFF34C759,
                WIFI, Settings.ACTION_WIFI_SETTINGS, 0xFFF2F5F6);
        addCard(rootView, left + halfW + px(20.0f), topStart + step * 3, halfW, cardH, "蓝牙", 0xFF0A84FF,
                BLUETOOTH, Settings.ACTION_BLUETOOTH_SETTINGS, 0xFFF2F5F6);

        // 第 5 行：跳转 & 浮窗开关
        Switch[] switches = addSwitchRow(rootView, left, topStart + step * 4, cardW, cardH,
                "跳转", new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        if (syncingSwitch) {
                            return;
                        }
                        setAutoJump(isChecked);
                        if (isChecked) {
                            toast("已开启：2 秒无操作自动切 CarPlay");
                            startCountdown();
                        } else {
                            toast("已关闭自动跳转");
                            cancelCountdown();
                        }
                    }
                },
                "浮窗", new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        if (syncingSwitch) {
                            return;
                        }
                        setFloatEnabled(isChecked);
                        syncSizeChip();
                    }
                });
        autoSwitch = switches[0];
        floatSwitch = switches[1];
        updatePillText();
        updateFloatPillText();

        // 第 6 行：开机自启开关 + 系统重启按钮
        int bootW = px(244.0f);
        int rebootW = px(140.0f);
        bootSwitch = addSingleSwitchCard(rootView, left, topStart + step * 5, bootW, cardH,
                "开机自启", 0xFF3D7FFF, new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                        if (syncingSwitch) {
                            return;
                        }
                        setBootStart(isChecked);
                        toast(isChecked ? "已开启：车机开机后自动启动本软件" : "已关闭开机自启");
                    }
                });
        updateBootPillText();
        addRebootCard(rootView, left + bootW + px(16.0f), topStart + step * 5, rebootW, cardH);
        updateBootPillText();

        // 左下角 CarPlay 图标
        ImageView carplayBtn = new ImageView(this);
        carplayBtn.setImageResource(R.drawable.ic_carplay);
        carplayBtn.setScaleType(ImageView.ScaleType.FIT_CENTER);
        carplayBtn.setClickable(true);
        carplayBtn.setFocusable(true);
        carplayBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchFengyun();
            }
        });
        FrameLayout.LayoutParams carplayLp = new FrameLayout.LayoutParams(px(92.0f), px(92.0f));
        carplayLp.gravity = Gravity.BOTTOM | Gravity.START;
        carplayLp.leftMargin = px(24.0f);
        carplayLp.bottomMargin = px(26.0f);
        rootView.addView(carplayBtn, carplayLp);

        // 底部右侧容器：浮球尺寸按钮 + 可横向滚动的应用启停开关
        LinearLayout bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER_VERTICAL);

        addSizeBar(bottomBar, px(180.0f), px(76.0f));
        addAppToggles(bottomBar, px(76.0f));

        FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(-1, px(76.0f));
        barLp.gravity = Gravity.BOTTOM | Gravity.START;
        barLp.leftMargin = px(140.0f);
        barLp.rightMargin = px(24.0f);
        barLp.bottomMargin = px(26.0f);
        rootView.addView(bottomBar, barLp);

        setContentView(rootView);
    }

    private Switch addSingleSwitchCard(FrameLayout parent, int left, int top, int width, int height,
                                       String title, int strokeColor,
                                       final CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setPadding(px(18.0f), 0, px(14.0f), 0);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setClickable(true);
        card.setFocusable(true);

        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(0x1AFFFFFF);
        bg.setCornerRadius(px(16.0f));
        bg.setStroke(px(2.0f), strokeColor);
        card.setBackground(bg);

        TextView label = new TextView(this);
        label.setText(title);
        label.setTextColor(0xFFF2F5F6);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(24.0f));
        label.setIncludeFontPadding(false);
        label.setSingleLine(true);
        card.addView(label, new LinearLayout.LayoutParams(0, -2, 1.0f));

        final Switch sw = new Switch(this);
        sw.setShowText(false);
        sw.setChecked(false);
        styleToggle(sw, false);
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                styleToggle((Switch) buttonView, isChecked);
                listener.onCheckedChanged(buttonView, isChecked);
            }
        });

        FrameLayout swBox = scaledSwitch(sw, 72.0f);
        LinearLayout.LayoutParams swLp = (LinearLayout.LayoutParams) swBox.getLayoutParams();
        swLp.leftMargin = px(8.0f);
        card.addView(swBox, swLp);

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sw.setChecked(!sw.isChecked());
            }
        });

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, height);
        lp.leftMargin = left;
        lp.topMargin = top;
        parent.addView(card, lp);
        return sw;
    }

    private void addRebootCard(FrameLayout parent, int left, int top, int width, int height) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setPadding(px(14.0f), 0, px(14.0f), 0);
        card.setGravity(Gravity.CENTER);
        card.setClickable(true);
        card.setFocusable(true);

        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(0x22FF5252);
        bg.setCornerRadius(px(16.0f));
        bg.setStroke(px(2.0f), 0xFFFF5252);
        card.setBackground(bg);

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_reboot);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(px(28.0f), px(28.0f));
        iconLp.rightMargin = px(8.0f);
        card.addView(icon, iconLp);

        TextView label = new TextView(this);
        label.setText("重启");
        label.setTextColor(0xFFFF8A8A);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(24.0f));
        label.setIncludeFontPadding(false);
        label.setSingleLine(true);
        card.addView(label);

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmReboot();
            }
        });

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, height);
        lp.leftMargin = left;
        lp.topMargin = top;
        parent.addView(card, lp);
    }

    private void confirmReboot() {
        try {
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("系统重启")
                    .setMessage("请选择重启方式：\n· 快速重启（软重启）：仅重启系统桌面与框架，速度快\n· 完整重启（冷重启）：完整重启车机硬件与系统")
                    .setPositiveButton("快速重启", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            executeReboot(true);
                        }
                    })
                    .setNeutralButton("完整重启", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            executeReboot(false);
                        }
                    })
                    .setNegativeButton("取消", null)
                    .show();
        } catch (Throwable unused) {
            executeReboot(true);
        }
    }

    private void executeReboot(final boolean soft) {
        toast(soft ? "正在请求快速重启（软重启）..." : "正在请求完整重启...");
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final boolean ready = AppControl.channelReady();
                final boolean ok;
                if (!ready) {
                    ok = false;
                } else if (soft) {
                    ok = AppControl.exec("setprop ctl.restart zygote") || AppControl.exec("killall zygote");
                } else {
                    ok = AppControl.exec("svc power reboot") || AppControl.exec("reboot");
                }
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || (Build.VERSION.SDK_INT >= 17 && isDestroyed())) {
                            return;
                        }
                        if (!ready) {
                            toast("没有 root 通道，无法重启车机");
                        } else if (!ok) {
                            toast(soft ? "快速重启指令被系统拒绝，可尝试完整重启" : "重启指令被系统拒绝");
                        }
                    }
                });
            }
        });
    }

    private void addCard(FrameLayout parent, int left, int top, int width, int height,
                         final String title, int strokeColor, final String[] components,
                         final String fallbackAction, int textColor) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setPadding(px(18.0f), 0, px(16.0f), 0);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setClickable(true);
        card.setFocusable(true);

        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(0x1AFFFFFF);
        bg.setCornerRadius(px(16.0f));
        bg.setStroke(px(2.0f), strokeColor);
        card.setBackground(bg);

        TextView label = new TextView(this);
        label.setText(title);
        label.setTextColor(textColor);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(26.0f));
        label.setIncludeFontPadding(false);
        card.addView(label);

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(components, fallbackAction, title);
            }
        });

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, height);
        lp.leftMargin = left;
        lp.topMargin = top;
        parent.addView(card, lp);
    }

    private void addSizeBar(LinearLayout parent, int width, int height) {
        sizeChip = new TextView(this);
        sizeChip.setGravity(Gravity.CENTER);
        sizeChip.setIncludeFontPadding(false);
        sizeChip.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(24.0f));
        sizeChip.setTextColor(0xFFF2F5F6);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x1AFFFFFF);
        bg.setCornerRadius(px(20.0f));
        bg.setStroke(px(2.0f), 0xFFFFFFFF);
        sizeChip.setBackground(bg);
        sizeChip.setClickable(true);
        sizeChip.setFocusable(true);
        sizeChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleSizePopup();
            }
        });

        updateSizeChip();
        syncSizeChip();

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, height);
        lp.rightMargin = px(20.0f);
        parent.addView(sizeChip, lp);
    }

    private void updateSizeChip() {
        if (sizeChip != null) {
            sizeChip.setText(FloatBubble.currentPercent() + "%  ▾");
        }
    }

    private void syncSizeChip() {
        if (sizeChip == null) {
            return;
        }
        boolean enabled = floatEnabledPref();
        sizeChip.setVisibility(enabled ? View.VISIBLE : View.GONE);
        if (!enabled && sizePopup != null) {
            sizePopup.dismiss();
            sizePopup = null;
        }
    }

    private void toggleSizePopup() {
        if (sizePopup != null && sizePopup.isShowing()) {
            sizePopup.dismiss();
            sizePopup = null;
            return;
        }

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(px(2.0f), px(2.0f), px(2.0f), px(2.0f));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF20B121C);
        bg.setCornerRadius(px(14.0f));
        bg.setStroke(px(2.0f), 0xFF3D7FFF);
        container.setBackground(bg);

        int current = FloatBubble.currentPercent();
        for (int i = 0; i < FLOAT_PERCENTS.length; i++) {
            final int idx = i;
            final int pct = FLOAT_PERCENTS[i];
            TextView item = new TextView(this);
            item.setText(FLOAT_PERCENT_NAMES[i]);
            item.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            item.setIncludeFontPadding(false);
            item.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(24.0f));
            item.setTextColor(pct == current ? 0xFFFFFFFF : 0xFF8FA7C4);
            item.setPadding(px(18.0f), 0, px(14.0f), 0);
            item.setClickable(true);
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    FloatBubble.setPercentFromApp(getApplicationContext(), pct);
                    updateSizeChip();
                    if (sizePopup != null) {
                        sizePopup.dismiss();
                        sizePopup = null;
                    }
                    toast("浮球大小：" + FLOAT_PERCENT_NAMES[idx]);
                }
            });
            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(-1, px(34.0f));
            itemLp.bottomMargin = px(6.0f);
            container.addView(item, itemLp);
        }

        LinearLayout statsRow = new LinearLayout(this);
        statsRow.setOrientation(LinearLayout.HORIZONTAL);
        statsRow.setGravity(Gravity.CENTER_VERTICAL);
        statsRow.setPadding(px(18.0f), 0, px(4.0f), 0);

        TextView statsLabel = new TextView(this);
        statsLabel.setText("性能");
        statsLabel.setTextColor(0xFFE7EBEE);
        statsLabel.setIncludeFontPadding(false);
        statsLabel.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(22.0f));
        statsRow.addView(statsLabel, new LinearLayout.LayoutParams(0, -1, 1.0f));

        final Switch statsSwitch = new Switch(this);
        boolean statsOn = FloatBubble.statsOn();
        statsSwitch.setChecked(statsOn);
        styleToggle(statsSwitch, statsOn);
        statsSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                FloatBubble.setStatsOn(getApplicationContext(), isChecked);
                styleToggle(statsSwitch, isChecked);
            }
        });
        statsRow.addView(scaledSwitch(statsSwitch, 60.0f), new LinearLayout.LayoutParams(-2, -1));

        LinearLayout.LayoutParams statsLp = new LinearLayout.LayoutParams(-1, px(36.0f));
        statsLp.topMargin = px(4.0f);
        container.addView(statsRow, statsLp);

        int popupW = px(180.0f);
        int popupH = px(160.0f);
        sizePopup = new PopupWindow(container, popupW, popupH, true);
        sizePopup.setBackgroundDrawable(new ColorDrawable(0));
        sizePopup.setOutsideTouchable(true);

        int[] loc = new int[2];
        sizeChip.getLocationInWindow(loc);
        sizePopup.showAtLocation(sizeChip, Gravity.NO_GRAVITY, loc[0], loc[1] - popupH - px(8.0f));
    }

    private void addAppToggles(LinearLayout parent, int height) {
        HorizontalScrollView scrollView = new HorizontalScrollView(this);
        scrollView.setHorizontalScrollBarEnabled(false);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        for (int i = 0; i < CTRL_PKGS.length; i++) {
            final int idx = i;
            LinearLayout unit = new LinearLayout(this);
            unit.setOrientation(LinearLayout.HORIZONTAL);
            unit.setGravity(Gravity.CENTER_VERTICAL);
            unit.setPadding(px(18.0f), 0, px(18.0f), 0);
            ctrlUnit[i] = unit;

            TextView label = new TextView(this);
            label.setText(CTRL_LABELS[i]);
            label.setTextColor(0xFFFFFFFF);
            label.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(22.0f));
            label.setIncludeFontPadding(false);
            label.setSingleLine(true);
            ctrlLabel[i] = label;
            unit.addView(label, new LinearLayout.LayoutParams(-2, -2));

            final Switch sw = new Switch(this);
            sw.setShowText(false);
            sw.setChecked(false);
            sw.setEnabled(false);
            styleToggle(sw, false);
            ctrlSwitch[i] = sw;

            unit.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1.0f));
            LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(-2, -2);
            swLp.leftMargin = px(8.0f);
            unit.addView(scaledSwitch(sw, 60.0f), swLp);

            sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    if (syncingCtrl) {
                        return;
                    }
                    styleToggle(sw, isChecked);
                    applyCtrlChange(idx, isChecked);
                }
            });

            unit.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (sw.isEnabled()) {
                        sw.setChecked(!sw.isChecked());
                    } else {
                        toast("没有 root 通道或未安装，无法启停（" + CTRL_LABELS[idx] + "）");
                    }
                }
            });

            GradientDrawable unitBg = new GradientDrawable();
            unitBg.setColor(0x1AFFFFFF);
            unitBg.setCornerRadius(px(20.0f));
            unitBg.setStroke(px(2.0f), 0xFFFFFFFF);
            unit.setBackground(unitBg);

            LinearLayout.LayoutParams unitLp = new LinearLayout.LayoutParams(px(195.0f), height);
            if (i > 0) {
                unitLp.leftMargin = px(16.0f);
            }
            row.addView(unit, unitLp);
        }

        scrollView.addView(row);
        parent.addView(scrollView, new LinearLayout.LayoutParams(0, height, 1.0f));
        refreshCtrlStatesAsync();
    }

    private void styleToggle(Switch sw, boolean checked) {
        if (sw == null || Build.VERSION.SDK_INT < 23) {
            return;
        }
        sw.setTrackTintList(ColorStateList.valueOf(checked ? 0xFF2E6AFF : 0xFFB40000));
        sw.setThumbTintList(ColorStateList.valueOf(0xFFFFFFFF));
    }

    private FrameLayout scaledSwitch(Switch sw, float targetWidthDp) {
        sw.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int mw = sw.getMeasuredWidth();
        int mh = sw.getMeasuredHeight();
        if (mw <= 0 || mh <= 0) {
            mw = px(76.0f);
            mh = px(40.0f);
        }
        float ratio = Math.min(1.0f, px(targetWidthDp) / (float) mw);
        sw.setScaleX(ratio);
        sw.setScaleY(ratio);

        FrameLayout wrapper = new FrameLayout(this);
        wrapper.setClipChildren(false);
        wrapper.addView(sw, new FrameLayout.LayoutParams(mw, mh, Gravity.CENTER));
        wrapper.setLayoutParams(new LinearLayout.LayoutParams(Math.round(mw * ratio), Math.round(mh * ratio)));
        return wrapper;
    }

    private void refreshCtrlStatesAsync() {
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final boolean ready = AppControl.channelReady();
                final int[] states = new int[CTRL_PKGS.length];
                for (int i = 0; i < CTRL_PKGS.length; i++) {
                    states[i] = AppControl.state(getApplicationContext(), CTRL_PKGS[i]);
                }
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || (Build.VERSION.SDK_INT >= 17 && isDestroyed())) {
                            return;
                        }
                        applyCtrlStatesToUi(ready, states);
                    }
                });
            }
        });
    }

    private void applyCtrlStatesToUi(boolean ready, int[] states) {
        syncingCtrl = true;
        for (int i = 0; i < CTRL_PKGS.length; i++) {
            if (ctrlSwitch[i] == null) {
                continue;
            }
            int st = states[i];
            boolean enabled = (st == AppControl.STATE_ENABLED);
            ctrlSwitch[i].setChecked(enabled);
            styleToggle(ctrlSwitch[i], enabled);
            ctrlSwitch[i].setEnabled(st != AppControl.STATE_MISSING && ready);

            if (ctrlLabel[i] != null) {
                ctrlLabel[i].setTextColor(0xFFFFFFFF);
                ctrlLabel[i].setText(st == AppControl.STATE_MISSING
                        ? (CTRL_LABELS[i] + "(未装)")
                        : CTRL_LABELS[i]);
            }
        }
        syncingCtrl = false;
    }

    private void applyCtrlChange(final int idx, final boolean enable) {
        final String pkg = CTRL_PKGS[idx];
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final boolean ok = AppControl.setEnabled(getApplicationContext(), pkg, enable);
                final boolean ready = AppControl.channelReady();
                final int[] states = new int[CTRL_PKGS.length];
                for (int i = 0; i < CTRL_PKGS.length; i++) {
                    states[i] = AppControl.state(getApplicationContext(), CTRL_PKGS[i]);
                }
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || (Build.VERSION.SDK_INT >= 17 && isDestroyed())) {
                            return;
                        }
                        applyCtrlStatesToUi(ready, states);
                        if (ok) {
                            toast(CTRL_LABELS[idx] + (enable ? " 已启用" : " 已停用"));
                        } else {
                            toast(CTRL_LABELS[idx] + " 切换失败" + (ready ? "（系统拒绝）" : "（无 root 通道）"));
                        }
                    }
                });
            }
        });
    }

    private Switch[] addSwitchRow(FrameLayout parent, int left, int top, int width, int height,
                                  String label1, CompoundButton.OnCheckedChangeListener listener1,
                                  String label2, CompoundButton.OnCheckedChangeListener listener2) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(20.0f), 0, px(20.0f), 0);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x1AFFFFFF);
        bg.setCornerRadius(px(16.0f));
        bg.setStroke(px(2.0f), 0xFF3D7FFF);
        row.setBackground(bg);

        Switch[] result = new Switch[2];
        String[] labels = {label1, label2};
        CompoundButton.OnCheckedChangeListener[] listeners = {listener1, listener2};

        for (int i = 0; i < 2; i++) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.HORIZONTAL);
            cell.setGravity(Gravity.CENTER_VERTICAL);
            cell.setClickable(true);
            cell.setFocusable(true);
            cell.setPadding(px(6.0f), 0, px(6.0f), 0);

            TextView tv = new TextView(this);
            tv.setText(labels[i]);
            tv.setTextColor(0xFFF2F5F6);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(26.0f));
            tv.setIncludeFontPadding(false);
            tv.setSingleLine(true);
            cell.addView(tv, new LinearLayout.LayoutParams(0, -2, 1.0f));

            final Switch sw = new Switch(this);
            sw.setShowText(false);
            sw.setChecked(false);
            styleToggle(sw, false);
            final CompoundButton.OnCheckedChangeListener targetListener = listeners[i];
            sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    styleToggle((Switch) buttonView, isChecked);
                    targetListener.onCheckedChanged(buttonView, isChecked);
                }
            });

            FrameLayout swBox = scaledSwitch(sw, 76.0f);
            LinearLayout.LayoutParams swLp = (LinearLayout.LayoutParams) swBox.getLayoutParams();
            swLp.leftMargin = px(8.0f);
            cell.addView(swBox, swLp);

            result[i] = sw;
            cell.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    sw.setChecked(!sw.isChecked());
                }
            });

            LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, -2, 1.0f);
            if (i == 1) {
                cellLp.leftMargin = px(20.0f);
            }
            row.addView(cell, cellLp);
        }

        FrameLayout.LayoutParams rowLp = new FrameLayout.LayoutParams(width, height);
        rowLp.leftMargin = left;
        rowLp.topMargin = top;
        parent.addView(row, rowLp);
        return result;
    }

    private void launchFengyun() {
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
                return;
            } catch (Throwable unused) {
            }
        }
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(FENGYUN_PKG);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(launch);
                return;
            }
        } catch (Throwable unused) {
        }
        toast("丰云悦享启动失败（未找到 " + FENGYUN_PKG + "）");
    }

    private void open(String[] components, String fallbackAction, String title) {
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
                return;
            } catch (Throwable unused) {
            }
        }
        toast("打开失败：" + title + "（该页面可能被系统屏蔽）");
    }

    private void showProbe() {
        if (rootView == null) {
            return;
        }
        try {
            final FrameLayout overlay = new FrameLayout(this);
            overlay.setBackgroundColor(0xE60A0E14);
            overlay.setClickable(true);

            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);

            TextView info = new TextView(this);
            info.setText("设置与诊断\n\n"
                    + "· 自动跳转：开启后进入主界面 2 秒无操作自动切 CarPlay\n"
                    + "· 浮窗：开启后离开本界面显示在桌面，长按 0.6 秒锁定/解锁拖动\n"
                    + "· 开机自启：开启后车机开机完成自动拉起本软件\n"
                    + "· 系统重启：通过车机控制通道执行系统重启（需确认）\n"
                    + "· 性能监控：点击浮球尺寸按钮可开启 CPU / 运存 / 温度实时显示\n"
                    + "· 通道状态：" + (AppControl.servicePresent() ? "检测到车机控制服务" : "未检测到车机控制服务") + "\n"
                    + "· 清除数据：所有开关与浮球位置恢复默认");
            info.setTextColor(0xFFE9EEF3);
            info.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(22.0f));
            info.setPadding(px(28.0f), px(28.0f), px(28.0f), px(16.0f));
            info.setMovementMethod(ScrollingMovementMethod.getInstance());

            ScrollView scroll = new ScrollView(this);
            scroll.addView(info);

            LinearLayout btnRow = new LinearLayout(this);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            btnRow.setGravity(Gravity.CENTER_VERTICAL);
            btnRow.setPadding(px(20.0f), px(10.0f), px(20.0f), px(20.0f));

            btnRow.addView(makePanelButton("清除数据 / 恢复默认", 0xFFFF6B6B, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    clearAllData();
                    rootView.removeView(overlay);
                    toast("已清除：所有开关恢复默认");
                }
            }), new LinearLayout.LayoutParams(0, px(54.0f), 1.0f));

            btnRow.addView(makePanelButton("关闭", 0xFF9AA7AE, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    rootView.removeView(overlay);
                }
            }), new LinearLayout.LayoutParams(px(160.0f), px(54.0f)));

            box.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1.0f));
            box.addView(btnRow, new LinearLayout.LayoutParams(-1, -2));

            overlay.addView(box, new FrameLayout.LayoutParams(-1, -1));
            rootView.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        } catch (Throwable unused) {
            toast("面板打开失败");
        }
    }

    private TextView makePanelButton(String text, int color, View.OnClickListener listener) {
        TextView btn = new TextView(this);
        btn.setText(text);
        btn.setTextColor(color);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp(20.0f));
        btn.setGravity(Gravity.CENTER);
        btn.setIncludeFontPadding(false);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x22FFFFFF);
        bg.setCornerRadius(px(10.0f));
        bg.setStroke(px(1.0f), 0x44FFFFFF);
        btn.setBackground(bg);
        btn.setClickable(true);
        btn.setFocusable(true);
        btn.setOnClickListener(listener);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -1);
        lp.setMargins(px(8.0f), 0, px(8.0f), 0);
        btn.setLayoutParams(lp);
        return btn;
    }

    private void clearAllData() {
        try {
            getSharedPreferences(PREF_UI, 0).edit().clear().apply();
        } catch (Throwable unused) {
        }
        cancelCountdown();
        updatePillText();
        updateFloatPillText();
        updateBootPillText();
        updateBootPillText();
        updateSizeChip();
        syncSizeChip();
        FloatBubble.setVisible(false);
    }

    private void toast(String msg) {
        try {
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
        } catch (Throwable unused) {
        }
    }
}
