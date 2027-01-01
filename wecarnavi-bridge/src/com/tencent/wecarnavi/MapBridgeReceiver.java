package com.tencent.wecarnavi;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 接收来自 OpenCamryPlay 的实时状态广播与来自车机设置的模式切换广播。
 */
public class MapBridgeReceiver extends BroadcastReceiver {
    public static final String ACTION_DASHBOARD_STATE = "com.opencamry.carplay.ACTION_DASHBOARD_STATE";
    public static final String ACTION_SET_MODE = "com.tencent.wecarnavi.ACTION_SET_MODE";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        String action = intent.getAction();
        MapSurfaceController ctrl = MapSurfaceController.getInstance(context);
        if (ACTION_DASHBOARD_STATE.equals(action)) {
            ctrl.onDashboardStateIntent(intent);
        } else if (ACTION_SET_MODE.equals(action)) {
            String mode = intent.getStringExtra("mode");
            if (mode != null) {
                ctrl.setMode(mode);
            }
        }
    }
}
