package com.tencent.mm;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.provider.Settings;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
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
 * 桌面悬浮球组件：支持长按锁定/解锁位置、拖动记忆坐标、缩放比例切换以及实时性能监控（CPU / 运存 / 温度）。
 */
public class FloatBubble {
    private static final String TAG = "FloatBubble";
    private static final String PREF_UI = "ui_pref";
    private static final int BASE_DP = 60;
    private static final int[] PERCENTS = {100, 125, 150};
    private static final int COLOR_WARN_RED = 0xFFFF5252;
    private static final int TYPE_OVERLAY = Build.VERSION.SDK_INT >= 26
            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            : WindowManager.LayoutParams.TYPE_PHONE;

    static Context app;

    private static WindowManager wm;
    private static WindowManager.LayoutParams boxLp;
    private static LinearLayout rootBox;
    private static FrameLayout circle;
    private static ImageView carIcon;
    private static ImageView lockBadge;
    private static LinearLayout statsBox;
    private static TextView statL1;
    private static TextView statL2;
    private static TextView statL3;

    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static HandlerThread statsThread;
    private static Handler statsHandler;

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
            if (lockBadge != null) {
                lockBadge.setVisibility(nextLocked ? View.VISIBLE : View.GONE);
            }
            toast(app, nextLocked ? "已锁定位置" : "已解锁，可拖动");
        }
    };

    private static final Runnable statsTick = new Runnable() {
        @Override
        public void run() {
            if (statsBox == null || !statsOn()) {
                return;
            }
            final String cpuText = cpuText();
            final int memPercent = readMemPercent();
            final String temp = readTemp();

            ui.post(new Runnable() {
                @Override
                public void run() {
                    if (statsBox == null) {
                        return;
                    }
                    String memStr = memPercent < 0 ? "--" : (memPercent + "%");
                    setStatLine(statL1, "CPU ", cpuText);
                    setStatLine(statL2, "运存 ", memStr);
                    setStatLine(statL3, "", temp);
                    clampPositionAndUpdate();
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
            statsThread = new HandlerThread("float-stats");
            statsThread.start();
            statsHandler = new Handler(statsThread.getLooper());
        }
        return statsHandler;
    }

    static boolean isEnabled() {
        try {
            return app.getSharedPreferences(PREF_UI, 0).getBoolean("float_on", false);
        } catch (Throwable unused) {
            return false;
        }
    }

    static void setEnabled(boolean enabled) {
        try {
            app.getSharedPreferences(PREF_UI, 0).edit().putBoolean("float_on", enabled).apply();
        } catch (Throwable unused) {
        }
    }

    private static boolean locked() {
        try {
            return app.getSharedPreferences(PREF_UI, 0).getBoolean("float_locked", true);
        } catch (Throwable unused) {
            return true;
        }
    }

    private static void setLocked(boolean locked) {
        try {
            app.getSharedPreferences(PREF_UI, 0).edit().putBoolean("float_locked", locked).apply();
        } catch (Throwable unused) {
        }
    }

    private static int percent() {
        try {
            int saved = app.getSharedPreferences(PREF_UI, 0).getInt("float_percent", 100);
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
            app.getSharedPreferences(PREF_UI, 0).edit().putInt("float_percent", percent).apply();
        } catch (Throwable unused) {
        }
    }

    static boolean statsOn() {
        try {
            return app.getSharedPreferences(PREF_UI, 0).getBoolean("float_stats", false);
        } catch (Throwable unused) {
            return false;
        }
    }

    static void setStatsOn(Context context, boolean on) {
        app = context.getApplicationContext();
        try {
            app.getSharedPreferences(PREF_UI, 0).edit().putBoolean("float_stats", on).apply();
        } catch (Throwable unused) {
        }
        if (statsBox != null) {
            statsBox.setVisibility(on ? View.VISIBLE : View.GONE);
            if (carIcon != null) {
                carIcon.setVisibility(on ? View.GONE : View.VISIBLE);
            }
            if (boxLp != null && rootBox != null && wm != null) {
                applyBoxSize();
                clampPositionAndUpdate();
            }
        }
        if (on) {
            startStats();
        } else {
            stopStats();
        }
    }

    private static int sizeDp() {
        float scale = percent() / 100.0f;
        if (statsOn()) {
            scale *= 1.32f;
        }
        return Math.round(scale * BASE_DP);
    }

    static void setPercentFromApp(Context context, int percent) {
        app = context.getApplicationContext();
        setPercent(percent);
        styleStatsLabel();
        if (boxLp != null && rootBox != null && wm != null) {
            applyBoxSize();
            clampPositionAndUpdate();
        }
    }

    static int currentPercent() {
        return percent();
    }

    private static int[] savedPos() {
        try {
            SharedPreferences sp = app.getSharedPreferences(PREF_UI, 0);
            return new int[]{sp.getInt("float_x", dp(16)), sp.getInt("float_y", dp(300))};
        } catch (Throwable unused) {
            return new int[]{dp(16), dp(300)};
        }
    }

    private static void savePos(int x, int y) {
        try {
            app.getSharedPreferences(PREF_UI, 0).edit()
                    .putInt("float_x", x)
                    .putInt("float_y", y)
                    .apply();
        } catch (Throwable unused) {
        }
    }

    static boolean hasPermission() {
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                return Settings.canDrawOverlays(app);
            }
            return true;
        } catch (Throwable unused) {
            return false;
        }
    }

    static void requestPermission(Context context) {
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + context.getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Throwable unused) {
            toast(context, "请在设置中允许" + context.getPackageName() + "显示在上层，或用 adb 授权");
        }
    }

    static void attach(Context context) {
        app = context.getApplicationContext();
        if (!isEnabled()) {
            hide();
        } else if (!hasPermission()) {
            Log.i(TAG, "悬浮球：缺少上层显示权限");
        } else {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    showBubble();
                }
            });
        }
    }

    static void refresh() {
        if (app == null) {
            return;
        }
        if (isEnabled()) {
            attach(app);
        } else {
            hide();
        }
    }

    static void setVisible(boolean visible) {
        if (visible) {
            attach(app);
        } else {
            hide();
        }
    }

    static void hide() {
        stopStats();
        ui.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (rootBox != null && wm != null) {
                        wm.removeView(rootBox);
                    }
                } catch (Throwable unused) {
                }
                rootBox = null;
                circle = null;
                statsBox = null;
                statL1 = null;
                statL2 = null;
                statL3 = null;
                carIcon = null;
                lockBadge = null;
            }
        });
    }

    private static void showBubble() {
        if (rootBox != null) {
            return;
        }
        try {
            if (wm == null) {
                wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
            }
            buildBox();
            boxLp = new WindowManager.LayoutParams();
            boxLp.type = TYPE_OVERLAY;
            boxLp.format = PixelFormat.TRANSLUCENT;
            boxLp.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
            boxLp.gravity = Gravity.TOP | Gravity.START;
            int[] pos = savedPos();
            boxLp.x = pos[0];
            boxLp.y = pos[1];
            applyBoxSize();
            clampPosition(boxLp);
            wm.addView(rootBox, boxLp);
            if (statsOn()) {
                startStats();
            }
        } catch (Throwable th) {
            Log.i(TAG, "悬浮球创建失败: " + th);
        }
    }

    private static void applyBoxSize() {
        if (boxLp == null) {
            return;
        }
        int sizePx = dp(sizeDp());
        boxLp.width = sizePx;
        boxLp.height = sizePx;
        resizeChildren();
    }

    private static void clampPosition(WindowManager.LayoutParams lp) {
        int[] screen = screenSize();
        int sw = screen[0];
        int sh = screen[1];
        int w = lp.width > 0 ? lp.width : dp(sizeDp());
        int h = lp.height > 0 ? lp.height : dp(sizeDp());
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
        if (rootBox == null || boxLp == null || wm == null) {
            return;
        }
        clampPosition(boxLp);
        try {
            wm.updateViewLayout(rootBox, boxLp);
        } catch (Throwable unused) {
        }
    }

    private static void resizeChildren() {
        int sizeDp = sizeDp();
        if (circle == null) {
            return;
        }
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) circle.getLayoutParams();
        lp.width = dp(sizeDp);
        lp.height = dp(sizeDp);
        circle.setLayoutParams(lp);

        boolean showStats = statsBox != null && statsBox.getVisibility() == View.VISIBLE;
        if (carIcon != null) {
            FrameLayout.LayoutParams iconLp = (FrameLayout.LayoutParams) carIcon.getLayoutParams();
            int margin = dp((int) (sizeDp * 0.18f));
            iconLp.setMargins(margin, margin, margin, margin);
            carIcon.setLayoutParams(iconLp);
            carIcon.setVisibility(showStats ? View.GONE : View.VISIBLE);
        }
        if (statsBox != null) {
            int padH = dp((int) (sizeDp * 0.11f));
            int padV = dp((int) (sizeDp * 0.14f));
            statsBox.setPadding(padH, padV, padH, padV);
        }
        if (lockBadge != null) {
            FrameLayout.LayoutParams badgeLp = (FrameLayout.LayoutParams) lockBadge.getLayoutParams();
            int badgeSize = dp((int) (sizeDp * 0.4f));
            badgeLp.width = badgeSize;
            badgeLp.height = badgeSize;
            badgeLp.gravity = Gravity.BOTTOM | Gravity.END;
            lockBadge.setLayoutParams(badgeLp);
        }
    }

    private static void buildBox() {
        rootBox = new LinearLayout(app);
        rootBox.setOrientation(LinearLayout.HORIZONTAL);
        rootBox.setGravity(Gravity.CENTER_VERTICAL);

        circle = new FrameLayout(app);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xCC1F272B);
        bg.setStroke(dp(2), 0xCC3E495F);
        circle.setBackground(bg);
        circle.setAlpha(0.94f);

        carIcon = new ImageView(app);
        carIcon.setImageResource(R.drawable.ic_car);
        carIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int margin = dp((int) (sizeDp() * 0.18f));
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(-1, -1);
        iconLp.setMargins(margin, margin, margin, margin);
        circle.addView(carIcon, iconLp);

        lockBadge = new ImageView(app);
        lockBadge.setImageResource(R.drawable.ic_lock);
        lockBadge.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int badgeSize = dp((int) (sizeDp() * 0.4f));
        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(badgeSize, badgeSize);
        badgeLp.gravity = Gravity.BOTTOM | Gravity.END;
        circle.addView(lockBadge, badgeLp);
        lockBadge.setVisibility(locked() ? View.VISIBLE : View.GONE);

        rootBox.addView(circle, new LinearLayout.LayoutParams(dp(sizeDp()), dp(sizeDp())));

        statsBox = new LinearLayout(app);
        statsBox.setOrientation(LinearLayout.VERTICAL);
        statsBox.setGravity(Gravity.CENTER);
        statL1 = makeStatLine("CPU --");
        statL2 = makeStatLine("运存 --");
        statL3 = makeStatLine("--℃");
        statsBox.addView(statL1, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        statsBox.addView(statL2, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        statsBox.addView(statL3, new LinearLayout.LayoutParams(-1, 0, 1.0f));
        styleStatsLabel();

        FrameLayout.LayoutParams statsLp = new FrameLayout.LayoutParams(-1, -1);
        statsLp.gravity = Gravity.CENTER;
        circle.addView(statsBox, statsLp);

        boolean showStats = statsOn();
        statsBox.setVisibility(showStats ? View.VISIBLE : View.GONE);
        carIcon.setVisibility(showStats ? View.GONE : View.VISIBLE);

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

    private static void styleStatsLabel() {
        if (statsBox == null) {
            return;
        }
        float scale = percent() / 100.0f;
        TextView[] lines = {statL1, statL2, statL3};
        for (TextView tv : lines) {
            if (tv != null) {
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.0f * scale);
                tv.setGravity(Gravity.CENTER);
                tv.setIncludeFontPadding(false);
                tv.setBackground(null);
            }
        }
    }

    private static void startStats() {
        Handler h = getStatsHandler();
        if (h != null && statsBox != null) {
            h.removeCallbacks(statsTick);
            h.postDelayed(statsTick, 150L);
        }
    }

    private static void stopStats() {
        if (statsHandler != null) {
            statsHandler.removeCallbacks(statsTick);
        }
    }

    private static TextView makeStatLine(String text) {
        TextView tv = new TextView(app);
        tv.setText(text);
        tv.setTextColor(0xFFE6EEF7);
        tv.setIncludeFontPadding(false);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        return tv;
    }

    private static void setStatLine(TextView tv, String prefix, String value) {
        if (tv == null) {
            return;
        }
        int num = digits(value);
        SpannableStringBuilder ssb = new SpannableStringBuilder(prefix + value);
        if (num >= 80) {
            ssb.setSpan(new ForegroundColorSpan(COLOR_WARN_RED),
                    prefix.length(), prefix.length() + value.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        tv.setText(ssb);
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
                return v < 0 ? "--" : ("≈" + v + "%");
            }
            if (cpuMode == 3) {
                int v = selfCpu();
                if (v >= 0) {
                    return "≈" + v + "%";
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
                return "--";
            }
            try (BufferedReader br = new BufferedReader(new FileReader(tempFile))) {
                String line = br.readLine();
                if (line == null) {
                    return "--";
                }
                int raw = Integer.parseInt(line.trim());
                float celsius = raw > 1000 ? raw / 1000.0f : raw;
                if (celsius > 0.0f && celsius <= 150.0f) {
                    return Math.round(celsius) + "℃";
                }
            }
        } catch (Throwable unused) {
        }
        return "--";
    }

    private static int[] screenSize() {
        try {
            if (wm == null) {
                wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
            }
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
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            app.startActivity(intent);
            return;
        } catch (Throwable unused) {
        }
        try {
            Intent launch = app.getPackageManager().getLaunchIntentForPackage(app.getPackageName());
            if (launch != null) {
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
}
