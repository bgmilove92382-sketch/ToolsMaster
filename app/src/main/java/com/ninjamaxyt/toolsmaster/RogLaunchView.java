package com.ninjamaxyt.toolsmaster;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

public class RogLaunchView extends View {

    private float progress = 0f; // 0.0 to 1.0
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bladePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public RogLaunchView(Context context, AttributeSet attrs) {
        super(context, attrs);
        ringPaint.setStyle(Paint.Style.STROKE);
        textPaint.setColor(Color.WHITE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setFakeBoldText(true);

        subTextPaint.setColor(Color.parseColor("#76FF03"));
        subTextPaint.setTextAlign(Paint.Align.CENTER);
        subTextPaint.setFakeBoldText(true);

        barBgPaint.setColor(Color.parseColor("#1E232B"));
        barFillPaint.setColor(Color.parseColor("#76FF03"));
    }

    public void setProgress(float p) {
        this.progress = Math.max(0f, Math.min(1f, p));
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float cx = w / 2f;
        float cy = h * 0.44f;

        // 1. Deep Cyber Background + Radial Glow
        bgPaint.setColor(Color.parseColor("#07080B"));
        canvas.drawRect(0, 0, w, h, bgPaint);

        float glowRadius = Math.max(120f, w * 0.65f * progress);
        int glowColor = progress > 0.75f ? Color.parseColor("#44FF1744") : Color.parseColor("#3876FF03");
        bgPaint.setShader(new RadialGradient(cx, cy, glowRadius, glowColor, Color.TRANSPARENT, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, glowRadius, bgPaint);
        bgPaint.setShader(null);

        // 2. ROG Side Energy Blades (Slide from left & right edges toward center)
        float slideFactor = Math.min(1f, progress * 1.6f);
        float bladeReach = (cx - 110f) * slideFactor;

        bladePaint.setShader(new LinearGradient(0, cy, cx, cy, Color.TRANSPARENT, Color.parseColor("#76FF03"), Shader.TileMode.CLAMP));
        Path leftBlade = new Path();
        leftBlade.moveTo(0, cy - 36f);
        leftBlade.lineTo(bladeReach, cy - 8f);
        leftBlade.lineTo(bladeReach + 24f, cy);
        leftBlade.lineTo(bladeReach, cy + 8f);
        leftBlade.lineTo(0, cy + 36f);
        leftBlade.close();
        canvas.drawPath(leftBlade, bladePaint);

        bladePaint.setShader(new LinearGradient(w, cy, cx, cy, Color.TRANSPARENT, Color.parseColor("#FF1744"), Shader.TileMode.CLAMP));
        Path rightBlade = new Path();
        rightBlade.moveTo(w, cy - 36f);
        rightBlade.lineTo(w - bladeReach, cy - 8f);
        rightBlade.lineTo(w - bladeReach - 24f, cy);
        rightBlade.lineTo(w - bladeReach, cy + 8f);
        rightBlade.lineTo(w, cy + 36f);
        rightBlade.close();
        canvas.drawPath(rightBlade, bladePaint);
        bladePaint.setShader(null);

        // 3. Rotating Outer & Inner Tech Arcs
        float outerR = 135f;
        ringPaint.setStrokeWidth(7f);
        ringPaint.setColor(Color.parseColor("#252B36"));
        canvas.drawCircle(cx, cy, outerR, ringPaint);

        ringPaint.setColor(Color.parseColor("#76FF03"));
        RectF outerRect = new RectF(cx - outerR, cy - outerR, cx + outerR, cy + outerR);
        float rot = progress * 540f;
        canvas.drawArc(outerRect, -90f + rot, 110f, false, ringPaint);
        canvas.drawArc(outerRect, 90f + rot, 110f, false, ringPaint);

        float innerR = 104f;
        ringPaint.setStrokeWidth(5f);
        ringPaint.setColor(Color.parseColor("#FF1744"));
        RectF innerRect = new RectF(cx - innerR, cy - innerR, cx + innerR, cy + innerR);
        canvas.drawArc(innerRect, -rot * 1.4f, 140f, false, ringPaint);
        canvas.drawArc(innerRect, 180f - rot * 1.4f, 140f, false, ringPaint);

        // 4. Central Hexagon Core
        float hexR = 72f + (float) Math.sin(progress * Math.PI * 6f) * 4f;
        Path hex = new Path();
        for (int i = 0; i < 6; i++) {
            double angle = Math.toRadians(60 * i - 30);
            float hx = cx + (float) (hexR * Math.cos(angle));
            float hy = cy + (float) (hexR * Math.sin(angle));
            if (i == 0) hex.moveTo(hx, hy);
            else hex.lineTo(hx, hy);
        }
        hex.close();
        corePaint.setStyle(Paint.Style.FILL);
        corePaint.setColor(Color.parseColor("#11151C"));
        canvas.drawPath(hex, corePaint);

        corePaint.setStyle(Paint.Style.STROKE);
        corePaint.setStrokeWidth(4f);
        corePaint.setColor(progress > 0.75f ? Color.parseColor("#FF1744") : Color.parseColor("#76FF03"));
        canvas.drawPath(hex, corePaint);

        // 5. Center Percentage & Status Text
        int pct = (int) (progress * 100);
        textPaint.setTextSize(38f);
        canvas.drawText(pct + "%", cx, cy + 13f, textPaint);

        subTextPaint.setTextSize(26f);
        String phase = progress < 0.4f ? "X-MODE OVERCLOCKING"
                : (progress < 0.8f ? "UNLOCKING MAX FPS ENGINE" : "IGNITING BGMI...");
        canvas.drawText(phase, cx, cy + 205f, subTextPaint);

        // 6. Sleek Bottom Progress Bar
        float barW = w * 0.68f;
        float barLeft = cx - barW / 2f;
        float barTop = cy + 232f;
        canvas.drawRoundRect(new RectF(barLeft, barTop, barLeft + barW, barTop + 12f), 6f, 6f, barBgPaint);
        canvas.drawRoundRect(new RectF(barLeft, barTop, barLeft + barW * progress, barTop + 12f), 6f, 6f, barFillPaint);
    }
}