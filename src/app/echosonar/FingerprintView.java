package app.echosonar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** 4 x 16 heatmap: frequency bands (rows) by log-time bins (columns). */
final class FingerprintView extends View {
    private float[] data;
    private float progress = -1;
    private final float dp;
    private final Paint cell = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    FingerprintView(Context c) {
        super(c);
        dp = getResources().getDisplayMetrics().density;
        label.setColor(Palette.DIM);
        label.setTextSize(10 * dp);
        bar.setColor(Palette.ACCENT);
    }

    void setData(float[] d) { data = d; invalidate(); }

    void setProgress(float p) { progress = p; invalidate(); }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float lblW = 0, top = 2 * dp, bottom = h - 16 * dp;
        float gap = 3 * dp;
        float cw = (w - lblW) / Fingerprint.BINS, ch = (bottom - top) / Fingerprint.BANDS;
        float min = 0, max = 1;
        if (data != null) {
            min = Float.MAX_VALUE; max = -Float.MAX_VALUE;
            for (float v : data) { min = Math.min(min, v); max = Math.max(max, v); }
            if (max - min < 1) max = min + 1;
        }
        for (int b = 0; b < Fingerprint.BANDS; b++) {
            for (int i = 0; i < Fingerprint.BINS; i++) {
                float x = lblW + i * cw, y = top + (Fingerprint.BANDS - 1 - b) * ch;
                r.set(x + gap / 2, y + gap / 2, x + cw - gap / 2, y + ch - gap / 2);
                if (data == null) cell.setColor(Palette.PANEL2);
                else cell.setColor(Palette.lut(0.08f + 0.92f * (data[b * Fingerprint.BINS + i] - min) / (max - min)));
                c.drawRoundRect(r, 3 * dp, 3 * dp, cell);
            }
        }
        if (progress >= 0 && progress < 1) {
            r.set(0, bottom + 4 * dp, w * progress, bottom + 6 * dp);
            c.drawRoundRect(r, dp, dp, bar);
        }
        label.setTextAlign(Paint.Align.LEFT);
        c.drawText("ранние отражения", 0, h - 2 * dp, label);
        label.setTextAlign(Paint.Align.RIGHT);
        c.drawText("поздний хвост · 0,3 с", w, h - 2 * dp, label);
    }
}
