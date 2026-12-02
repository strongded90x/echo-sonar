package app.echosonar;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Random;

/** Generative "echo portrait": a room's acoustic fingerprint rendered as a symmetric light sculpture. */
final class PortraitView extends View {
    private float[] fp;
    private String label;
    private Bitmap bmp;
    private final float dp;
    private final Paint hint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);

    PortraitView(Context c) {
        super(c);
        dp = getResources().getDisplayMetrics().density;
        hint.setColor(Palette.DIM);
        hint.setTextSize(14 * dp);
        hint.setTextAlign(Paint.Align.CENTER);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(1.2f * dp);
    }

    void setData(float[] fp, String label) {
        this.fp = fp;
        this.label = label;
        bmp = null;
        invalidate();
    }

    boolean hasData() { return fp != null; }

    Bitmap exportBitmap(int size) { return fp == null ? null : render(fp, label, size); }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        int size = Math.min(w, h);
        float ox = (w - size) / 2f, oy = (h - size) / 2f;
        if (fp == null) {
            for (int i = 0; i < 6; i++) {
                ring.setColor(Palette.alpha(Palette.ACCENT, 50 - i * 7));
                c.drawCircle(w / 2f, h / 2f, size * (0.12f + i * 0.065f), ring);
            }
            c.drawText("Каждая комната звучит по-своему.", w / 2f, h / 2f + size * 0.5f - 52 * dp, hint);
            c.drawText("Послушай её — и получишь её портрет.", w / 2f, h / 2f + size * 0.5f - 30 * dp, hint);
            return;
        }
        if (bmp == null || bmp.getWidth() != size) bmp = render(fp, label, size);
        c.drawBitmap(bmp, ox, oy, null);
    }

    static Bitmap render(float[] fp, String label, int size) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        long seed = 1469598103934665603L;
        for (float v : fp) seed = (seed ^ Math.round(v * 2)) * 1099511628211L;
        Random rnd = new Random(seed);

        float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
        for (float v : fp) { min = Math.min(min, v); max = Math.max(max, v); }
        float span = Math.max(1f, max - min);
        float[] amp = new float[fp.length];
        for (int i = 0; i < fp.length; i++) amp[i] = (fp[i] - min) / span;

        float hue0 = rnd.nextFloat() * 360f;
        int sym = 3 + rnd.nextInt(6);
        float cx = size / 2f, cy = size * 0.47f, R = size * 0.40f;
        float u = size / 1000f;

        Paint bg = new Paint();
        bg.setShader(new RadialGradient(cx, cy, size * 0.8f, Palette.hsv(hue0, 0.7f, 0.17f), 0xFF020304, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, size, size, bg);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, 1.3f * u));
        p.setBlendMode(BlendMode.PLUS);
        Path path = new Path();
        int steps = 540;
        for (int band = 0; band < Fingerprint.BANDS; band++) {
            float hue = hue0 + band * 32f + rnd.nextFloat() * 12f;
            float ph = rnd.nextFloat() * 6.2832f;
            int layers = 22;
            for (int L = 0; L < layers; L++) {
                float lf = L / (float) layers;
                path.reset();
                double base = 0.26 + 0.22 * band / 3.0 + 0.42 * lf;
                for (int t = 0; t <= steps; t++) {
                    double th = t / (double) steps * 2 * Math.PI;
                    double mod = 0;
                    for (int i = 0; i < Fingerprint.BINS; i++) {
                        float a = amp[band * Fingerprint.BINS + i];
                        mod += a * Math.sin(th * sym * (1 + (i % 3)) + ph + i * 0.9 + lf * 1.9) / (1 + i * 0.35);
                    }
                    double rr = R * (base + 0.13 * mod);
                    float x = (float) (cx + rr * Math.cos(th));
                    float y = (float) (cy + rr * Math.sin(th));
                    if (t == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                path.close();
                p.setColor(Palette.hsv(hue + lf * 50f, 0.72f, 1f));
                p.setAlpha((int) (14 + 46 * (1 - lf)));
                c.drawPath(path, p);
            }
        }

        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setBlendMode(BlendMode.PLUS);
        for (int j = 0; j < fp.length; j++) {
            float a = amp[j];
            int band = j / Fingerprint.BINS, i = j % Fingerprint.BINS;
            double ang0 = i / (double) Fingerprint.BINS * 2 * Math.PI / sym + band * 0.37;
            float dist = R * (0.10f + 0.95f * i / Fingerprint.BINS);
            dot.setColor(Palette.hsv(hue0 + 180 + band * 25, 0.4f, 1f));
            dot.setAlpha((int) (30 + 170 * a));
            for (int s = 0; s < sym; s++) {
                double ang = ang0 + s * 2 * Math.PI / sym;
                c.drawCircle((float) (cx + dist * Math.cos(ang)), (float) (cy + dist * Math.sin(ang)), (1.5f + 5f * a * a) * u, dot);
            }
        }

        Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        glow.setShader(new RadialGradient(cx, cy, R * 0.22f, Palette.alpha(Palette.hsv(hue0 + 40, 0.3f, 1f), 200), 0x00000000, Shader.TileMode.CLAMP));
        glow.setBlendMode(BlendMode.PLUS);
        c.drawCircle(cx, cy, R * 0.22f, glow);

        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setTextAlign(Paint.Align.CENTER);
        t.setColor(0xDDE6F2EE);
        t.setTextSize(34 * u);
        t.setLetterSpacing(0.25f);
        t.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        String title = (label == null || label.isEmpty() ? "без названия" : label).toUpperCase(new Locale("ru"));
        c.drawText(title, cx, size * 0.935f, t);
        t.setTextSize(19 * u);
        t.setColor(0x886F8A84);
        t.setLetterSpacing(0.15f);
        String date = new SimpleDateFormat("d MMMM yyyy · HH:mm", new Locale("ru")).format(new Date());
        c.drawText("ЭХО · акустический портрет · " + date, cx, size * 0.97f, t);
        return b;
    }
}
