package com.xeno.networkbooster;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import java.util.ArrayDeque;

public class GraphView extends View {
    private final ArrayDeque<Float> down = new ArrayDeque<>(), up = new ArrayDeque<>();
    private final Paint pd = new Paint(Paint.ANTI_ALIAS_FLAG), pu = new Paint(Paint.ANTI_ALIAS_FLAG), pg = new Paint();
    public GraphView(Context c) {
        super(c);
        pd.setColor(Color.rgb(0, 191, 255)); pd.setStrokeWidth(4); pd.setStyle(Paint.Style.STROKE);
        pu.setColor(Color.rgb(0, 255, 170)); pu.setStrokeWidth(3); pu.setStyle(Paint.Style.STROKE);
        pg.setColor(Color.rgb(30, 50, 70)); pg.setStrokeWidth(1);
        setBackgroundColor(Color.rgb(5, 12, 22));
    }
    public void push(float dMbps, float uMbps) {
        down.addLast(dMbps); up.addLast(uMbps);
        while (down.size() > 60) { down.pollFirst(); up.pollFirst(); }
        invalidate();
    }
    @Override protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        int w = getWidth(), h = getHeight();
        for (int i = 1; i < 4; i++) cv.drawLine(0, h * i / 4f, w, h * i / 4f, pg);
        float max = 1f;
        for (float v : down) max = Math.max(max, v);
        for (float v : up) max = Math.max(max, v);
        drawSeries(cv, down, pd, w, h, max);
        drawSeries(cv, up, pu, w, h, max);
    }
    private void drawSeries(Canvas cv, ArrayDeque<Float> s, Paint p, int w, int h, float max) {
        if (s.size() < 2) return;
        Path path = new Path(); int i = 0;
        for (float v : s) {
            float x = w * i / 59f, y = h - 6 - (h - 12) * (v / max);
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            i++;
        }
        cv.drawPath(path, p);
    }
}
