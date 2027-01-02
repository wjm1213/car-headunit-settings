package com.tencent.wecarnavi;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;

import java.util.Calendar;
import java.util.Locale;

/**
 * 715×510 首页大屏看板绘制器（Camry Cockpit Forest-Dark 视觉体系）：
 * - 顶部：无线 CarPlay 连接阶段 + 设备名/5GHz 徽章 + 当前模式标签；
 * - 中左：巨幅实时数字时钟 + 秒数角标 + 中文日期星期；
 * - 中右：TBT 导航转向箭头/距离/路名（导航激活时）或 大号数字车速弧形仪表；
 * - 底部：实时歌名/歌词条 + 右下角 [切换模式 ↻] 胶囊（热区 x>=w-176, y>=h-72）。
 */
final class DashboardDrawer {
    private static final String[] WEEKDAYS = {"星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六"};

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint accentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path clipPath = new Path();
    private final Rect srcRect = new Rect();
    private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private int lastBgH = -1;
    private boolean lastNight = true;

    DashboardDrawer() {
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(1.5f);
        arcTrackPaint.setStyle(Paint.Style.STROKE);
        arcTrackPaint.setStrokeWidth(10f);
        arcTrackPaint.setStrokeCap(Paint.Cap.ROUND);
        arcFillPaint.setStyle(Paint.Style.STROKE);
        arcFillPaint.setStrokeWidth(10f);
        arcFillPaint.setStrokeCap(Paint.Cap.ROUND);
    }

    void draw(Canvas c, int w, int h, MapSurfaceController.DashboardState s, String mode, Bitmap artwork) {
        boolean night = s.nightMode;
        int cBgTop = night ? 0xFF0B140F : 0xFF13221A;
        int cBgBot = night ? 0xFF122119 : 0xFF1B2E24;
        int cCard = night ? 0xFF18261E : 0xFF203329;
        int cBorder = 0xFF2E4537;
        int cPrimary = 0xFF4FEA6F;
        int cWarn = 0xFFFBBF24;
        int cText = 0xFFE6EFE4;
        int cSub = 0xFF9EB5A3;

        if (lastBgH != h || lastNight != night) {
            bgPaint.setShader(new LinearGradient(0, 0, w, h, cBgTop, cBgBot, Shader.TileMode.CLAMP));
            lastBgH = h;
            lastNight = night;
        }
        c.drawRect(0, 0, w, h, bgPaint);

        // Subtle outer border
        strokePaint.setColor(cBorder);
        rect.set(2f, 2f, w - 2f, h - 2f);
        c.drawRoundRect(rect, 18f, 18f, strokePaint);

        // 1. 顶部状态栏
        int dotColor = s.streaming ? cPrimary : (s.hotspotReady ? cWarn : 0xFF6B8073);
        accentPaint.setColor(dotColor);
        c.drawCircle(36f, 38f, 7f, accentPaint);

        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setTextSize(22f);
        textPaint.setColor(cText);
        String topLabel = !s.stageLabel.isEmpty() ? s.stageLabel : "等待 iPhone 蓝牙连接";
        if (s.callState == 1) {
            topLabel = "iPhone 来电中...";
        } else if (s.callState == 2) {
            topLabel = "正在通话中";
        }
        String extra = "";
        if (!s.deviceName.isEmpty() && s.streaming) {
            extra = " · " + s.deviceName;
        } else if (s.hotspotReady && !s.streaming) {
            extra = s.band5Ghz ? " · 5GHz 就绪" : " · 2.4GHz 就绪";
        }
        String topFull = TextUtils.ellipsize(topLabel + extra, textPaint, w - 220f, TextUtils.TruncateAt.END).toString();
        c.drawText(topFull, 54f, 46f, textPaint);

        // 顶部右侧模式标签
        String modeTag = modeBadgeText(mode);
        textPaint.setTextSize(17f);
        textPaint.setColor(cPrimary);
        float tagW = textPaint.measureText(modeTag) + 28f;
        rect.set(w - 22f - tagW, 18f, w - 22f, 56f);
        cardPaint.setColor(0xFF14351E);
        c.drawRoundRect(rect, 19f, 19f, cardPaint);
        strokePaint.setColor(0x664FEA6F);
        c.drawRoundRect(rect, 19f, 19f, strokePaint);
        textPaint.setTextAlign(Paint.Align.CENTER);
        c.drawText(modeTag, rect.centerX(), rect.centerY() + 6f, textPaint);
        textPaint.setTextAlign(Paint.Align.LEFT);

        // 2. 中部左半区：大屏时钟与日期
        float midTop = 74f;
        float midBot = 352f;
        float leftRight = w * 0.54f;

        rect.set(20f, midTop, leftRight - 8f, midBot);
        cardPaint.setColor(cCard);
        c.drawRoundRect(rect, 22f, 22f, cardPaint);
        strokePaint.setColor(cBorder);
        c.drawRoundRect(rect, 22f, 22f, strokePaint);

        Calendar cal = Calendar.getInstance();
        String hm = String.format(Locale.US, "%02d:%02d",
                cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE));
        String sec = String.format(Locale.US, ":%02d", cal.get(Calendar.SECOND));
        int yr = cal.get(Calendar.YEAR);
        int mo = cal.get(Calendar.MONTH) + 1;
        int day = cal.get(Calendar.DAY_OF_MONTH);
        String wk = WEEKDAYS[Math.max(0, Math.min(6, cal.get(Calendar.DAY_OF_WEEK) - 1))];
        String dateStr = yr + "年" + mo + "月" + day + "日 · " + wk;

        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setTextSize(96f);
        textPaint.setColor(cText);
        float hmW = textPaint.measureText(hm);
        float hmX = rect.centerX() - (hmW + 42f) / 2f;
        c.drawText(hm, hmX, rect.centerY() + 18f, textPaint);

        textPaint.setTextSize(30f);
        textPaint.setColor(cPrimary);
        c.drawText(sec, hmX + hmW + 6f, rect.centerY() + 14f, textPaint);

        textPaint.setTypeface(Typeface.DEFAULT);
        textPaint.setTextSize(22f);
        textPaint.setColor(cSub);
        textPaint.setTextAlign(Paint.Align.CENTER);
        c.drawText(dateStr, rect.centerX(), midBot - 44f, textPaint);
        textPaint.setTextAlign(Paint.Align.LEFT);

        // 3. 中部右半区：TBT 导航 或 实时车速仪表
        rect.set(leftRight + 8f, midTop, w - 20f, midBot);
        cardPaint.setColor(cCard);
        c.drawRoundRect(rect, 22f, 22f, cardPaint);
        strokePaint.setColor(s.navActive ? 0x884FEA6F : cBorder);
        c.drawRoundRect(rect, 22f, 22f, strokePaint);

        if (s.navActive) {
            drawNavigationCard(c, rect, s, cPrimary, cText, cSub);
        } else {
            drawSpeedCard(c, rect, s, cPrimary, cText, cSub);
        }

        // 4. 底部：媒体歌名/歌词条 + 右下角切换模式胶囊
        float botTop = 368f;
        float botBot = h - 18f;
        rect.set(20f, botTop, w - 20f, botBot);
        cardPaint.setColor(cCard);
        c.drawRoundRect(rect, 22f, 22f, cardPaint);
        strokePaint.setColor(cBorder);
        c.drawRoundRect(rect, 22f, 22f, strokePaint);

        // 左侧专辑封面（有封面时圆角裁剪绘制）或音乐徽章
        RectF badge = new RectF(38f, botTop + 26f, 106f, botTop + 94f);
        if (s.streaming && artwork != null && !artwork.isRecycled()) {
            c.save();
            clipPath.reset();
            clipPath.addRoundRect(badge, 14f, 14f, Path.Direction.CW);
            c.clipPath(clipPath);
            srcRect.set(0, 0, artwork.getWidth(), artwork.getHeight());
            c.drawBitmap(artwork, srcRect, badge, bmpPaint);
            c.restore();
            strokePaint.setColor(0x55FFFFFF);
            c.drawRoundRect(badge, 14f, 14f, strokePaint);
        } else {
            cardPaint.setColor(s.playing ? 0xFF164A27 : 0xFF223328);
            c.drawRoundRect(badge, 18f, 18f, cardPaint);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setTextSize(34f);
            textPaint.setColor(s.playing ? cPrimary : cSub);
            c.drawText(s.playing ? "♪" : "▶", badge.centerX(), badge.centerY() + 12f, textPaint);
            textPaint.setTextAlign(Paint.Align.LEFT);
        }

        float textMaxW = w - 318f;
        String mainLine;
        String subLine;
        if (s.streaming && !s.title.isEmpty()) {
            mainLine = s.title;
            subLine = !s.artist.isEmpty()
                    ? s.artist + (!s.album.isEmpty() ? " · " + s.album : "")
                    : (s.playing ? "CarPlay 正在播放" : "CarPlay 已暂停");
        } else if (MapSurfaceController.MODE_CARPLAY.equals(mode)) {
            mainLine = s.primaryVisible ? "CarPlay 全屏运行中" : "等待 CarPlay 投屏画面";
            subLine = "轻触卡片进入无线 CarPlay 全屏界面";
        } else {
            mainLine = s.streaming ? "无线 CarPlay 已就绪" : "轻触此处进入无线 CarPlay";
            subLine = s.streaming ? "开始播放音乐后此处实时显示歌名与歌词" : "连接 iPhone 后支持小窗实时投屏";
        }

        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setTextSize(26f);
        textPaint.setColor(cText);
        String mainEll = TextUtils.ellipsize(mainLine, textPaint, textMaxW, TextUtils.TruncateAt.END).toString();
        c.drawText(mainEll, 126f, botTop + 56f, textPaint);

        textPaint.setTypeface(Typeface.DEFAULT);
        textPaint.setTextSize(19f);
        textPaint.setColor(cSub);
        String subEll = TextUtils.ellipsize(subLine, textPaint, textMaxW, TextUtils.TruncateAt.END).toString();
        c.drawText(subEll, 126f, botTop + 88f, textPaint);

        // 右下角模式切换胶囊（与 MapSurfaceController.handleTouchEvent 热区 x>=w-176, y>=h-72 对齐）
        RectF pill = new RectF(w - 172f, h - 68f, w - 32f, h - 28f);
        cardPaint.setColor(0xFF1F3829);
        c.drawRoundRect(pill, 20f, 20f, cardPaint);
        strokePaint.setColor(0x774FEA6F);
        c.drawRoundRect(pill, 20f, 20f, strokePaint);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setTextSize(17f);
        textPaint.setColor(cText);
        c.drawText("切换模式 ↻", pill.centerX(), pill.centerY() + 6f, textPaint);
        textPaint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawSpeedCard(Canvas c, RectF r, MapSurfaceController.DashboardState s,
                               int cPrimary, int cText, int cSub) {
        int kmh = s.speedKmh >= 0 ? s.speedKmh : 0;
        float cx = r.centerX();
        float cy = r.centerY() + 6f;
        float radius = 92f;
        RectF arcBox = new RectF(cx - radius, cy - radius, cx + radius, cy + radius);

        arcTrackPaint.setColor(0xFF283C30);
        c.drawArc(arcBox, 135f, 270f, false, arcTrackPaint);

        float sweep = Math.min(1f, kmh / 120f) * 270f;
        arcFillPaint.setColor(kmh > 100 ? 0xFFFBBF24 : cPrimary);
        if (sweep > 1f) {
            c.drawArc(arcBox, 135f, sweep, false, arcFillPaint);
        }

        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setTextSize(68f);
        textPaint.setColor(cText);
        c.drawText(String.valueOf(kmh), cx, cy + 16f, textPaint);

        textPaint.setTypeface(Typeface.DEFAULT);
        textPaint.setTextSize(19f);
        textPaint.setColor(cSub);
        c.drawText("km/h", cx, cy + 46f, textPaint);

        textPaint.setTextSize(18f);
        textPaint.setColor(kmh > 0 ? cPrimary : cSub);
        c.drawText(kmh > 0 ? "实时行驶车速" : "驻车待命", cx, r.bottom - 26f, textPaint);
        textPaint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawNavigationCard(Canvas c, RectF r, MapSurfaceController.DashboardState s,
                                    int cPrimary, int cText, int cSub) {
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setTextSize(17f);
        textPaint.setColor(cPrimary);
        c.drawText("CarPlay 导航引导", r.left + 22f, r.top + 34f, textPaint);

        if (s.speedKmh >= 0) {
            textPaint.setTextAlign(Paint.Align.RIGHT);
            textPaint.setTextSize(17f);
            textPaint.setColor(cSub);
            c.drawText(s.speedKmh + " km/h", r.right - 22f, r.top + 34f, textPaint);
        }

        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(56f);
        textPaint.setColor(cPrimary);
        c.drawText(navArrow(s.navAction), r.centerX(), r.centerY() - 18f, textPaint);

        String dist = formatDistance(s.navDistanceMeters);
        textPaint.setTextSize(38f);
        textPaint.setColor(cText);
        c.drawText(dist, r.centerX(), r.centerY() + 34f, textPaint);

        String road = !s.navRoadName.isEmpty() ? s.navRoadName : "前方路口";
        textPaint.setTypeface(Typeface.DEFAULT);
        textPaint.setTextSize(20f);
        textPaint.setColor(cSub);
        String roadEll = TextUtils.ellipsize(road, textPaint, r.width() - 36f, TextUtils.TruncateAt.END).toString();
        c.drawText(roadEll, r.centerX(), r.bottom - 34f, textPaint);
        textPaint.setTextAlign(Paint.Align.LEFT);
    }

    private static String modeBadgeText(String mode) {
        if (MapSurfaceController.MODE_CARPLAY.equals(mode)) {
            return "CarPlay 小窗";
        }
        if (MapSurfaceController.MODE_DASHBOARD.equals(mode)) {
            return "大屏看板";
        }
        return "智能自动";
    }

    private static String formatDistance(int meters) {
        if (meters <= 0) {
            return "--";
        }
        if (meters >= 1000) {
            return String.format(Locale.US, "%.1f km", meters / 1000f);
        }
        return meters + " m";
    }

    private static String navArrow(int action) {
        switch (action) {
            case 2:
            case 3:
                return "↰";
            case 4:
            case 5:
                return "↱";
            case 6:
            case 7:
                return "↶";
            case 8:
            case 9:
                return "↷";
            case 1:
            default:
                return "↑";
        }
    }
}
