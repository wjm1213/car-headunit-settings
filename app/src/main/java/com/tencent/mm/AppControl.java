package com.tencent.mm;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Process;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * 通过车机私有 Binder 服务 (pioneer.pfilesdoperator) 控制预装应用的启用/停用状态。
 */
public final class AppControl {
    private static final String SERVICE = "pioneer.pfilesdoperator";
    private static final int TRANSACT_EXEC = 14;

    public static final int STATE_ENABLED = 0;
    public static final int STATE_DISABLED = 1;
    public static final int STATE_MISSING = 2;

    // 仅缓存已就绪状态，避免服务启动慢时被永久缓存为不可用
    private static volatile boolean channelVerified;

    private AppControl() {
    }

    @SuppressLint("PrivateApi")
    private static IBinder getServiceBinder() {
        try {
            return (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("checkService", String.class)
                    .invoke(null, SERVICE);
        } catch (Throwable unused) {
            return null;
        }
    }

    public static boolean servicePresent() {
        return getServiceBinder() != null;
    }

    public static boolean exec(String cmd) {
        if (cmd == null || cmd.indexOf('\0') >= 0) {
            return false;
        }
        IBinder binder = getServiceBinder();
        if (binder == null) {
            return false;
        }
        byte[] cmdBytes = (cmd + "\0").getBytes(StandardCharsets.UTF_8);
        if (cmdBytes.length > 4096) {
            return false;
        }
        int alignedSize = ((cmdBytes.length + 3) & ~3) + 12;
        ByteBuffer buffer = ByteBuffer.allocate(alignedSize).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(Process.myPid())
                .putInt(cmdBytes.length)
                .putInt(0)
                .put(cmdBytes);

        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.unmarshall(buffer.array(), 0, alignedSize);
            data.setDataPosition(0);
            if (binder.transact(TRANSACT_EXEC, data, reply, 0) && reply.dataSize() == 4) {
                reply.setDataPosition(0);
                return reply.readInt() == 0;
            }
        } catch (Throwable unused) {
        } finally {
            data.recycle();
            reply.recycle();
        }
        return false;
    }

    /**
     * 检测控制通道是否可用。注意：首次检测会执行一次 Binder 通信，请在后台线程调用。
     */
    public static boolean channelReady() {
        if (channelVerified) {
            return true;
        }
        if (servicePresent() && exec("true")) {
            channelVerified = true;
            return true;
        }
        return false;
    }

    public static int state(Context context, String pkg) {
        if (context == null || pkg == null) {
            return STATE_MISSING;
        }
        try {
            PackageManager pm = context.getPackageManager();
            int setting = pm.getApplicationEnabledSetting(pkg);
            if (setting == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    || setting == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
                    || setting == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED) {
                return STATE_DISABLED;
            }
            return pm.getApplicationInfo(pkg, 0).enabled ? STATE_ENABLED : STATE_DISABLED;
        } catch (Throwable unused) {
            return STATE_MISSING;
        }
    }

    public static boolean setEnabled(Context context, String pkg, boolean enable) {
        if (!channelReady()) {
            return false;
        }
        String cmd = (enable ? "pm enable --user 0 " : "pm disable-user --user 0 ") + pkg;
        exec(cmd);

        int expectedState = enable ? STATE_ENABLED : STATE_DISABLED;
        for (int i = 0; i < 12; i++) {
            int current = state(context, pkg);
            if (current == expectedState) {
                return true;
            }
            if (current == STATE_MISSING) {
                return false;
            }
            try {
                Thread.sleep(120L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return state(context, pkg) == expectedState;
    }
}
