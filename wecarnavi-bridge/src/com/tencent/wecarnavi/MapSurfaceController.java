package com.tencent.wecarnavi;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;
import android.view.MotionEvent;
import android.view.Surface;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 接管原厂首页左侧 715×510 {@code IMapSurfaceService} Surface：
 * - 支持三种模式切换：auto（智能：后台投屏时显示 CarPlay，否则显示大屏看板）/
 *   carplay（优先显示 CarPlay 实时小窗，未投屏时显示待机页）/ dashboard（始终大屏时钟·车速·歌词·TBT 看板）；
 * - 所有 EGL 附着/释放 与 OpenCamryPlay 外部 MediaCodec Surface 移交严格串行在 {@code map-render} 单线程，
 *   彻底杜绝 Android 7.1 BufferQueueProducer already connected 与花屏问题。
 */
public final class MapSurfaceController {
    private static final String TAG = "WeCarNaviMap";
    private static final String DESCRIPTOR = "com.tencent.taes.remote.api.map.IMapSurfaceService";
    private static final String LISTENER_DESCRIPTOR = "com.tencent.taes.remote.api.map.IMapSurfaceListener";
    private static final String PREFS = "wecarnavi_bridge_prefs";
    private static final String KEY_MODE = "map_card_mode";

    public static final String MODE_AUTO = "auto";
    public static final String MODE_CARPLAY = "carplay";
    public static final String MODE_DASHBOARD = "dashboard";

    private static final String CARPLAY_PKG = "com.gtmc.app.fengyunyx.b819";
    private static final String CARPLAY_MAIN_CLS = "com.gtmc.app.fengyunyx.b819.MyActivity";

    private static final int TX_CREATE_SURFACE = 1;
    private static final int TX_UPDATE_SURFACE = 2;
    private static final int TX_REMOVED_SURFACE = 3;
    private static final int TX_ON_RESUME = 4;
    private static final int TX_ON_PAUSE = 5;
    private static final int TX_ON_TOUCH_EVENT = 6;
    private static final int TX_IS_RUNNING = 7;
    private static final int TX_IS_VALID = 8;
    private static final int TX_GET_MAP_MODE = 9;

    private static final long ACTIVE_SURFACE_ID = 1L;
    private static final long DASHBOARD_TICK_MS = 1000L;

    private static volatile MapSurfaceController instance;

    private final Context appCtx;
    private final SharedPreferences prefs;
    private final HandlerThread renderThread;
    private final Handler renderHandler;
    private final EglBitmapRenderer eglRenderer = new EglBitmapRenderer();
    private final DashboardDrawer drawer = new DashboardDrawer();
    private final OpenCamryBridgeClient bridgeClient;

    private final DashboardState state = new DashboardState();
    private volatile String lastFetchedImageUrl = "";
    private volatile Bitmap artworkBitmap;
    private volatile String mode = MODE_AUTO;
    private volatile Surface homeSurface;
    private volatile int surfaceWidth = 715;
    private volatile int surfaceHeight = 510;
    private volatile boolean surfaceResumed = true;
    private volatile boolean usingExternalVideo = false;
    private volatile boolean usingEglDashboard = false;

    private float downX = 0f;
    private float downY = 0f;
    private boolean downMoved = false;

    public static MapSurfaceController getInstance(Context ctx) {
        if (instance == null) {
            synchronized (MapSurfaceController.class) {
                if (instance == null) {
                    instance = new MapSurfaceController(ctx.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            reconcileLocked();
            if (homeSurface != null && homeSurface.isValid() && surfaceResumed && !usingExternalVideo) {
                renderHandler.removeCallbacks(this);
                renderHandler.postDelayed(this, DASHBOARD_TICK_MS);
            }
        }
    };

    private MapSurfaceController(Context ctx) {
        this.appCtx = ctx;
        this.prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.mode = normalizeMode(prefs.getString(KEY_MODE, MODE_AUTO));
        this.renderThread = new HandlerThread("map-render");
        this.renderThread.start();
        this.renderHandler = new Handler(this.renderThread.getLooper());
        this.bridgeClient = new OpenCamryBridgeClient(ctx, new OpenCamryBridgeClient.ConnectionListener() {
            @Override
            public void onConnected() {
                scheduleReconcile();
            }

            @Override
            public void onDisconnected() {
                renderHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (usingExternalVideo) {
                            usingExternalVideo = false;
                        }
                        reconcileLocked();
                    }
                });
            }
        });
    }

    public static String normalizeMode(String m) {
        if (MODE_CARPLAY.equals(m)) {
            return MODE_CARPLAY;
        }
        if (MODE_DASHBOARD.equals(m)) {
            return MODE_DASHBOARD;
        }
        return MODE_AUTO;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String newMode) {
        final String norm = normalizeMode(newMode);
        if (norm.equals(mode)) {
            return;
        }
        mode = norm;
        prefs.edit().putString(KEY_MODE, norm).apply();
        Log.i(TAG, "map mode changed -> " + norm);
        scheduleReconcile();
    }

    public void cycleMode() {
        String cur = mode;
        String next;
        if (MODE_AUTO.equals(cur)) {
            next = MODE_CARPLAY;
        } else if (MODE_CARPLAY.equals(cur)) {
            next = MODE_DASHBOARD;
        } else {
            next = MODE_AUTO;
        }
        setMode(next);
    }

    public void ensureConnected() {
        bridgeClient.ensureBound();
    }

    public void onDashboardStateIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        synchronized (state) {
            state.stage = safe(intent.getStringExtra("stage"), state.stage);
            state.stageLabel = safe(intent.getStringExtra("stage_label"), state.stageLabel);
            state.deviceName = safe(intent.getStringExtra("device_name"), state.deviceName);
            state.streaming = intent.getBooleanExtra("streaming", state.streaming);
            state.primaryVisible = intent.getBooleanExtra("primary_visible", state.primaryVisible);
            state.band5Ghz = intent.getBooleanExtra("band_5ghz", state.band5Ghz);
            state.hotspotReady = intent.getBooleanExtra("hotspot_ready", state.hotspotReady);
            state.speedKmh = intent.getIntExtra("speed_kmh", state.speedKmh);
            state.nightMode = intent.getBooleanExtra("night_mode", state.nightMode);
            state.playing = intent.getBooleanExtra("playing", state.playing);
            state.title = safe(intent.getStringExtra("title"), state.title);
            state.artist = safe(intent.getStringExtra("artist"), state.artist);
            state.album = safe(intent.getStringExtra("album"), state.album);
            String newImgUrl = safe(intent.getStringExtra("image_url"), state.imageUrl);
            state.imageUrl = newImgUrl;
            state.callState = intent.getIntExtra("call_state", state.callState);
            state.navActive = intent.getBooleanExtra("nav_active", state.navActive);
            state.navAction = intent.getIntExtra("nav_action", state.navAction);
            state.navDistanceMeters = intent.getIntExtra("nav_distance", state.navDistanceMeters);
            state.navRoadName = safe(intent.getStringExtra("nav_road"), state.navRoadName);
            if (!newImgUrl.equals(lastFetchedImageUrl)) {
                fetchArtworkAsync(newImgUrl);
            }
        }
        bridgeClient.ensureBound();
        scheduleReconcile();
    }

    private static String safe(String v, String fallback) {
        return v != null ? v : (fallback != null ? fallback : "");
    }

    private void scheduleReconcile() {
        renderHandler.removeCallbacks(tickRunnable);
        renderHandler.post(tickRunnable);
    }

    private boolean wantExternalVideo(DashboardState snap) {
        String curMode = mode;
        if (MODE_DASHBOARD.equals(curMode)) {
            return false;
        }
        return snap.streaming && !snap.primaryVisible && bridgeClient.isConnected();
    }

    private DashboardState snapshotState() {
        synchronized (state) {
            return state.copy();
        }
    }

    private void reconcileLocked() {
        Surface s = homeSurface;
        if (s == null || !s.isValid() || !surfaceResumed) {
            detachAllLocked();
            return;
        }
        DashboardState snap = snapshotState();
        boolean wantVideo = wantExternalVideo(snap);
        if (wantVideo) {
            if (!usingExternalVideo) {
                // 严格顺序：先销毁 EGLSurface 断开 NATIVE_WINDOW_API_EGL，再把 Surface 交给 OpenCamryPlay MediaCodec
                if (usingEglDashboard) {
                    eglRenderer.releaseSurface();
                    usingEglDashboard = false;
                }
                boolean attached = bridgeClient.setExternalSurface(s);
                if (attached) {
                    usingExternalVideo = true;
                    Log.i(TAG, "switched 715x510 Surface -> CarPlay live video");
                    return;
                }
                Log.w(TAG, "attach external video surface failed, fallback to dashboard");
            } else {
                return;
            }
        }

        // 需要显示看板：先同步收回 OpenCamryPlay MediaCodec，再建立 EGLSurface
        if (usingExternalVideo) {
            bridgeClient.setExternalSurface(null);
            usingExternalVideo = false;
            Log.i(TAG, "switched 715x510 Surface -> dashboard");
        }
        if (!usingEglDashboard) {
            boolean ok = eglRenderer.attachSurface(s, surfaceWidth, surfaceHeight);
            if (!ok) {
                return;
            }
            usingEglDashboard = true;
        }
        Bitmap bmp = eglRenderer.getBitmap();
        Canvas canvas = eglRenderer.getCanvas();
        if (bmp != null && canvas != null) {
            drawer.draw(canvas, bmp.getWidth(), bmp.getHeight(), snap, mode, artworkBitmap);
            eglRenderer.present();
        }
        renderHandler.removeCallbacks(tickRunnable);
        renderHandler.postDelayed(tickRunnable, DASHBOARD_TICK_MS);
    }

    private void detachAllLocked() {
        renderHandler.removeCallbacks(tickRunnable);
        if (usingExternalVideo) {
            bridgeClient.setExternalSurface(null);
            usingExternalVideo = false;
        }
        if (usingEglDashboard) {
            eglRenderer.releaseSurface();
            usingEglDashboard = false;
        }
    }

    private void handleTouchEvent(MotionEvent ev) {
        if (ev == null) {
            return;
        }
        int action = ev.getActionMasked();
        float x = ev.getX();
        float y = ev.getY();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = x;
            downY = y;
            downMoved = false;
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (Math.hypot(x - downX, y - downY) > 28f) {
                downMoved = true;
            }
        } else if (action == MotionEvent.ACTION_UP && !downMoved) {
            int w = surfaceWidth > 0 ? surfaceWidth : 715;
            int h = surfaceHeight > 0 ? surfaceHeight : 510;
            // 右下角模式切换胶囊热区
            if (x >= w - 176 && y >= h - 72) {
                cycleMode();
            } else {
                openFullScreenCarPlay();
            }
        }
    }

    private void fetchArtworkAsync(final String url) {
        lastFetchedImageUrl = url;
        if (url == null || url.isEmpty() || !url.startsWith("http://127.0.0.1:")) {
            artworkBitmap = null;
            return;
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection conn = null;
                try {
                    conn = (HttpURLConnection) new URL(url).openConnection();
                    conn.setConnectTimeout(1500);
                    conn.setReadTimeout(1500);
                    if (conn.getResponseCode() == 200) {
                        try (InputStream is = conn.getInputStream()) {
                            Bitmap raw = BitmapFactory.decodeStream(is);
                            if (raw != null && url.equals(lastFetchedImageUrl)) {
                                Bitmap scaled = Bitmap.createScaledBitmap(raw, 96, 96, true);
                                if (scaled != raw) {
                                    raw.recycle();
                                }
                                artworkBitmap = scaled;
                                scheduleReconcile();
                            }
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (conn != null) {
                        conn.disconnect();
                    }
                }
            }
        }, "art-fetch");
        t.setDaemon(true);
        t.start();
    }

    private void openFullScreenCarPlay() {
        try {
            Intent intent = appCtx.getPackageManager().getLaunchIntentForPackage(CARPLAY_PKG);
            if (intent == null) {
                intent = new Intent();
                intent.setClassName(CARPLAY_PKG, CARPLAY_MAIN_CLS);
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            appCtx.startActivity(intent);
        } catch (Throwable t) {
            Log.w(TAG, "openFullScreenCarPlay failed: " + t);
        }
    }

    private void notifySurfaceResult(IBinder listener, long surfaceId, boolean ok) {
        if (listener == null) {
            return;
        }
        Parcel p = Parcel.obtain();
        Parcel r = Parcel.obtain();
        try {
            p.writeInterfaceToken(LISTENER_DESCRIPTOR);
            p.writeLong(surfaceId);
            p.writeInt(ok ? 1 : 0);
            listener.transact(1, p, r, 0);
            r.readException();
        } catch (Throwable t) {
            Log.w(TAG, "notifySurfaceResult failed: " + t);
        } finally {
            r.recycle();
            p.recycle();
        }
    }

    private void replaceSurface(final Surface newSurface, final int w, final int h) {
        final CountDownLatch latch = new CountDownLatch(1);
        renderHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (homeSurface != newSurface || surfaceWidth != w || surfaceHeight != h) {
                        detachAllLocked();
                        if (homeSurface != null && homeSurface != newSurface) {
                            try {
                                homeSurface.release();
                            } catch (Throwable ignored) {
                            }
                        }
                        homeSurface = newSurface;
                        if (w > 0) {
                            surfaceWidth = w;
                        }
                        if (h > 0) {
                            surfaceHeight = h;
                        }
                    }
                    surfaceResumed = true;
                    bridgeClient.ensureBound();
                    reconcileLocked();
                } finally {
                    latch.countDown();
                }
            }
        });
        try {
            latch.await(1500L, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private void removeSurfaceSync() {
        final CountDownLatch latch = new CountDownLatch(1);
        renderHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    detachAllLocked();
                    if (homeSurface != null) {
                        try {
                            homeSurface.release();
                        } catch (Throwable ignored) {
                        }
                        homeSurface = null;
                    }
                } finally {
                    latch.countDown();
                }
            }
        });
        try {
            latch.await(1500L, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private final Binder mapSurfaceBinder = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == INTERFACE_TRANSACTION) {
                reply.writeString(DESCRIPTOR);
                return true;
            }
            try {
                switch (code) {
                    case TX_CREATE_SURFACE: {
                        data.enforceInterface(DESCRIPTOR);
                        Surface s = data.readInt() != 0 ? Surface.CREATOR.createFromParcel(data) : null;
                        int w = data.readInt();
                        int h = data.readInt();
                        data.readInt(); // density / surfaceType
                        data.readInt(); // flags / fps
                        IBinder listener = data.readStrongBinder();
                        Log.i(TAG, "createSurface " + w + "x" + h + " valid=" + (s != null && s.isValid()));
                        replaceSurface(s, w, h);
                        notifySurfaceResult(listener, ACTIVE_SURFACE_ID, true);
                        reply.writeNoException();
                        reply.writeInt(1);
                        return true;
                    }
                    case TX_UPDATE_SURFACE: {
                        data.enforceInterface(DESCRIPTOR);
                        long id = data.readLong();
                        Surface s = data.readInt() != 0 ? Surface.CREATOR.createFromParcel(data) : null;
                        int w = data.readInt();
                        int h = data.readInt();
                        IBinder listener = data.readStrongBinder();
                        Log.i(TAG, "updateSurface id=" + id + " " + w + "x" + h);
                        replaceSurface(s, w, h);
                        notifySurfaceResult(listener, id, true);
                        reply.writeNoException();
                        reply.writeInt(1);
                        return true;
                    }
                    case TX_REMOVED_SURFACE: {
                        data.enforceInterface(DESCRIPTOR);
                        data.readLong();
                        Log.i(TAG, "removedSurface");
                        removeSurfaceSync();
                        reply.writeNoException();
                        reply.writeInt(1);
                        return true;
                    }
                    case TX_ON_RESUME: {
                        data.enforceInterface(DESCRIPTOR);
                        data.readLong();
                        surfaceResumed = true;
                        bridgeClient.ensureBound();
                        scheduleReconcile();
                        reply.writeNoException();
                        reply.writeInt(1);
                        return true;
                    }
                    case TX_ON_PAUSE: {
                        data.enforceInterface(DESCRIPTOR);
                        data.readLong();
                        surfaceResumed = false;
                        final CountDownLatch latch = new CountDownLatch(1);
                        renderHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    detachAllLocked();
                                } finally {
                                    latch.countDown();
                                }
                            }
                        });
                        try {
                            latch.await(1200L, TimeUnit.MILLISECONDS);
                        } catch (InterruptedException ignored) {
                            Thread.currentThread().interrupt();
                        }
                        reply.writeNoException();
                        reply.writeInt(1);
                        return true;
                    }
                    case TX_ON_TOUCH_EVENT: {
                        data.enforceInterface(DESCRIPTOR);
                        data.readLong();
                        MotionEvent ev = data.readInt() != 0 ? MotionEvent.CREATOR.createFromParcel(data) : null;
                        handleTouchEvent(ev);
                        if (ev != null) {
                            ev.recycle();
                        }
                        reply.writeNoException();
                        reply.writeInt(1);
                        return true;
                    }
                    case TX_IS_RUNNING: {
                        data.enforceInterface(DESCRIPTOR);
                        data.readLong();
                        reply.writeNoException();
                        reply.writeInt(1);
                        return true;
                    }
                    case TX_IS_VALID: {
                        data.enforceInterface(DESCRIPTOR);
                        reply.writeNoException();
                        reply.writeInt(1);
                        return true;
                    }
                    case TX_GET_MAP_MODE: {
                        data.enforceInterface(DESCRIPTOR);
                        data.readLong();
                        reply.writeNoException();
                        reply.writeInt(0);
                        return true;
                    }
                    default:
                        return super.onTransact(code, data, reply, flags);
                }
            } catch (Throwable t) {
                Log.w(TAG, "IMapSurfaceService tx=" + code + " err=" + t);
                return super.onTransact(code, data, reply, flags);
            }
        }
    };

    public IBinder getMapSurfaceBinder() {
        return mapSurfaceBinder;
    }

    public static final class DashboardState {
        public String stage = "WAIT_BT";
        public String stageLabel = "等待 iPhone 蓝牙连接";
        public String deviceName = "";
        public boolean streaming = false;
        public boolean primaryVisible = false;
        public boolean band5Ghz = true;
        public boolean hotspotReady = false;
        public int speedKmh = -1;
        public boolean nightMode = true;
        public boolean playing = false;
        public String title = "";
        public String artist = "";
        public String album = "";
        public String imageUrl = "";
        public int callState = 0;
        public boolean navActive = false;
        public int navAction = 0;
        public int navDistanceMeters = 0;
        public String navRoadName = "";

        public DashboardState copy() {
            DashboardState c = new DashboardState();
            c.stage = stage;
            c.stageLabel = stageLabel;
            c.deviceName = deviceName;
            c.streaming = streaming;
            c.primaryVisible = primaryVisible;
            c.band5Ghz = band5Ghz;
            c.hotspotReady = hotspotReady;
            c.speedKmh = speedKmh;
            c.nightMode = nightMode;
            c.playing = playing;
            c.title = title;
            c.artist = artist;
            c.album = album;
            c.imageUrl = imageUrl;
            c.callState = callState;
            c.navActive = navActive;
            c.navAction = navAction;
            c.navDistanceMeters = navDistanceMeters;
            c.navRoadName = navRoadName;
            return c;
        }
    }
}
