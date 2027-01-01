package com.tencent.wecarnavi;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;
import android.view.Surface;

/**
 * 绑定 {@code OpenCamryPlay} 导出的 {@code CarPlaySurfaceService}，
 * 提供同步跨进程 Surface 移交与状态主动请求。
 */
final class OpenCamryBridgeClient {
    private static final String TAG = "WeCarNaviClient";
    private static final String CARPLAY_PKG = "com.gtmc.app.fengyunyx.b819";
    private static final String ACTION_SURFACE_BRIDGE = "com.opencamry.carplay.ACTION_SURFACE_BRIDGE";
    private static final String DESCRIPTOR = "com.opencamry.carplay.ICarPlaySurfaceBridge";

    private static final int TX_SET_EXTERNAL_SURFACE = 1;
    private static final int TX_REQUEST_STATE = 2;

    interface ConnectionListener {
        void onConnected();
        void onDisconnected();
    }

    private final Context appCtx;
    private final ConnectionListener listener;
    private volatile IBinder remote;
    private volatile boolean binding;

    private final IBinder.DeathRecipient deathRecipient = new IBinder.DeathRecipient() {
        @Override
        public void binderDied() {
            IBinder old = remote;
            if (old != null) {
                try {
                    old.unlinkToDeath(this, 0);
                } catch (Throwable ignored) {
                }
            }
            remote = null;
            binding = false;
            listener.onDisconnected();
        }
    };

    private final ServiceConnection conn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            remote = service;
            binding = false;
            try {
                service.linkToDeath(deathRecipient, 0);
            } catch (Throwable ignored) {
            }
            Log.i(TAG, "connected to OpenCamryPlay surface bridge");
            requestDashboardState();
            listener.onConnected();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            remote = null;
            binding = false;
            Log.i(TAG, "disconnected from OpenCamryPlay surface bridge");
            listener.onDisconnected();
        }
    };

    OpenCamryBridgeClient(Context ctx, ConnectionListener listener) {
        this.appCtx = ctx;
        this.listener = listener;
    }

    boolean isConnected() {
        IBinder r = remote;
        return r != null && r.isBinderAlive();
    }

    void ensureBound() {
        if (isConnected() || binding) {
            return;
        }
        try {
            Intent intent = new Intent(ACTION_SURFACE_BRIDGE);
            intent.setPackage(CARPLAY_PKG);
            binding = appCtx.bindService(intent, conn, Context.BIND_AUTO_CREATE);
            if (!binding) {
                Log.w(TAG, "bindService returned false (OpenCamryPlay not updated yet?)");
            }
        } catch (Throwable t) {
            binding = false;
            Log.w(TAG, "bindService err: " + t);
        }
    }

    boolean setExternalSurface(Surface surface) {
        IBinder r = remote;
        if (r == null || !r.isBinderAlive()) {
            return false;
        }
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            if (surface != null && surface.isValid()) {
                data.writeInt(1);
                surface.writeToParcel(data, 0);
            } else {
                data.writeInt(0);
            }
            boolean ok = r.transact(TX_SET_EXTERNAL_SURFACE, data, reply, 0);
            reply.readException();
            return ok && reply.readInt() != 0;
        } catch (Throwable t) {
            Log.w(TAG, "setExternalSurface err: " + t);
            return false;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    void requestDashboardState() {
        IBinder r = remote;
        if (r == null || !r.isBinderAlive()) {
            return;
        }
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            r.transact(TX_REQUEST_STATE, data, reply, 0);
            reply.readException();
        } catch (Throwable ignored) {
        } finally {
            reply.recycle();
            data.recycle();
        }
    }
}
