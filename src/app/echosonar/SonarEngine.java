package app.echosonar;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;

/**
 * Active acoustic sonar.
 *
 * The speaker loops a buffer of length P that holds one short chirp, so the
 * emitted signal is exactly P-periodic. The microphone stream is cut into
 * P-sample blocks; because the signal is periodic, a circular matched filter
 * over any P-block yields the full echo profile regardless of phase. The
 * strongest peak is the direct speaker-to-mic path and serves as time zero.
 */
final class SonarEngine {
    static final int FS = 48000;
    static final float SOUND_SPEED = 343f;

    interface Listener {
        void onFrame(Frame f);
        void onEngineError(String msg);
    }

    static final class Frame {
        int gen;
        int period;
        /** Envelope of the matched filter output, rotated so that direct path is index 0, normalised to 1 there. */
        float[] env;
        /** Optional per-band energy envelopes (same rotation, normalised). */
        float[][] bands;
        float snrDb;
    }

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean running;
    private Thread thread;
    private Listener listener;
    private volatile int gen;

    SonarEngine(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    void setListener(Listener l) { listener = l; }

    int generation() { return gen; }

    boolean isRunning() { return running; }

    synchronized void start(final int period, final boolean ultrasonic, final float[][] bandHz) {
        stop();
        running = true;
        final int myGen = ++gen;
        thread = new Thread(() -> loop(myGen, period, ultrasonic, bandHz), "echo-sonar");
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
    }

    synchronized void stop() {
        running = false;
        gen++;
        if (thread != null) {
            try { thread.join(1000); } catch (InterruptedException ignored) { }
            thread = null;
        }
    }

    private void loop(int myGen, int P, boolean ultra, float[][] bandHz) {
        AudioRecord rec = null;
        AudioTrack tr = null;
        try {
            final int mask = P - 1;
            float f0 = ultra ? 17500f : 2000f;
            float f1 = ultra ? 21500f : 16000f;
            int L = ultra ? 288 : 240;
            double T = L / (double) FS;

            float[] chirp = new float[P];
            short[] play = new short[P];
            for (int i = 0; i < L; i++) {
                double t = i / (double) FS;
                double ph = 2 * Math.PI * (f0 * t + (f1 - f0) * t * t / (2 * T));
                double w = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (L - 1));
                float s = (float) (Math.sin(ph) * w);
                chirp[i] = s;
                play[i] = (short) (s * 0.9f * 32767f);
            }

            FFT fft = new FFT(P);
            float[] cr = chirp.clone(), ci = new float[P];
            fft.transform(cr, ci, false);

            int src = MediaRecorder.AudioSource.VOICE_RECOGNITION;
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null && "true".equals(am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED))) {
                src = MediaRecorder.AudioSource.UNPROCESSED;
            }
            int minB = AudioRecord.getMinBufferSize(FS, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int recBuf = Math.max(minB * 4, P * 2 * 4);
            rec = new AudioRecord(src, FS, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, recBuf);
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                rec.release();
                rec = new AudioRecord(MediaRecorder.AudioSource.MIC, FS, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, recBuf);
            }
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) throw new IllegalStateException("Микрофон недоступен");

            tr = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(FS)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(P * 2)
                    .build();
            tr.write(play, 0, P);
            tr.setLoopPoints(0, P, -1);

            rec.startRecording();
            tr.play();

            short[] buf = new short[P];
            float[] re = new float[P], im = new float[P];
            float[] yr = new float[P], yi = new float[P];
            float[] env = new float[P];
            int nb = bandHz == null ? 0 : bandHz.length;
            int skip = 3;

            while (running) {
                int got = 0;
                while (got < P && running) {
                    int r = rec.read(buf, got, P - got);
                    if (r < 0) throw new IllegalStateException("Ошибка чтения микрофона: " + r);
                    got += r;
                }
                if (!running) break;
                if (skip > 0) { skip--; continue; }

                for (int i = 0; i < P; i++) { re[i] = buf[i] / 32768f; im[i] = 0f; }
                fft.transform(re, im, false);
                // Y = X * conj(C)
                for (int i = 0; i < P; i++) {
                    float a = re[i], b = im[i];
                    yr[i] = a * cr[i] + b * ci[i];
                    yi[i] = b * cr[i] - a * ci[i];
                }
                analyticEnvelope(fft, yr, yi, re, im, env, 1, P / 2 - 1, false);

                int d = 0;
                float peak = 0;
                for (int i = 0; i < P; i++) if (env[i] > peak) { peak = env[i]; d = i; }
                if (peak <= 0) continue;

                Frame fr = new Frame();
                fr.gen = myGen;
                fr.period = P;
                fr.env = new float[P];
                float inv = 1f / peak;
                for (int k = 0; k < P; k++) fr.env[k] = env[(d + k) & mask] * inv;
                double tail = 0;
                int t0 = P * 3 / 4;
                for (int k = t0; k < P; k++) tail += fr.env[k];
                tail /= (P - t0);
                fr.snrDb = (float) (-20 * Math.log10(Math.max(tail, 1e-7)));

                if (nb > 0) {
                    fr.bands = new float[nb][];
                    for (int b = 0; b < nb; b++) {
                        int lo = Math.max(1, Math.round(bandHz[b][0] / FS * P));
                        int hi = Math.min(P / 2 - 1, Math.round(bandHz[b][1] / FS * P));
                        analyticEnvelope(fft, yr, yi, re, im, env, lo, hi, true);
                        int dd = d;
                        float pk = 0;
                        for (int o = -24; o <= 24; o++) {
                            int idx = (d + o) & mask;
                            if (env[idx] > pk) { pk = env[idx]; dd = idx; }
                        }
                        float[] out = new float[P];
                        float pinv = pk > 0 ? 1f / pk : 0f;
                        for (int k = 0; k < P; k++) out[k] = env[(dd + k) & mask] * pinv;
                        fr.bands[b] = out;
                    }
                }
                post(fr);
            }
        } catch (Throwable e) {
            final String msg = e.getMessage() != null ? e.getMessage() : e.toString();
            final int g = myGen;
            main.post(() -> { if (listener != null && g == gen) listener.onEngineError(msg); });
        } finally {
            if (tr != null) {
                try { tr.stop(); } catch (Throwable ignored) { }
                tr.release();
            }
            if (rec != null) {
                try { rec.stop(); } catch (Throwable ignored) { }
                rec.release();
            }
            if (myGen == gen) running = false;
        }
    }

    /**
     * Builds the analytic signal of Y restricted to bins [lo, hi] and writes its
     * magnitude (or squared magnitude when energy=true) into out.
     */
    private static void analyticEnvelope(FFT fft, float[] yr, float[] yi, float[] re, float[] im,
                                         float[] out, int lo, int hi, boolean energy) {
        int P = yr.length;
        for (int i = 0; i < P; i++) { re[i] = 0f; im[i] = 0f; }
        for (int i = lo; i <= hi; i++) { re[i] = 2f * yr[i]; im[i] = 2f * yi[i]; }
        fft.transform(re, im, true);
        for (int i = 0; i < P; i++) {
            float e = re[i] * re[i] + im[i] * im[i];
            out[i] = energy ? e : (float) Math.sqrt(e);
        }
    }

    private void post(final Frame f) {
        main.post(() -> {
            if (listener != null && f.gen == gen) listener.onFrame(f);
        });
    }
}
