package com.tencent.mm;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.UserManager;

/**
 * 统一偏好存储工具（兼容 Android 7.0+ Direct Boot 设备加密存储）：
 * 确保车机冷启动早期阶段（LOCKED_BOOT_COMPLETED / 用户存储尚未解锁时）也能准确读取自启、ADB 与悬浮监控配置。
 */
public final class UiPrefs {
    public static final String PREF_NAME = "ui_pref";
    private static final String KEY_MIGRATED = "_dp_migrated";
    private static volatile boolean migrationChecked;

    private UiPrefs() {
    }

    public static SharedPreferences sp(Context context) {
        Context appCtx = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        if (Build.VERSION.SDK_INT >= 24) {
            try {
                Context dpCtx = appCtx.createDeviceProtectedStorageContext();
                if (!migrationChecked) {
                    SharedPreferences dpSp = dpCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
                    if (!dpSp.getBoolean(KEY_MIGRATED, false)) {
                        UserManager um = (UserManager) appCtx.getSystemService(Context.USER_SERVICE);
                        if (um == null || um.isUserUnlocked()) {
                            dpCtx.moveSharedPreferencesFrom(appCtx, PREF_NAME);
                            dpCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                                    .edit()
                                    .putBoolean(KEY_MIGRATED, true)
                                    .apply();
                            migrationChecked = true;
                        }
                    } else {
                        migrationChecked = true;
                    }
                }
                return dpCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            } catch (Throwable unused) {
            }
        }
        return appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isBootStart(Context context) {
        try {
            return sp(context).getBoolean("boot_start", false);
        } catch (Throwable unused) {
            return false;
        }
    }

    public static boolean isFloatOn(Context context) {
        try {
            return sp(context).getBoolean("float_on", false);
        } catch (Throwable unused) {
            return false;
        }
    }

    public static boolean isFloatShowInApp(Context context) {
        try {
            return sp(context).getBoolean("float_show_in_app", false);
        } catch (Throwable unused) {
            return false;
        }
    }

    public static int getFloatAlphaPercent(Context context) {
        try {
            int v = sp(context).getInt("float_alpha", 100);
            if (v == 60 || v == 80 || v == 100) {
                return v;
            }
        } catch (Throwable unused) {
        }
        return 100;
    }

    public static boolean isWirelessAdbBoot(Context context) {
        try {
            return sp(context).getBoolean("wireless_adb_boot", false);
        } catch (Throwable unused) {
            return false;
        }
    }

    public static boolean isUsbAdbBoot(Context context) {
        try {
            return sp(context).getBoolean("usb_adb_boot", false);
        } catch (Throwable unused) {
            return false;
        }
    }

    public static String getAutostartPkg(Context context) {
        try {
            String v = sp(context).getString("autostart_pkg", "");
            return v != null ? v : "";
        } catch (Throwable unused) {
            return "";
        }
    }

    public static String getAutostartCls(Context context) {
        try {
            String v = sp(context).getString("autostart_cls", "");
            return v != null ? v : "";
        } catch (Throwable unused) {
            return "";
        }
    }

    public static String getAutostartLabel(Context context) {
        try {
            String v = sp(context).getString("autostart_label", "");
            return v != null ? v : "";
        } catch (Throwable unused) {
            return "";
        }
    }

    public static int getFmSourceId(Context context) {
        try {
            return sp(context).getInt("pioneer_fm_source_id", -1);
        } catch (Throwable unused) {
            return -1;
        }
    }

    public static void setFmSourceId(Context context, int sourceId) {
        try {
            sp(context).edit().putInt("pioneer_fm_source_id", sourceId).apply();
        } catch (Throwable unused) {
        }
    }

    public static boolean isRadioAutoReturn(Context context) {
        try {
            return sp(context).getBoolean("radio_auto_return", false);
        } catch (Throwable unused) {
            return false;
        }
    }

    public static boolean isRadioLaunchUiAlso(Context context) {
        try {
            return sp(context).getBoolean("radio_launch_ui_also", false);
        } catch (Throwable unused) {
            return false;
        }
    }

    public static boolean isHomeCardBoot(Context context) {
        try {
            return sp(context).getBoolean("home_card_boot", false);
        } catch (Throwable unused) {
            return false;
        }
    }

    public static boolean isHomeCardFengyun(Context context) {
        try {
            return sp(context).getBoolean("home_card_fengyun", true);
        } catch (Throwable unused) {
            return true;
        }
    }

    public static boolean isHomeCardIqt(Context context) {
        try {
            return sp(context).getBoolean("home_card_iqt", true);
        } catch (Throwable unused) {
            return true;
        }
    }

    public static boolean needBackgroundDaemon(Context context) {
        return isFloatOn(context)
                || isBootStart(context)
                || isWirelessAdbBoot(context)
                || isUsbAdbBoot(context)
                || isHomeCardBoot(context);
    }
}
