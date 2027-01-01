package com.tencent.wecarnavi;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.RemoteException;
import android.util.Log;

/**
 * 轻量实现腾讯 TAES {@code IServiceManagerService}，供原厂 ThirdPartyService 绑定：
 * - verifyAppId (9): 立即回调 IClientVerifyResult.onVerifyResult(true)，避免客户端 kill；
 * - loadServiceComponent (1): 完整跳过 ComponentConfigInfo parcelable 并回调 LoadListener.onSuccess()；
 * - getRemoteBinder (7): 返回 code=0 + data=IMapSurfaceService Binder（或轻量兜底 stub）；
 * - getRemoteVersion (3) / getServerHostPkgName (10): 返回兼容版本号与自身包名。
 */
public class TaesServiceManagerService extends Service {
    private static final String TAG = "WeCarNaviBridge";
    private static final String DESCRIPTOR = "com.tencent.taes.framework.remote.IServiceManagerService";
    private static final String VERIFY_DESCRIPTOR = "com.tencent.taes.framework.auth.IClientVerifyResult";
    private static final String LOAD_LISTENER_DESCRIPTOR = "com.tencent.taes.framework.listener.LoadListener";
    private static final String MAP_SURFACE_BINDER_KEY = "IMapSurfaceService";
    private static final String SMS_VERSION = "L0.2.1.239";

    private static final int TX_LOAD_COMPONENT = 1;
    private static final int TX_GET_CONFIG_COMPONENTS = 2;
    private static final int TX_GET_REMOTE_VERSION = 3;
    private static final int TX_GET_IBINDER = 4;
    private static final int TX_DISPATCH_EVENT = 5;
    private static final int TX_CALL_EXT_METHOD = 6;
    private static final int TX_GET_REMOTE_BINDER = 7;
    private static final int TX_UNLOAD_COMPONENT = 8;
    private static final int TX_VERIFY_APP_ID = 9;
    private static final int TX_GET_HOST_PKG = 10;

    private final Binder dummyStubBinder = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == INTERFACE_TRANSACTION) {
                return super.onTransact(code, data, reply, flags);
            }
            if (reply != null) {
                reply.writeNoException();
            }
            return true;
        }
    };

    private final Binder smsBinder = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == INTERFACE_TRANSACTION) {
                reply.writeString(DESCRIPTOR);
                return true;
            }
            try {
                switch (code) {
                    case TX_LOAD_COMPONENT: {
                        data.enforceInterface(DESCRIPTOR);
                        skipComponentConfigInfo(data);
                        IBinder listener = data.readStrongBinder();
                        notifyLoadSuccess(listener);
                        if (reply != null) {
                            reply.writeNoException();
                        }
                        return true;
                    }
                    case TX_GET_CONFIG_COMPONENTS: {
                        data.enforceInterface(DESCRIPTOR);
                        reply.writeNoException();
                        reply.writeInt(0);
                        return true;
                    }
                    case TX_GET_REMOTE_VERSION: {
                        data.enforceInterface(DESCRIPTOR);
                        reply.writeNoException();
                        reply.writeString(SMS_VERSION);
                        return true;
                    }
                    case TX_GET_IBINDER: {
                        data.enforceInterface(DESCRIPTOR);
                        String action = data.readString();
                        String binderName = data.readString();
                        if (data.readInt() != 0) {
                            Bundle.CREATOR.createFromParcel(data);
                        }
                        IBinder target = resolveBinder(action, binderName);
                        reply.writeNoException();
                        reply.writeStrongBinder(target);
                        return true;
                    }
                    case TX_DISPATCH_EVENT: {
                        data.enforceInterface(DESCRIPTOR);
                        data.readInt();
                        if (data.readInt() != 0) {
                            Bundle.CREATOR.createFromParcel(data);
                        }
                        reply.writeNoException();
                        return true;
                    }
                    case TX_CALL_EXT_METHOD: {
                        data.enforceInterface(DESCRIPTOR);
                        if (data.readInt() != 0) {
                            Bundle.CREATOR.createFromParcel(data);
                        }
                        Bundle res = new Bundle();
                        reply.writeNoException();
                        reply.writeInt(1);
                        res.writeToParcel(reply, Parcelable.PARCELABLE_WRITE_RETURN_VALUE);
                        return true;
                    }
                    case TX_GET_REMOTE_BINDER: {
                        data.enforceInterface(DESCRIPTOR);
                        String action = data.readString();
                        String binderName = data.readString();
                        if (data.readInt() != 0) {
                            Bundle.CREATOR.createFromParcel(data);
                        }
                        IBinder target = resolveBinder(action, binderName);
                        Bundle res = new Bundle();
                        res.putInt("code", 0);
                        res.putBinder("data", target);
                        reply.writeNoException();
                        reply.writeInt(1);
                        res.writeToParcel(reply, Parcelable.PARCELABLE_WRITE_RETURN_VALUE);
                        Log.i(TAG, "getRemoteBinder action=" + action + " binder=" + binderName
                                + " -> " + (target == MapSurfaceController.getInstance(TaesServiceManagerService.this).getMapSurfaceBinder()
                                ? "IMapSurfaceService" : "dummy"));
                        return true;
                    }
                    case TX_UNLOAD_COMPONENT: {
                        data.enforceInterface(DESCRIPTOR);
                        skipComponentConfigInfo(data);
                        reply.writeNoException();
                        return true;
                    }
                    case TX_VERIFY_APP_ID: {
                        data.enforceInterface(DESCRIPTOR);
                        String pkg = data.readString();
                        data.readString(); // sig
                        data.readString(); // appId
                        data.readString(); // alias
                        IBinder cb = data.readStrongBinder();
                        notifyVerifyOk(cb);
                        reply.writeNoException();
                        Log.i(TAG, "verifyAppId pkg=" + pkg + " -> OK");
                        return true;
                    }
                    case TX_GET_HOST_PKG: {
                        data.enforceInterface(DESCRIPTOR);
                        data.readString(); // moduleName
                        reply.writeNoException();
                        reply.writeString(getPackageName());
                        return true;
                    }
                    default:
                        return super.onTransact(code, data, reply, flags);
                }
            } catch (Throwable t) {
                Log.w(TAG, "IServiceManagerService tx=" + code + " err=" + t);
                return super.onTransact(code, data, reply, flags);
            }
        }
    };

    private IBinder resolveBinder(String action, String binderName) {
        if (binderName != null && binderName.contains(MAP_SURFACE_BINDER_KEY)) {
            return MapSurfaceController.getInstance(this).getMapSurfaceBinder();
        }
        return dummyStubBinder;
    }

    private void skipComponentConfigInfo(Parcel data) {
        if (data.readInt() == 0) {
            return;
        }
        data.readString(); // name
        data.readString(); // desc
        data.readString(); // type
        data.readString(); // lifecycleImpCls
        data.readString(); // applicationApiImplCls
        data.readByte();   // bootCompleteLoad
        data.readByte();   // necessaryLoad
        data.readByte();   // persistent
        data.readByte();   // parallelLoad
        data.readString(); // actionName
        data.createStringArray(); // connectPriorityPkgNames
        int n = data.readInt(); // writeTypedList length (-1 for null)
        if (n > 0 && n < 256) {
            for (int i = 0; i < n; i++) {
                if (data.readInt() != 0) {
                    data.readString(); // api
                    data.readString(); // apiImpl
                    data.readString(); // binderName
                }
            }
        }
    }

    private void notifyLoadSuccess(IBinder listener) {
        if (listener == null) {
            return;
        }
        Parcel p = Parcel.obtain();
        Parcel r = Parcel.obtain();
        try {
            p.writeInterfaceToken(LOAD_LISTENER_DESCRIPTOR);
            listener.transact(1, p, r, 0);
            r.readException();
        } catch (Throwable t) {
            Log.w(TAG, "notifyLoadSuccess failed: " + t);
        } finally {
            r.recycle();
            p.recycle();
        }
    }

    private void notifyVerifyOk(IBinder cb) {
        if (cb == null) {
            return;
        }
        Parcel p = Parcel.obtain();
        Parcel r = Parcel.obtain();
        try {
            p.writeInterfaceToken(VERIFY_DESCRIPTOR);
            p.writeInt(1);
            cb.transact(1, p, r, 0);
            r.readException();
        } catch (Throwable t) {
            Log.w(TAG, "notifyVerifyOk failed: " + t);
        } finally {
            r.recycle();
            p.recycle();
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        MapSurfaceController.getInstance(this).ensureConnected();
        Log.i(TAG, "TaesServiceManagerService created");
    }

    @Override
    public IBinder onBind(Intent intent) {
        String action = intent != null ? intent.getAction() : "";
        Log.i(TAG, "onBind action=" + action);
        MapSurfaceController.getInstance(this).ensureConnected();
        if ("com.tencent.taes.map.ACTION".equals(action)) {
            return MapSurfaceController.getInstance(this).getMapSurfaceBinder();
        }
        return smsBinder;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }
}
