package com.tencent.mm;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * 车机全局导航与原生桌面切换辅助类。
 */
public final class NavBarOverlay {
    public static final class HomeEntry {
        public final String pkg;
        public final String cls;
        public final String label;

        public HomeEntry(String pkg, String cls, String label) {
            this.pkg = pkg;
            this.cls = cls;
            this.label = label;
        }
    }

    private static final Handler ui = new Handler(Looper.getMainLooper());

    private NavBarOverlay() {
    }

    public static void show(Context context) {
        FloatBubble.showWithNavTools(context);
    }

    public static void hide() {
    }

    public static List<HomeEntry> queryHomeLaunchers(Context context) {
        List<HomeEntry> out = new ArrayList<>();
        if (context == null) {
            return out;
        }
        try {
            PackageManager pm = context.getPackageManager();
            String selfPkg = context.getPackageName();
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> list = pm.queryIntentActivities(home, 0);
            if (list != null) {
                for (ResolveInfo ri : list) {
                    if (ri.activityInfo == null) {
                        continue;
                    }
                    String pkg = ri.activityInfo.packageName;
                    String cls = ri.activityInfo.name;
                    if (pkg == null || pkg.equals(selfPkg) || "com.android.settings".equals(pkg)) {
                        continue;
                    }
                    CharSequence cs = ri.loadLabel(pm);
                    String label = cs != null ? cs.toString().trim() : pkg;
                    out.add(new HomeEntry(pkg, cls, label));
                }
            }
        } catch (Throwable unused) {
        }
        return out;
    }

    public static boolean launchHomeEntry(Context context, HomeEntry entry) {
        if (context == null || entry == null) {
            return false;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_HOME);
            intent.setComponent(new ComponentName(entry.pkg, entry.cls));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (Throwable unused) {
            return AppControl.launchPackageOrComponent(context, entry.pkg, entry.cls);
        }
    }

    /**
     * 切回汽车车机主页面 / 原生桌面（优先使用已绑定的默认桌面，其次自动匹配系统 HOME 启动器）。
     */
    public static boolean goCarHome(Context context) {
        if (context == null) {
            return false;
        }
        final Context ctx = context.getApplicationContext();
        try {
            String savedPkg = UiPrefs.sp(ctx).getString("preferred_home_pkg", "");
            String savedCls = UiPrefs.sp(ctx).getString("preferred_home_cls", "");
            if (savedPkg != null && !savedPkg.isEmpty() && savedCls != null && !savedCls.isEmpty()) {
                Intent intent = new Intent(Intent.ACTION_MAIN);
                intent.addCategory(Intent.CATEGORY_HOME);
                intent.setComponent(new ComponentName(savedPkg, savedCls));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(intent);
                return true;
            }
        } catch (Throwable unused) {
        }

        List<HomeEntry> homes = queryHomeLaunchers(ctx);
        if (homes.size() == 1) {
            if (launchHomeEntry(ctx, homes.get(0))) {
                return true;
            }
        }

        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(home);
            return true;
        } catch (Throwable unused) {
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean ok = AppControl.channelReady() && AppControl.exec("input keyevent 3");
                if (!ok) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                Toast.makeText(ctx, "切回桌面失败（未找到系统桌面或无控制通道）", Toast.LENGTH_SHORT).show();
                            } catch (Throwable ignored) {
                            }
                        }
                    });
                }
            }
        }, "car-home").start();
        return false;
    }
}
