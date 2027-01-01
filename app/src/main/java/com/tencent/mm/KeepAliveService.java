package com.tencent.mm;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 轻量前台保活、多轮悬浮球巡检与自启唤醒服务：
 * - 在开启悬浮球、开机自启或 ADB 自启任一开关时常驻守护；
 * - 开机/唤醒后执行多轮延时授权与悬浮球置顶重挂（+1.2s / +4.5s / +9.5s），彻底解决通道未就绪或被原厂桌面图层覆盖问题；
 * - 支持无线 ADB / 有线 ADB 开机自动拉起，以及熄火休眠（SCREEN_OFF -> SCREEN_ON >= 5s）重新点火自动唤醒。
 */
public class KeepAliveService extends Service {
    private static final String CHANNEL_ID = "headunit_float_keepalive";
    private static final int NOTIFY_ID = 1001;
    private static final String EXTRA_BOOT_LAUNCH = "trigger_boot_launch";

    private static final long BOOT_STAGE1_DELAY_MS = 2600L;
    private static final long BOOT_STAGE2_DELAY_MS = 6200L;
    private static final long WAKE_STAGE1_DELAY_MS = 1200L;
    private static final long WAKE_STAGE2_DELAY_MS = 3800L;
    private static final long MIN_SLEEP_DURATION_MS = 5000L;

    private static volatile boolean adbBootTasksExecuted;
    private static volatile boolean homeCardBootApplied;
    private static volatile boolean bootWakeHandled;

    public static boolean isBootWakeHandled() {
        return bootWakeHandled;
    }

    public static void markHomeCardUserReverted() {
        homeCardBootApplied = true;
    }

    public static void resetHomeCardBootState() {
        homeCardBootApplied = false;
    }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private BroadcastReceiver screenReceiver;
    private boolean bootSequenceInFlight;
    private long firstBootTriggerElapsed;
    private long screenOffElapsed;

    private final Runnable floatWave1Runnable = new Runnable() {
        @Override
        public void run() {
            ensurePrivilegeAndFloatAsync(false);
        }
    };

    private final Runnable floatWave2Runnable = new Runnable() {
        @Override
        public void run() {
            ensurePrivilegeAndFloatAsync(true);
        }
    };

    private final Runnable floatWave3Runnable = new Runnable() {
        @Override
        public void run() {
            ensurePrivilegeAndFloatAsync(true);
        }
    };

    private final Runnable homeCardWave1Runnable = new Runnable() {
        @Override
        public void run() {
            ensureHomeCardMountedAsync("boot_wave1", true);
        }
    };

    private final Runnable homeCardWave2Runnable = new Runnable() {
        @Override
        public void run() {
            ensureHomeCardMountedAsync("boot_wave2", true);
        }
    };

    private final Runnable homeCardWave3Runnable = new Runnable() {
        @Override
        public void run() {
            ensureHomeCardMountedAsync("boot_wave3", true);
        }
    };

    private final Runnable bootStage1Runnable = new Runnable() {
        @Override
        public void run() {
            if (!UiPrefs.isBootStart(KeepAliveService.this)) {
                bootSequenceInFlight = false;
                return;
            }
            if (!FloatBubble.mainActivityResumed && !MainActivity.bootLaunchSatisfied) {
                dispatchAutostartTarget();
            }
        }
    };

    private final Runnable bootStage2Runnable = new Runnable() {
        @Override
        public void run() {
            bootSequenceInFlight = false;
            if (!UiPrefs.isBootStart(KeepAliveService.this)) {
                return;
            }
            if (!FloatBubble.mainActivityResumed && !MainActivity.bootLaunchSatisfied) {
                dispatchAutostartTarget();
            }
        }
    };

    private final Runnable wakeStage1Runnable = new Runnable() {
        @Override
        public void run() {
            ensurePrivilegeAndFloatAsync(true);
            ensureHomeCardMountedAsync("wake_stage1", true);
            if (!UiPrefs.isBootStart(KeepAliveService.this)) {
                return;
            }
            if (!FloatBubble.mainActivityResumed && !MainActivity.bootLaunchSatisfied) {
                dispatchAutostartTarget();
            }
        }
    };

    private final Runnable wakeStage2Runnable = new Runnable() {
        @Override
        public void run() {
            ensurePrivilegeAndFloatAsync(false);
            ensureHomeCardMountedAsync("wake_stage2", true);
            if (!UiPrefs.isBootStart(KeepAliveService.this)) {
                return;
            }
            if (!FloatBubble.mainActivityResumed && !MainActivity.bootLaunchSatisfied) {
                dispatchAutostartTarget();
            }
        }
    };

    public static void sync(Context context) {
        if (context == null) {
            return;
        }
        Context appCtx = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        FloatBubble.app = appCtx;
        Intent intent = new Intent(appCtx, KeepAliveService.class);
        boolean shouldRun = UiPrefs.needBackgroundDaemon(appCtx);
        try {
            if (shouldRun) {
                if (Build.VERSION.SDK_INT >= 26) {
                    appCtx.startForegroundService(intent);
                } else {
                    appCtx.startService(intent);
                }
            } else {
                appCtx.stopService(intent);
            }
        } catch (Throwable unused) {
        }
    }

    public static void startFromBoot(Context context, boolean triggerBootLaunch) {
        if (context == null) {
            return;
        }
        Context appCtx = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        FloatBubble.app = appCtx;
        Intent intent = new Intent(appCtx, KeepAliveService.class);
        intent.putExtra(EXTRA_BOOT_LAUNCH, triggerBootLaunch);
        intent.putExtra("from_boot_event", true);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                appCtx.startForegroundService(intent);
            } else {
                appCtx.startService(intent);
            }
        } catch (Throwable unused) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        startAsForeground();
        registerScreenWakeReceiver();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        final Context appCtx = getApplicationContext();
        FloatBubble.app = appCtx;

        startAsForeground();

        if (!UiPrefs.needBackgroundDaemon(appCtx)) {
            stopSelf();
            return START_NOT_STICKY;
        }

        ensurePrivilegeAndFloatAsync(false);

        boolean fromBootEvent = intent != null && intent.getBooleanExtra("from_boot_event", false);
        if (fromBootEvent) {
            bootWakeHandled = true;
        }
        boolean needHomeCardMount = UiPrefs.isHomeCardBoot(appCtx) && !homeCardBootApplied;
        if (fromBootEvent || SystemClock.elapsedRealtime() < 180000L || needHomeCardMount) {
            runBootHardwareAutostartOnce(appCtx);
            if (needHomeCardMount) {
                scheduleMultiWaveHomeCardEnsure();
            }
            if (UiPrefs.isFloatOn(appCtx) && (fromBootEvent || SystemClock.elapsedRealtime() < 180000L)) {
                scheduleMultiWaveFloatEnsure();
            }
        }

        if (UiPrefs.isBootStart(appCtx) && intent != null && intent.getBooleanExtra(EXTRA_BOOT_LAUNCH, false)) {
            scheduleBootLaunchSequence();
        }

        return START_STICKY;
    }

    private void ensurePrivilegeAndFloatAsync(final boolean forceTopRefresh) {
        final Context appCtx = getApplicationContext();
        worker.execute(new Runnable() {
            @Override
            public void run() {
                AppControl.ensureSystemPrivileges(appCtx, true);
                if (UiPrefs.isFloatOn(appCtx)) {
                    FloatBubble.ensureOnTop(appCtx, forceTopRefresh);
                }
            }
        });
    }

    private void scheduleMultiWaveFloatEnsure() {
        mainHandler.removeCallbacks(floatWave1Runnable);
        mainHandler.removeCallbacks(floatWave2Runnable);
        mainHandler.removeCallbacks(floatWave3Runnable);
        mainHandler.postDelayed(floatWave1Runnable, 1200L);
        mainHandler.postDelayed(floatWave2Runnable, 4500L);
        mainHandler.postDelayed(floatWave3Runnable, 9500L);
    }

    private void scheduleMultiWaveHomeCardEnsure() {
        mainHandler.removeCallbacks(homeCardWave1Runnable);
        mainHandler.removeCallbacks(homeCardWave2Runnable);
        mainHandler.removeCallbacks(homeCardWave3Runnable);
        mainHandler.postDelayed(homeCardWave1Runnable, 3500L);
        mainHandler.postDelayed(homeCardWave2Runnable, 9500L);
        mainHandler.postDelayed(homeCardWave3Runnable, 18000L);
    }

    private void ensureHomeCardMountedAsync(final String reason, final boolean watchCarPlayForeground) {
        final Context appCtx = getApplicationContext();
        if (!UiPrefs.isHomeCardBoot(appCtx)) {
            return;
        }
        worker.execute(new Runnable() {
            @Override
            public void run() {
                if (!UiPrefs.isHomeCardBoot(appCtx)) {
                    return;
                }
                if (HomeCardMod.isFullyMounted()) {
                    homeCardBootApplied = true;
                    return;
                }
                if (!AppControl.channelReady()) {
                    AppLog.i(appCtx, "home_card[" + reason + "]: 控制通道未就绪，等待下次巡检重试");
                    return;
                }
                boolean ok = HomeCardMod.apply(appCtx,
                        UiPrefs.isHomeCardFengyun(appCtx),
                        UiPrefs.isHomeCardIqt(appCtx),
                        true,
                        watchCarPlayForeground);
                if (ok && HomeCardMod.isFullyMounted()) {
                    homeCardBootApplied = true;
                    UiPrefs.pushWidgetConfigToCarPlay(appCtx);
                    UiPrefs.pushMapModeToBridge(appCtx);
                    AppLog.i(appCtx, "home_card[" + reason + "]: 巡检自动挂载成功");
                }
            }
        });
    }

    private void runBootHardwareAutostartOnce(final Context appCtx) {
        final boolean needAdb = !adbBootTasksExecuted
                && (UiPrefs.isWirelessAdbBoot(appCtx) || UiPrefs.isUsbAdbBoot(appCtx));
        final boolean needHomeCard = !homeCardBootApplied && UiPrefs.isHomeCardBoot(appCtx);
        if (!needAdb && !needHomeCard) {
            return;
        }
        worker.execute(new Runnable() {
            @Override
            public void run() {
                // 等待先锋底层控制通道就绪（最多等待约 20 秒）
                for (int i = 0; i < 40; i++) {
                    if (AppControl.channelReady()) {
                        break;
                    }
                    try {
                        Thread.sleep(500L);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                if (!AppControl.channelReady()) {
                    AppLog.i(appCtx, "adb_autostart: 控制通道20s仍未就绪，将由后续巡检继续重试");
                    return;
                }
                // 优先在拉起自启动 App 之前挂载桌面双卡片并刷新原厂桌面，同时启用 CarPlay 前台防覆盖守护
                if (UiPrefs.isHomeCardBoot(appCtx) && !homeCardBootApplied) {
                    if (HomeCardMod.isFullyMounted()) {
                        homeCardBootApplied = true;
                    } else {
                        boolean ok = HomeCardMod.apply(appCtx,
                                UiPrefs.isHomeCardFengyun(appCtx),
                                UiPrefs.isHomeCardIqt(appCtx),
                                true,
                                true);
                        if (ok && HomeCardMod.isFullyMounted()) {
                            homeCardBootApplied = true;
                        }
                    }
                    UiPrefs.pushWidgetConfigToCarPlay(appCtx);
                    UiPrefs.pushMapModeToBridge(appCtx);
                }
                if (!adbBootTasksExecuted) {
                    adbBootTasksExecuted = true;
                    if (UiPrefs.isUsbAdbBoot(appCtx)) {
                        AppControl.setUsbAdbEnabled(appCtx, true);
                    }
                    if (UiPrefs.isWirelessAdbBoot(appCtx)) {
                        AppControl.setWirelessAdbEnabled(appCtx, true);
                    }
                }
                AppLog.i(appCtx, "=== autostart end uptime=" + SystemClock.elapsedRealtime() + "ms ===");
            }
        });
    }

    private void scheduleBootLaunchSequence() {
        long now = SystemClock.elapsedRealtime();
        if (firstBootTriggerElapsed == 0L) {
            firstBootTriggerElapsed = now;
        }
        if (bootSequenceInFlight
                || (MainActivity.bootLaunchSatisfied && (now - firstBootTriggerElapsed) < 60000L)) {
            return;
        }
        bootSequenceInFlight = true;
        MainActivity.bootLaunchSatisfied = false;
        mainHandler.removeCallbacks(bootStage1Runnable);
        mainHandler.removeCallbacks(bootStage2Runnable);
        mainHandler.postDelayed(bootStage1Runnable, BOOT_STAGE1_DELAY_MS);
        mainHandler.postDelayed(bootStage2Runnable, BOOT_STAGE2_DELAY_MS);
    }

    private void dispatchAutostartTarget() {
        final Context appCtx = getApplicationContext();
        worker.execute(new Runnable() {
            @Override
            public void run() {
                AppControl.executeAutostartTarget(appCtx);
            }
        });
    }

    private void registerScreenWakeReceiver() {
        if (screenReceiver != null) {
            return;
        }
        screenReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null) {
                    return;
                }
                String action = intent.getAction();
                if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                    screenOffElapsed = SystemClock.elapsedRealtime();
                    mainHandler.removeCallbacks(wakeStage1Runnable);
                    mainHandler.removeCallbacks(wakeStage2Runnable);
                } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
                    long offAt = screenOffElapsed;
                    screenOffElapsed = 0L;
                    if (offAt > 0L && (SystemClock.elapsedRealtime() - offAt) >= MIN_SLEEP_DURATION_MS) {
                        AppLog.i(KeepAliveService.this, "wake: 检测到熄火休眠唤醒，刷新守护与悬浮层");
                        MainActivity.bootLaunchSatisfied = false;
                        mainHandler.removeCallbacks(wakeStage1Runnable);
                        mainHandler.removeCallbacks(wakeStage2Runnable);
                        mainHandler.postDelayed(wakeStage1Runnable, WAKE_STAGE1_DELAY_MS);
                        mainHandler.postDelayed(wakeStage2Runnable, WAKE_STAGE2_DELAY_MS);
                    }
                }
            }
        };
        try {
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            registerReceiver(screenReceiver, filter);
        } catch (Throwable unused) {
            screenReceiver = null;
        }
    }

    @Override
    public void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        if (screenReceiver != null) {
            try {
                unregisterReceiver(screenReceiver);
            } catch (Throwable unused) {
            }
            screenReceiver = null;
        }
        worker.shutdownNow();
        try {
            stopForeground(true);
        } catch (Throwable unused) {
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void startAsForeground() {
        try {
            boolean floatOn = UiPrefs.isFloatOn(this);
            boolean bootOn = UiPrefs.isBootStart(this);
            String desc;
            if (floatOn && bootOn) {
                desc = "无障碍悬浮监控与开机唤醒守护中";
            } else if (bootOn) {
                desc = "开机与熄火唤醒守护运行中";
            } else if (floatOn) {
                desc = "桌面悬浮监控运行中";
            } else {
                desc = "调试通道自启守护中";
            }

            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            Notification.Builder builder;
            if (Build.VERSION.SDK_INT >= 26) {
                if (nm != null) {
                    NotificationChannel ch = new NotificationChannel(
                            CHANNEL_ID, "车机设置后台守护", NotificationManager.IMPORTANCE_MIN);
                    ch.setShowBadge(false);
                    ch.enableLights(false);
                    ch.enableVibration(false);
                    nm.createNotificationChannel(ch);
                }
                builder = new Notification.Builder(this, CHANNEL_ID);
            } else {
                builder = new Notification.Builder(this);
                builder.setPriority(Notification.PRIORITY_MIN);
            }

            Intent launch = new Intent(this, MainActivity.class);
            launch.putExtra("skip_auto_jump", true);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            int piFlags = Build.VERSION.SDK_INT >= 23
                    ? (PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)
                    : PendingIntent.FLAG_UPDATE_CURRENT;
            PendingIntent pi = PendingIntent.getActivity(this, 0, launch, piFlags);

            Notification notification = builder
                    .setSmallIcon(R.drawable.ic_car_vector)
                    .setContentTitle("车机设置")
                    .setContentText(desc)
                    .setContentIntent(pi)
                    .setOngoing(true)
                    .build();

            startForeground(NOTIFY_ID, notification);
        } catch (Throwable unused) {
        }
    }
}
