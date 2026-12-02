package app.echosonar;

import android.graphics.Color;

final class Palette {
    static final int BG = 0xFF070B0D;
    static final int PANEL = 0xFF0E161A;
    static final int PANEL2 = 0xFF132026;
    static final int ACCENT = 0xFF3CFFB4;
    static final int AMBER = 0xFFFFB347;
    static final int TEXT = 0xFFE6F2EE;
    static final int DIM = 0xFF6F8A84;
    static final int GRID = 0x223CFFB4;

    private static final int[] LUT = new int[256];

    static {
        float[] pos = {0f, 0.22f, 0.48f, 0.72f, 0.9f, 1f};
        int[] col = {0xFF02080A, 0xFF05303A, 0xFF0C8C6C, 0xFF6CF5A2, 0xFFF4F08A, 0xFFFFFFFF};
        for (int i = 0; i < 256; i++) {
            float v = i / 255f;
            int s = 0;
            while (s < pos.length - 2 && v > pos[s + 1]) s++;
            float t = (v - pos[s]) / (pos[s + 1] - pos[s]);
            LUT[i] = lerp(col[s], col[s + 1], Math.max(0f, Math.min(1f, t)));
        }
    }

    private Palette() { }

    static int lut(float v) {
        int i = (int) (v * 255f);
        if (i < 0) i = 0;
        if (i > 255) i = 255;
        return LUT[i];
    }

    static int lerp(int a, int b, float t) {
        int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
        int br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        return 0xFF000000 | ((int) (ar + (br - ar) * t) << 16) | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }

    static int hsv(float h, float s, float v) {
        h = ((h % 360f) + 360f) % 360f;
        return Color.HSVToColor(new float[]{h, s, v});
    }

    static int alpha(int c, int a) { return (c & 0x00FFFFFF) | (Math.max(0, Math.min(255, a)) << 24); }
}
