package app.echosonar;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

import java.util.Arrays;
import java.util.Locale;

/** Distance readout + A-scan + scrolling echogram ("fish finder" waterfall). */
final class SonarView extends View {
    static final float MAX_R = 4f;
    static final float KPM = 2f / SonarEngine.SOUND_SPEED * SonarEngine.FS; // samples per metre of range
    static final int W = 240, H = 220;

    private final Bitmap wf = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
    private final int[] px = new int[W * H];
    private final float[] ascan = new float[W];
    private float[] sm;
    private float floor = 1e-3f, blindM = 0.3f, snr;
    private float distance = -1;
    private final float[] hist = new float[5];
    private int histI;
    private final float[] peakD = new float[4];
    private final float[] peakV = new float[4];
    private int peakN;
    private boolean running, ultra, hasData;
    private long lastFrame;
    private int frames;

    private final float dp;
    private final Paint pBig = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pUnit = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pSmall = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pLabel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pPanel = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pGrid = new Paint();
    private final Paint pCurve = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pMark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBlind = new Paint();
    private final Paint pBmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Path path = new Path();
    private final RectF rf = new RectF();
    private final Rect dst = new Rect();

    SonarView(Context c) {
        super(c);
        dp = getResources().getDisplayMetrics().density;
        pBig.setColor(Palette.ACCENT);
        pBig.setTextSize(78 * dp);
        pBig.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        pUnit.setColor(Palette.ACCENT);
        pUnit.setTextSize(26 * dp);
        pUnit.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        pSmall.setColor(Palette.DIM);
        pSmall.setTextSize(13 * dp);
        pLabel.setColor(Palette.DIM);
        pLabel.setTextSize(11 * dp);
        pLabel.setTypeface(Typeface.MONOSPACE);
        pPanel.setColor(Palette.PANEL);
        pGrid.setColor(Palette.GRID);
        pGrid.setStrokeWidth(1);
        pCurve.setColor(Palette.ACCENT);
        pCurve.setStyle(Paint.Style.STROKE);
        pCurve.setStrokeWidth(1.6f * dp);
        pCurve.setStrokeJoin(Paint.Join.ROUND);
        pMark.setStrokeWidth(1.5f * dp);
        pBlind.setColor(0x99070B0D);
        clear();
    }

    void clear() {
        Arrays.fill(px, Palette.lut(0));
        wf.setPixels(px, 0, W, 0, 0, W, H);
        Arrays.fill(ascan, 0);
        Arrays.fill(hist, Float.NaN);
        sm = null;
        distance = -1;
        peakN = 0;
        hasData = false;
        frames = 0;
        invalidate();
    }

    void setRunning(boolean r, boolean ultrasonic) {
        running = r;
        ultra = ultrasonic;
        if (r) clear();
        invalidate();
    }

    float getDistance() { return running ? distance : -1; }

    void onFrame(SonarEngine.Frame f) {
        int maxK = Math.min(f.period - 1, (int) (MAX_R * KPM) + 16);
        if (sm == null || sm.length != maxK) {
            sm = Arrays.copyOf(f.env, maxK);
        } else {
            for (int k = 0; k < maxK; k++) sm[k] = sm[k] * 0.6f + f.env[k] * 0.4f;
        }
        snr = f.snrDb;
        frames++;

        int k = 1;
        while (k < maxK && sm[k] > 0.1f) k++;
        int kb = Math.max(k + 8, (int) (0.12f * KPM));
        kb = Math.min(kb, (int) (0.8f * KPM));
        blindM = kb / KPM;
        int kEnd = Math.min(maxK, (int) (MAX_R * KPM));

        float[] tmp = Arrays.copyOfRange(sm, kb, kEnd);
        Arrays.sort(tmp);
        floor = Math.max(tmp[tmp.length / 2], 1e-6f);
        float thr = floor * 2.8f;

        // Nearest strong reflection = local maximum with the best range-compensated strength
        // (a slope of the direct-path tail is not an echo).
        int best = -1;
        float bs = 0;
        for (k = kb + 6; k < kEnd - 6; k++) {
            float v = sm[k];
            if (v <= thr) continue;
            boolean isMax = true;
            for (int o = -6; o <= 6 && isMax; o++) if (sm[k + o] > v) isMax = false;
            if (!isMax) continue;
            float s = v * (float) Math.sqrt(k);
            if (s > bs) { bs = s; best = k; }
        }
        float raw = best > 0 ? best / KPM : Float.NaN;
        hist[histI] = raw;
        histI = (histI + 1) % hist.length;
        float[] valid = new float[hist.length];
        int nv = 0;
        for (float v : hist) if (!Float.isNaN(v)) valid[nv++] = v;
        if (nv >= 3) {
            Arrays.sort(valid, 0, nv);
            distance = valid[nv / 2];
        } else {
            distance = -1;
        }

        peakN = 0;
        for (k = kb + 12; k < kEnd - 12; k++) {
            float v = sm[k];
            if (v <= thr) continue;
            boolean isMax = true;
            for (int o = -12; o <= 12 && isMax; o++) if (sm[k + o] > v) isMax = false;
            if (!isMax) continue;
            int pos = peakN < peakV.length ? peakN : peakV.length - 1;
            if (peakN == peakV.length && v <= peakV[pos]) continue;
            while (pos > 0 && peakV[pos - 1] < v) {
                peakV[pos] = peakV[pos - 1];
                peakD[pos] = peakD[pos - 1];
                pos--;
            }
            peakV[pos] = v;
            peakD[pos] = k / KPM;
            if (peakN < peakV.length) peakN++;
        }

        System.arraycopy(px, 0, px, W, W * (H - 1));
        for (int i = 0; i < W; i++) {
            int k0 = (int) (i * MAX_R / W * KPM);
            int k1 = Math.max(k0 + 1, (int) ((i + 1) * MAX_R / W * KPM));
            float m = 0;
            for (int j = k0; j < k1 && j < maxK; j++) m = Math.max(m, sm[j]);
            float db = (float) (20 * Math.log10(Math.max(m, 1e-7f) / floor));
            ascan[i] = db;
            float v = Math.max(0f, Math.min(1f, db / 30f));
            if (k1 <= kb) v *= 0.3f;
            px[i] = Palette.lut(v);
        }
        wf.setPixels(px, 0, W, 0, 0, W, H);
        hasData = true;
        lastFrame = SystemClock.uptimeMillis();
        invalidate();
    }

    private float xOf(float d, float left, float width) { return left + d / MAX_R * width; }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        float pad = 18 * dp;
        float left = pad, right = w - pad, width = right - left;

        // ---- Header: distance
        float baseY = pad + 76 * dp;
        String big;
        int bigColor = Palette.ACCENT;
        if (!running) {
            big = "—";
            bigColor = Palette.DIM;
        } else if (distance > 0) {
            big = String.format(new Locale("ru"), "%.2f", distance);
        } else {
            big = "···";
            bigColor = Palette.DIM;
        }
        pBig.setColor(bigColor);
        c.drawText(big, left - 4 * dp, baseY, pBig);
        float bw = pBig.measureText(big);
        if (running && distance > 0) c.drawText("м", left + bw + 4 * dp, baseY, pUnit);

        // status, right column
        long since = SystemClock.uptimeMillis() - lastFrame;
        float pulse = running ? Math.max(0f, 1f - since / 220f) : 0f;
        Paint dot = pMark;
        dot.setStyle(Paint.Style.FILL);
        dot.setColor(Palette.alpha(running ? Palette.ACCENT : Palette.DIM, (int) (90 + 165 * pulse)));
        float dotX = right - 6 * dp, dotY = pad + 14 * dp;
        c.drawCircle(dotX, dotY, (4 + 3 * pulse) * dp, dot);
        pSmall.setTextAlign(Paint.Align.RIGHT);
        pSmall.setColor(running ? Palette.TEXT : Palette.DIM);
        c.drawText(running ? (ultra ? "УЛЬТРАЗВУК" : "СОНАР") : "ОЖИДАНИЕ", dotX - 14 * dp, dotY + 5 * dp, pSmall);
        pSmall.setColor(Palette.DIM);
        if (running && hasData) {
            int q = Math.round(snr);
            pSmall.setColor(q < 14 ? Palette.AMBER : Palette.DIM);
            c.drawText("сигнал " + q + " дБ", right, dotY + 26 * dp, pSmall);
            pSmall.setColor(Palette.DIM);
            c.drawText(String.format(new Locale("ru"), "мёртвая зона %.2f м", blindM), right, dotY + 45 * dp, pSmall);
        }
        pSmall.setTextAlign(Paint.Align.LEFT);

        String sub;
        if (!running) sub = "Нажми ▶ и направь низ телефона на стену";
        else if (!hasData) sub = "Слушаю эхо…";
        else if (snr < 14) sub = "Слабый сигнал: прибавь громкость, убери чехол с динамика";
        else if (distance > 0) sub = "до ближайшего отражения · эхо: " + peakN;
        else sub = "Отражений не слышно — подойди к стене ближе";
        pSmall.setColor(running && snr < 14 && hasData ? Palette.AMBER : Palette.DIM);
        c.drawText(sub, left, baseY + 24 * dp, pSmall);

        // ---- A-scan panel
        float aTop = baseY + 44 * dp, aH = 120 * dp, aBot = aTop + aH;
        rf.set(left, aTop, right, aBot);
        c.drawRoundRect(rf, 14 * dp, 14 * dp, pPanel);
        for (int m = 1; m < 8; m++) {
            float x = xOf(m * 0.5f, left, width);
            pGrid.setAlpha(m % 2 == 0 ? 70 : 30);
            c.drawLine(x, aTop + 6 * dp, x, aBot - 6 * dp, pGrid);
        }
        pGrid.setAlpha(40);
        for (int g = 1; g < 3; g++) {
            float y = aTop + aH * g / 3f;
            c.drawLine(left + 8 * dp, y, right - 8 * dp, y, pGrid);
        }
        if (hasData) {
            path.reset();
            for (int i = 0; i < W; i++) {
                float x = left + (i + 0.5f) / W * width;
                float v = Math.max(0f, Math.min(1f, (ascan[i] + 3f) / 36f));
                float y = aBot - 8 * dp - v * (aH - 16 * dp);
                if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
            }
            Path fill = new Path(path);
            fill.lineTo(right, aBot - 8 * dp);
            fill.lineTo(left, aBot - 8 * dp);
            fill.close();
            pFill.setShader(new LinearGradient(0, aTop, 0, aBot, 0x553CFFB4, 0x003CFFB4, Shader.TileMode.CLAMP));
            c.drawPath(fill, pFill);
            c.drawPath(path, pCurve);

            float bx = xOf(blindM, left, width);
            c.save();
            c.clipRect(left, aTop, bx, aBot);
            rf.set(left, aTop, right, aBot);
            c.drawRoundRect(rf, 14 * dp, 14 * dp, pBlind);
            c.restore();

            pMark.setStyle(Paint.Style.FILL);
            for (int i = 0; i < peakN; i++) {
                float x = xOf(peakD[i], left, width);
                pMark.setColor(Palette.alpha(Palette.AMBER, 220 - i * 40));
                Path tri = new Path();
                tri.moveTo(x, aTop + 16 * dp);
                tri.lineTo(x - 5 * dp, aTop + 7 * dp);
                tri.lineTo(x + 5 * dp, aTop + 7 * dp);
                tri.close();
                c.drawPath(tri, pMark);
            }
            if (distance > 0) {
                float x = xOf(distance, left, width);
                pMark.setColor(Palette.alpha(Palette.ACCENT, 200));
                c.drawLine(x, aTop + 18 * dp, x, aBot - 6 * dp, pMark);
            }
        } else {
            pSmall.setTextAlign(Paint.Align.CENTER);
            pSmall.setColor(Palette.DIM);
            c.drawText("профиль эха (A-скан)", left + width / 2, aTop + aH / 2 + 5 * dp, pSmall);
            pSmall.setTextAlign(Paint.Align.LEFT);
        }

        // axis labels
        float axY = aBot + 16 * dp;
        pLabel.setTextAlign(Paint.Align.CENTER);
        for (int m = 0; m <= 4; m++) {
            float x = xOf(m, left, width);
            if (m == 0) pLabel.setTextAlign(Paint.Align.LEFT);
            else if (m == 4) pLabel.setTextAlign(Paint.Align.RIGHT);
            else pLabel.setTextAlign(Paint.Align.CENTER);
            c.drawText(m == 4 ? "4 м" : String.valueOf(m), x, axY, pLabel);
        }
        pLabel.setTextAlign(Paint.Align.LEFT);

        // ---- Echogram
        float wTop = axY + 12 * dp;
        float wBot = h - 104 * dp;
        if (wBot - wTop > 40 * dp) {
            rf.set(left, wTop, right, wBot);
            c.save();
            Path clip = new Path();
            clip.addRoundRect(rf, 14 * dp, 14 * dp, Path.Direction.CW);
            c.clipPath(clip);
            dst.set((int) left, (int) wTop, (int) right, (int) wBot);
            c.drawBitmap(wf, null, dst, pBmp);
            for (int m = 1; m < 4; m++) {
                float x = xOf(m, left, width);
                pGrid.setAlpha(50);
                c.drawLine(x, wTop, x, wBot, pGrid);
            }
            if (running && distance > 0) {
                float x = xOf(distance, left, width);
                pMark.setColor(0x663CFFB4);
                c.drawLine(x, wTop, x, wTop + 26 * dp, pMark);
            }
            c.restore();
            pLabel.setColor(0x996F8A84);
            c.drawText("эхограмма · время ↓", left + 10 * dp, wBot - 10 * dp, pLabel);
            pLabel.setColor(Palette.DIM);
        }

        if (running) postInvalidateDelayed(40);
    }
}
