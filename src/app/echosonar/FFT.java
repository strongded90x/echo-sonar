package app.echosonar;

/** In-place iterative radix-2 complex FFT. */
final class FFT {
    final int n;
    private final float[] cosT, sinT;
    private final int[] rev;

    FFT(int n) {
        if (Integer.bitCount(n) != 1) throw new IllegalArgumentException("n must be power of 2");
        this.n = n;
        int bits = Integer.numberOfTrailingZeros(n);
        rev = new int[n];
        for (int i = 0; i < n; i++) rev[i] = Integer.reverse(i) >>> (32 - bits);
        cosT = new float[n / 2];
        sinT = new float[n / 2];
        for (int i = 0; i < n / 2; i++) {
            double a = -2.0 * Math.PI * i / n;
            cosT[i] = (float) Math.cos(a);
            sinT[i] = (float) Math.sin(a);
        }
    }

    void transform(float[] re, float[] im, boolean inverse) {
        for (int i = 0; i < n; i++) {
            int j = rev[i];
            if (j > i) {
                float t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int size = 2; size <= n; size <<= 1) {
            int half = size >> 1, step = n / size;
            for (int i = 0; i < n; i += size) {
                for (int j = 0; j < half; j++) {
                    int t = j * step;
                    float wr = cosT[t], wi = inverse ? -sinT[t] : sinT[t];
                    int a = i + j, b = a + half;
                    float xr = re[b] * wr - im[b] * wi;
                    float xi = re[b] * wi + im[b] * wr;
                    re[b] = re[a] - xr;
                    im[b] = im[a] - xi;
                    re[a] += xr;
                    im[a] += xi;
                }
            }
        }
        if (inverse) {
            float s = 1f / n;
            for (int i = 0; i < n; i++) { re[i] *= s; im[i] *= s; }
        }
    }
}
