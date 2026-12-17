package com.tencent.mm;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 广汽丰田凯美瑞先锋车机 (Pioneer CEAM) 原厂物理音源切换与 401 媒体音频焦点协同桥接：
 *
 * 1. 物理音源控制：反射调用 jp.pioneer.ceam.MediaManager.MediaController.getInstance()
 *    - getCurSource(1) -> Int（300 = 在线媒体/爱趣听/CarPlay；302 = 电话；其余为 FM/AM/BT/USB 等原车音源）
 *    - change2Source(1, targetSourceId)
 * 2. 401 音频焦点协同：先锋固件主媒体通道为 401 (CONTENT_TYPE_TAI_WECARFLOW_MEDIA, usage=17)，
 *    通过 AudioAttributes.Builder().setLegacyStreamType(401).build() 构建，
 *    调用隐藏接口 AudioManager.requestAudioFocus(listener, AudioAttributes, gain, 0) 与
 *    AudioManager.abandonAudioFocus(listener, AudioAttributes)。
 * 3. 从其他软件（如 CarPlay / 爱趣听 / 在线音乐）切往原车广播前：
 *    先释放本进程可能持有的 401 焦点；若当前车机处于 300 媒体源，通过一次瞬时 401 焦点抢占+立即释放，
 *    向原 401 媒体持有方发送标准 AUDIOFOCUS_LOSS 并清空 401 焦点占用，随后调用 change2Source(1, fmSourceId)。
 */
public final class PioneerRadioBridge {
    public static final int ZONE_MAIN = 1;
    public static final int SOURCE_ONLINE_MEDIA = 300;
    public static final int SOURCE_PHONE = 302;
    public static final int STREAM_TAI_WECARFLOW_MEDIA = 401;
    public static final int USAGE_TAI_FRONT_MAIN = 17;

    public static final class SourceConstant {
        public final String name;
        public final int id;
        public final boolean radioLikely;

        public SourceConstant(String name, int id, boolean radioLikely) {
            this.name = name;
            this.id = id;
            this.radioLikely = radioLikely;
        }
    }

    public static final class SwitchResult {
        public final boolean controllerAvailable;
        public final boolean success;
        public final int beforeSource;
        public final int targetSource;
        public final int afterSource;
        public final String message;

        public SwitchResult(boolean controllerAvailable, boolean success,
                            int beforeSource, int targetSource, int afterSource, String message) {
            this.controllerAvailable = controllerAvailable;
            this.success = success;
            this.beforeSource = beforeSource;
            this.targetSource = targetSource;
            this.afterSource = afterSource;
            this.message = message;
        }
    }

    private static final Object LOCK = new Object();

    private static volatile boolean initAttempted;
    private static Class<?> controllerClass;
    private static Object controllerInstance;
    private static Method getCurSourceMethod;
    private static Method change2SourceMethod;

    private static volatile boolean audioFocusInitAttempted;
    private static AudioAttributes taiMedia401Attrs;
    private static Method requestFocus4ArgMethod;
    private static Method abandonFocus2ArgMethod;
    private static volatile boolean own401FocusHeld;

    private static List<SourceConstant> cachedConstants;

    private static final AudioManager.OnAudioFocusChangeListener OWN_401_LISTENER =
            new AudioManager.OnAudioFocusChangeListener() {
                @Override
                public void onAudioFocusChange(int focusChange) {
                    if (focusChange == AudioManager.AUDIOFOCUS_LOSS) {
                        own401FocusHeld = false;
                    }
                }
            };

    private static final AudioManager.OnAudioFocusChangeListener HANDOFF_401_LISTENER =
            new AudioManager.OnAudioFocusChangeListener() {
                @Override
                public void onAudioFocusChange(int focusChange) {
                    // 仅用于切广播前向其他 401 媒体软件派发 AUDIOFOCUS_LOSS 并立即释放
                }
            };

    private PioneerRadioBridge() {
    }

    private static boolean ensureController() {
        synchronized (LOCK) {
            if (controllerInstance != null && getCurSourceMethod != null && change2SourceMethod != null) {
                return true;
            }
            if (initAttempted && controllerClass == null) {
                return false;
            }
            initAttempted = true;
            try {
                controllerClass = Class.forName("jp.pioneer.ceam.MediaManager.MediaController");
                Method getInst = controllerClass.getMethod("getInstance");
                controllerInstance = getInst.invoke(null);
                getCurSourceMethod = controllerClass.getMethod("getCurSource", int.class);
                change2SourceMethod = controllerClass.getMethod("change2Source", int.class, int.class);
                return controllerInstance != null;
            } catch (Throwable unused) {
                controllerInstance = null;
                return false;
            }
        }
    }

    private static boolean ensureTai401FocusApi() {
        synchronized (LOCK) {
            if (taiMedia401Attrs != null && requestFocus4ArgMethod != null && abandonFocus2ArgMethod != null) {
                return true;
            }
            if (audioFocusInitAttempted) {
                return false;
            }
            audioFocusInitAttempted = true;
            try {
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setLegacyStreamType(STREAM_TAI_WECARFLOW_MEDIA)
                        .build();
                Method req = AudioManager.class.getMethod(
                        "requestAudioFocus",
                        AudioManager.OnAudioFocusChangeListener.class,
                        AudioAttributes.class,
                        int.class,
                        int.class);
                Method ab = AudioManager.class.getMethod(
                        "abandonAudioFocus",
                        AudioManager.OnAudioFocusChangeListener.class,
                        AudioAttributes.class);
                if (attrs.getContentType() == STREAM_TAI_WECARFLOW_MEDIA) {
                    taiMedia401Attrs = attrs;
                    requestFocus4ArgMethod = req;
                    abandonFocus2ArgMethod = ab;
                    return true;
                }
            } catch (Throwable unused) {
            }
            return false;
        }
    }

    public static boolean isControllerAvailable() {
        return ensureController();
    }

    public static boolean isTai401FocusSupported() {
        return ensureTai401FocusApi();
    }

    /**
     * 读取当前车机主区域物理音源 ID，不可用时返回 -1。
     */
    public static int getCurSource() {
        synchronized (LOCK) {
            if (!ensureController()) {
                return -1;
            }
            try {
                Object val = getCurSourceMethod.invoke(controllerInstance, ZONE_MAIN);
                if (val instanceof Integer) {
                    return (Integer) val;
                }
            } catch (Throwable unused) {
                // MediaService 重启后允许下次重新获取实例
                controllerInstance = null;
                initAttempted = false;
            }
            return -1;
        }
    }

    /**
     * 格式化音源 ID 的可读名称。
     */
    public static String describeSource(Context context, int sourceId) {
        if (sourceId < 0) {
            return "未知(-1)";
        }
        int savedFm = UiPrefs.getFmSourceId(context);
        if (savedFm >= 0 && sourceId == savedFm) {
            return "原车广播(" + sourceId + ")";
        }
        if (sourceId == SOURCE_ONLINE_MEDIA) {
            return "在线媒体/CarPlay(300)";
        }
        if (sourceId == SOURCE_PHONE) {
            return "车载电话(302)";
        }
        for (SourceConstant sc : discoverSourceConstants()) {
            if (sc.id == sourceId) {
                return sc.name + "(" + sourceId + ")";
            }
        }
        return "原车音源(" + sourceId + ")";
    }

    /**
     * 反射扫描先锋 MediaManager 相关类中的静态音源常量（如 FM / AM / TUNER 等），辅助自动匹配广播 ID。
     */
    public static List<SourceConstant> discoverSourceConstants() {
        synchronized (LOCK) {
            if (cachedConstants != null) {
                return cachedConstants;
            }
            List<SourceConstant> list = new ArrayList<>();
            Map<Integer, SourceConstant> byId = new LinkedHashMap<>();
            String[] candidateClasses = {
                    "jp.pioneer.ceam.MediaManager.MediaController",
                    "jp.pioneer.ceam.MediaManager.MediaManagerDef",
                    "jp.pioneer.ceam.MediaManager.MediaDef",
                    "jp.pioneer.ceam.MediaManager.MediaCommon",
                    "jp.pioneer.ceam.MediaManager.MediaSource",
                    "jp.pioneer.ceam.MediaManager.IMediaManager"
            };
            for (String cn : candidateClasses) {
                try {
                    Class<?> c = Class.forName(cn);
                    Field[] fields = c.getDeclaredFields();
                    for (Field f : fields) {
                        int mod = f.getModifiers();
                        if (!Modifier.isStatic(mod) || f.getType() != int.class) {
                            continue;
                        }
                        f.setAccessible(true);
                        String name = f.getName();
                        if (name == null) {
                            continue;
                        }
                        String up = name.toUpperCase(Locale.US);
                        if (up.startsWith("TRANSACTION") || up.startsWith("DESCRIPTOR")
                                || up.contains("FLAG") || up.contains("ERROR") || up.contains("STATE")
                                || up.contains("ZONE") || up.contains("EVENT") || up.contains("MSG")) {
                            continue;
                        }
                        boolean looksSource = up.contains("SOURCE") || up.contains("SRC")
                                || up.contains("FM") || up.contains("AM") || up.contains("TUNER")
                                || up.contains("RADIO") || up.contains("BT") || up.contains("USB")
                                || up.contains("TAI") || up.contains("IPOD");
                        if (!looksSource) {
                            continue;
                        }
                        int val = f.getInt(null);
                        if (val < 0 || val > 2000) {
                            continue;
                        }
                        boolean isRadio = up.contains("FM") || up.contains("TUNER") || up.contains("RADIO")
                                || up.endsWith("_AM") || up.equals("AM");
                        SourceConstant existing = byId.get(val);
                        if (existing == null || (!existing.radioLikely && isRadio)) {
                            byId.put(val, new SourceConstant(name, val, isRadio));
                        }
                    }
                } catch (Throwable unused) {
                }
            }
            list.addAll(byId.values());
            Collections.sort(list, new Comparator<SourceConstant>() {
                @Override
                public int compare(SourceConstant a, SourceConstant b) {
                    if (a.radioLikely != b.radioLikely) {
                        return a.radioLikely ? -1 : 1;
                    }
                    return Integer.compare(a.id, b.id);
                }
            });
            cachedConstants = list;
            return list;
        }
    }

    /**
     * 获取优先使用的广播音源 ID：
     * 1) 用户已采集/保存的 pioneer_fm_source_id；
     * 2) 若未保存，尝试从 MediaController 静态常量中寻找明确的 FM / TUNER 常量。
     */
    public static int resolveEffectiveFmSourceId(Context context) {
        int saved = UiPrefs.getFmSourceId(context);
        if (saved >= 0) {
            return saved;
        }
        for (SourceConstant sc : discoverSourceConstants()) {
            String up = sc.name.toUpperCase(Locale.US);
            if (sc.radioLikely && (up.contains("FM") || up.contains("TUNER") || up.contains("RADIO"))
                    && sc.id != SOURCE_ONLINE_MEDIA && sc.id != SOURCE_PHONE) {
                return sc.id;
            }
        }
        return -1;
    }

    /**
     * 释放 401 (CONTENT_TYPE_TAI_WECARFLOW_MEDIA, usage=17) 媒体焦点：
     * - 若本应用持有 401 焦点，直接调用 abandonAudioFocus(listener, attrs401)；
     * - 若当前车机处于 300 在线媒体/CarPlay 音源（其他软件正持有 401 焦点），
     *   先通过 4 参数 requestAudioFocus(..., attrs401, AUDIOFOCUS_GAIN, 0) 触发原持有方 AUDIOFOCUS_LOSS，
     *   再立即 abandonAudioFocus(..., attrs401)，确保切广播前 401 焦点干净释放。
     */
    public static void release401MediaFocusBeforeRadio(Context context, int currentSource) {
        if (context == null) {
            return;
        }
        AudioManager am = (AudioManager) context.getApplicationContext()
                .getSystemService(Context.AUDIO_SERVICE);
        if (am == null) {
            return;
        }
        if (ensureTai401FocusApi()) {
            try {
                if (own401FocusHeld) {
                    Object r = abandonFocus2ArgMethod.invoke(am, OWN_401_LISTENER, taiMedia401Attrs);
                    own401FocusHeld = false;
                    AppLog.i(context, "radio: 释放本进程 401 焦点 -> " + r);
                }
                if (currentSource == SOURCE_ONLINE_MEDIA) {
                    Object req = requestFocus4ArgMethod.invoke(
                            am, HANDOFF_401_LISTENER, taiMedia401Attrs, AudioManager.AUDIOFOCUS_GAIN, 0);
                    try {
                        Thread.sleep(45L);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    }
                    Object ab = abandonFocus2ArgMethod.invoke(am, HANDOFF_401_LISTENER, taiMedia401Attrs);
                    try {
                        Thread.sleep(30L);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    }
                    AppLog.i(context, "radio: 401焦点协同清场 (ct=" + taiMedia401Attrs.getContentType()
                            + ", usage=" + taiMedia401Attrs.getUsage()
                            + ", req=" + req + ", abandon=" + ab + ")");
                }
                return;
            } catch (Throwable th) {
                AppLog.i(context, "radio: 401焦点接口调用异常 " + th.getClass().getSimpleName());
            }
        }

        // 标准安卓焦点兜底（非先锋固件测试时）
        if (currentSource == SOURCE_ONLINE_MEDIA) {
            try {
                am.requestAudioFocus(HANDOFF_401_LISTENER, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
                Thread.sleep(35L);
                am.abandonAudioFocus(HANDOFF_401_LISTENER);
            } catch (Throwable unused) {
            }
        }
    }

    /**
     * 切换先锋车机物理音源（请在后台线程调用）：
     * 若切往非 300 的广播音源，自动先完成 401 媒体焦点释放，再调用 change2Source(1, targetSourceId)。
     */
    public static SwitchResult switchToSource(Context context, int targetSourceId) {
        synchronized (LOCK) {
            if (!ensureController()) {
                AppLog.i(context, "radio: 未检测到 jp.pioneer.ceam.MediaManager.MediaController");
                return new SwitchResult(false, false, -1, targetSourceId, -1,
                        "当前环境未检测到先锋 MediaController 服务");
            }
            int before = getCurSource();
            if (targetSourceId != SOURCE_ONLINE_MEDIA && targetSourceId != SOURCE_PHONE) {
                release401MediaFocusBeforeRadio(context, before);
            }
            Object invokeRes = null;
            try {
                invokeRes = change2SourceMethod.invoke(controllerInstance, ZONE_MAIN, targetSourceId);
            } catch (Throwable th) {
                AppLog.i(context, "radio: change2Source(" + targetSourceId + ") 异常: " + th.getClass().getSimpleName());
                return new SwitchResult(true, false, before, targetSourceId, getCurSource(),
                        "change2Source 调用异常: " + th.getClass().getSimpleName());
            }

            int after = before;
            for (int i = 0; i < 5; i++) {
                try {
                    Thread.sleep(110L);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    break;
                }
                after = getCurSource();
                if (after == targetSourceId) {
                    break;
                }
            }

            boolean ok = (after == targetSourceId);
            AppLog.i(context, "radio: change2Source(1, " + targetSourceId + ") before=" + before
                    + " ret=" + invokeRes + " after=" + after + " -> " + (ok ? "OK" : "UNCONFIRMED"));
            String msg = ok
                    ? ("已切换至音源 " + describeSource(context, after))
                    : ("已请求切源 " + targetSourceId + "（当前返回源: " + after + "）");
            return new SwitchResult(true, ok, before, targetSourceId, after, msg);
        }
    }
}
