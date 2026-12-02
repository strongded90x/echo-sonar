package app.echosonar;

/**
 * Acoustic room fingerprint: per-frequency-band energy decay of the room's
 * impulse response, binned on a log time axis (1.5 ms .. 300 ms).
 */
final class Fingerprint {
    static final int BANDS = 4, BINS = 16, N = BANDS * BINS;
    static final int PERIOD = 16384;
    static final float[][] BAND_HZ = {{2000, 3500}, {3500, 6000}, {6000, 10000}, {10000, 16000}};
    static final int[] EDGES = new int[BINS + 1];

    static {
        for (int i = 0; i <= BINS; i++) {
            double ms = 1.5 * Math.pow(200.0, i / (double) BINS);
            EDGES[i] = (int) Math.round(ms * SonarEngine.FS / 1000.0);
        }
    }

    private Fingerprint() { }

    static void accumulate(float[] acc, float[][] bands) {
        for (int b = 0; b < BANDS; b++) {
            float[] e = bands[b];
            for (int i = 0; i < BINS; i++) {
                int k0 = EDGES[i], k1 = Math.min(EDGES[i + 1], e.length);
                double s = 0;
                for (int k = k0; k < k1; k++) s += e[k];
                acc[b * BINS + i] += (float) (s / Math.max(1, k1 - k0));
            }
        }
    }

    static float[] finish(float[] acc, int count) {
        float[] f = new float[N];
        for (int j = 0; j < N; j++) f[j] = (float) (10 * Math.log10(acc[j] / Math.max(1, count) + 1e-12));
        return f;
    }

    /** RMS difference in dB after removing each vector's mean level. */
    static float distance(float[] a, float[] b) {
        double ma = 0, mb = 0;
        for (int i = 0; i < N; i++) { ma += a[i]; mb += b[i]; }
        ma /= N; mb /= N;
        double s = 0;
        for (int i = 0; i < N; i++) {
            double d = (a[i] - ma) - (b[i] - mb);
            s += d * d;
        }
        return (float) Math.sqrt(s / N);
    }
}
