package com.tencent.wecarnavi;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * 启动占位 Activity：点击桌面入口或地图卡片启动时直接拉起 OpenCamryPlay。
 */
public class LauncherActivity extends Activity {
    private static final String CARPLAY_PKG = "com.gtmc.app.fengyunyx.b819";
    private static final String CARPLAY_MAIN_CLS = "com.gtmc.app.fengyunyx.b819.MyActivity";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            Intent intent = getPackageManager().getLaunchIntentForPackage(CARPLAY_PKG);
            if (intent == null) {
                intent = new Intent();
                intent.setClassName(CARPLAY_PKG, CARPLAY_MAIN_CLS);
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            startActivity(intent);
        } catch (Throwable ignored) {
        }
        finish();
    }
}
