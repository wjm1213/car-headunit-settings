package com.tencent.mm;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * 开机广播接收器：当用户开启“自启”开关后，车机开机完成时自动拉起主界面。
 */
public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "BootReceiver";
    private static final String PREF_UI = "ui_pref";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !"android.intent.action.QUICKBOOT_POWERON".equals(action)
                && !"com.htc.intent.action.QUICKBOOT_POWERON".equals(action)) {
            return;
        }

        boolean bootStart = false;
        try {
            bootStart = context.getSharedPreferences(PREF_UI, 0).getBoolean("boot_start", false);
        } catch (Throwable unused) {
        }
        if (!bootStart) {
            return;
        }

        try {
            Intent launch = new Intent(context, MainActivity.class);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            context.startActivity(launch);
        } catch (Throwable th) {
            Log.w(TAG, "开机自启拉起失败: " + th);
        }
    }
}
