package com.konkril.navaraobd;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import java.util.Locale;

/** Indicador de arco grande y legible desde el asiento. */
public class GaugeView extends View {
    public static final int OK = Color.rgb(46, 204, 113), WARN = Color.rgb(255, 176, 0),
            CRIT = Color.rgb(255, 59, 48), IDLE = Color.rgb(70, 76, 84);

    private final String title, unit;
    private final double min, max;
    private final int decimals;
    private Double value;
    private int color = OK;

    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), track = new Paint(Paint.ANTI_ALIAS_FLAG),
            arc = new Paint(Paint.ANTI_ALIAS_FLAG), big = new Paint(Paint.ANTI_ALIAS_FLAG),
            small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF(), box = new RectF();

    public GaugeView(Context c, String title, String unit, double min, double max, int decimals) {
        super(c);
        this.title = title; this.unit = unit; this.min = min; this.max = max; this.decimals = decimals;
        bg.setColor(Color.rgb(22, 26, 31));
        track.setStyle(Paint.Style.STROKE); track.setStrokeCap(Paint.Cap.ROUND); track.setColor(Color.rgb(44, 50, 58));
        arc.setStyle(Paint.Style.STROKE); arc.setStrokeCap(Paint.Cap.ROUND);
        big.setColor(Color.WHITE); big.setTextAlign(Paint.Align.CENTER); big.setTypeface(Typeface.DEFAULT_BOLD);
        small.setColor(Color.rgb(160, 168, 176)); small.setTextAlign(Paint.Align.CENTER);
    }

    public void set(Double v, int level) {
        value = v;
        color = v == null ? IDLE : level;
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), pad = Math.min(w, h) * 0.06f;
        box.set(4, 4, w - 4, h - 4);
        c.drawRoundRect(box, 18, 18, bg);

        float titleH = h * 0.13f;
        small.setTextSize(titleH * 0.8f);
        c.drawText(title, w / 2, pad + titleH * 0.8f, small);

        float size = Math.min(w - pad * 2, (h - titleH - pad * 2) * 1.25f);
        float stroke = size * 0.09f;
        track.setStrokeWidth(stroke); arc.setStrokeWidth(stroke);
        float cx = w / 2, cy = pad + titleH + size / 2 + stroke / 2;
        r.set(cx - size / 2 + stroke, cy - size / 2 + stroke, cx + size / 2 - stroke, cy + size / 2 - stroke);
        c.drawArc(r, 150, 240, false, track);
        if (value != null) {
            float frac = (float) Math.max(0, Math.min(1, (value - min) / (max - min)));
            arc.setColor(color);
            c.drawArc(r, 150, Math.max(2, 240 * frac), false, arc);
        }
        String txt = value == null ? "--" : String.format(Locale.US, "%." + decimals + "f", value);
        big.setTextSize(size * 0.26f);
        big.setColor(value == null ? IDLE : (color == OK ? Color.WHITE : color));
        c.drawText(txt, cx, cy + size * 0.09f, big);
        small.setTextSize(size * 0.11f);
        c.drawText(unit, cx, cy + size * 0.27f, small);
    }
}
