package com.tencent.mm;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 实时运行日志中心（支持 Direct Boot 持久化）：
 * 记录开机自启、无障碍服务绑定、悬浮球挂载、ADB/热点与程序启停日志，
 * 即使在后台冷启动阶段写入，后续打开主界面也能在底部日志面板完整回看。
 */
public final class AppLog {
    public interface Listener {
        void onLogChanged(String fullText);
    }

    private static final String PREF_KEY = "runtime_logs";
    private static final int MAX_LINES = 60;
    private static final List<String> LINES = new ArrayList<>();
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static boolean loaded;
    private static Listener listener;

    private AppLog() {
    }

    public static synchronized void ensureLoaded(Context context) {
        if (loaded || context == null) {
            return;
        }
        loaded = true;
        try {
            String raw = UiPrefs.sp(context).getString(PREF_KEY, "");
            if (raw != null && !raw.isEmpty()) {
                String[] arr = raw.split("\n");
                for (String s : arr) {
                    if (s != null && !s.trim().isEmpty()) {
                        LINES.add(s);
                    }
                }
                trimLocked();
            }
        } catch (Throwable unused) {
        }
    }

    public static void i(Context context, String msg) {
        append(context, msg);
    }

    public static void append(Context context, String msg) {
        if (msg == null || msg.isEmpty()) {
            return;
        }
        final String snapshot;
        synchronized (AppLog.class) {
            if (context != null) {
                ensureLoaded(context);
            }
            String ts = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date());
            long upSec = SystemClock.elapsedRealtime() / 1000L;
            String line = ts + " [+" + upSec + "s] " + msg;
            LINES.add(line);
            trimLocked();
            snapshot = joinLocked();
            if (context != null) {
                try {
                    UiPrefs.sp(context).edit().putString(PREF_KEY, snapshot).apply();
                } catch (Throwable unused) {
                }
            }
        }
        notifyUi(snapshot);
    }

    public static void clear(Context context) {
        final String snapshot;
        synchronized (AppLog.class) {
            LINES.clear();
            String ts = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date());
            LINES.add(ts + " 日志已清空 (uptime=" + SystemClock.elapsedRealtime() + "ms)");
            snapshot = joinLocked();
            if (context != null) {
                try {
                    UiPrefs.sp(context).edit().putString(PREF_KEY, snapshot).apply();
                } catch (Throwable unused) {
                }
            }
        }
        notifyUi(snapshot);
    }

    public static synchronized String getText(Context context) {
        if (context != null) {
            ensureLoaded(context);
        }
        if (LINES.isEmpty()) {
            return "等待日志输出...";
        }
        return joinLocked();
    }

    public static synchronized void setListener(Listener l) {
        listener = l;
    }

    private static void trimLocked() {
        while (LINES.size() > MAX_LINES) {
            LINES.remove(0);
        }
    }

    private static String joinLocked() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < LINES.size(); i++) {
            if (i > 0) {
                sb.append('\n');
            }
            sb.append(LINES.get(i));
        }
        return sb.toString();
    }

    private static void notifyUi(final String text) {
        UI.post(new Runnable() {
            @Override
            public void run() {
                Listener l;
                synchronized (AppLog.class) {
                    l = listener;
                }
                if (l != null) {
                    l.onLogChanged(text);
                }
            }
        });
    }
}
