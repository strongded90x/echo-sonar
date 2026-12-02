package app.echosonar;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.MediaStore;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity implements SonarEngine.Listener {
    private static final int P_SONAR = 4096;
    private static final int CAPTURE_FRAMES = 9;
    private static final int M_IDLE = 0, M_SONAR = 1, M_LEARN = 2, M_IDENT = 3, M_PORTRAIT = 4;

    private SonarEngine engine;
    private RoomStore store;
    private final Handler h = new Handler(Looper.getMainLooper());
    private float density;

    private int mode = M_IDLE;
    private boolean ultra, vibro;
    private float[] fpAcc;
    private int fpCount;
    private String learnName;
    private float[] lastFp;
    private String lastFpLabel;
    private Runnable pendingAfterPerm;

    private AudioManager am;
    private int savedVol = -1;
    private Vibrator vibrator;
    private boolean vibLoop;

    // views
    private FrameLayout content;
    private View[] pages;
    private TextView[] tabs;
    private SonarView sonarView;
    private TextView btnStart, chipUltra, chipVibro;
    private FingerprintView fpView;
    private TextView roomStatus, roomResult, roomDetails;
    private LinearLayout roomList;
    private TextView btnWhere, btnLearn;
    private PortraitView portraitView;
    private TextView portraitStatus, btnListen;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        density = getResources().getDisplayMetrics().density;
        engine = new SonarEngine(this);
        engine.setListener(this);
        store = new RoomStore(this);
        am = (AudioManager) getSystemService(AUDIO_SERVICE);
        VibratorManager vm = getSystemService(VibratorManager.class);
        vibrator = vm != null ? vm.getDefaultVibrator() : getSystemService(Vibrator.class);

        getWindow().getDecorView().setBackgroundColor(Palette.BG);
        setContentView(buildUi());
        selectTab(0);
    }

    // ------------------------------------------------------------------ UI

    private int dp(float v) { return Math.round(v * density); }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Palette.BG);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(i.left, i.top, i.right, i.bottom);
            return WindowInsets.CONSUMED;
        });

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(18), dp(10), dp(18), dp(4));
        TextView title = new TextView(this);
        title.setText("ЭХО");
        title.setTextColor(Palette.TEXT);
        title.setTextSize(20);
        title.setLetterSpacing(0.35f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        header.addView(title);
        TextView tag = new TextView(this);
        tag.setText("  видеть ушами");
        tag.setTextColor(Palette.DIM);
        tag.setTextSize(13);
        header.addView(tag, new LinearLayout.LayoutParams(0, -2, 1));
        TextView help = new TextView(this);
        help.setText("?");
        help.setTextColor(Palette.ACCENT);
        help.setTextSize(18);
        help.setGravity(Gravity.CENTER);
        help.setBackground(pill(0, 0x553CFFB4, dp(18)));
        help.setOnClickListener(v -> showHelp());
        header.addView(help, new LinearLayout.LayoutParams(dp(36), dp(36)));
        root.addView(header);

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        pages = new View[]{buildSonarPage(), buildRoomsPage(), buildPortraitPage()};
        for (View p : pages) content.addView(p, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setPadding(dp(10), dp(6), dp(10), dp(8));
        nav.setBackgroundColor(Palette.PANEL);
        String[] names = {"◉  Сонар", "⌂  Комнаты", "✦  Портрет"};
        tabs = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            TextView t = new TextView(this);
            t.setText(names[i]);
            t.setTextSize(14);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(12), 0, dp(12));
            final int idx = i;
            t.setOnClickListener(v -> selectTab(idx));
            tabs[i] = t;
            nav.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        root.addView(nav);
        return root;
    }

    private View buildSonarPage() {
        FrameLayout f = new FrameLayout(this);
        sonarView = new SonarView(this);
        f.addView(sonarView, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(18), 0, dp(18), dp(18));
        btnStart = button("▶  Старт", true);
        btnStart.setOnClickListener(v -> toggleSonar());
        bar.addView(btnStart, new LinearLayout.LayoutParams(0, dp(56), 1.3f));
        chipUltra = chip("Ультразвук");
        chipUltra.setOnClickListener(v -> {
            ultra = !ultra;
            styleChip(chipUltra, ultra);
            if (mode == M_SONAR) startSonar();
            if (ultra) toast("Тихий режим 17–21 кГц. Работает не на всех телефонах");
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(56), 1f);
        lp.leftMargin = dp(10);
        bar.addView(chipUltra, lp);
        chipVibro = chip("Вибро");
        chipVibro.setOnClickListener(v -> {
            vibro = !vibro;
            styleChip(chipVibro, vibro);
            if (vibro) {
                toast("Режим летучей мыши: закрой глаза — вибрация чаще, когда стена ближе");
                startVibLoop();
            }
        });
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, dp(56), 0.8f);
        lp2.leftMargin = dp(10);
        bar.addView(chipVibro, lp2);
        f.addView(bar, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        return f;
    }

    private View buildRoomsPage() {
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(18), dp(8), dp(18), dp(24));
        sv.addView(col);

        col.addView(text("Акустический отпечаток", 22, Palette.TEXT, true));
        TextView d = text("Стены, мебель, потолок и ковры по-разному отражают звук. "
                + "«Эхо» щёлкает и слушает хвост реверберации в четырёх диапазонах частот — "
                + "и учится узнавать комнату вслепую, только по звуку.", 14, Palette.DIM, false);
        d.setPadding(0, dp(6), 0, dp(14));
        d.setLineSpacing(0, 1.15f);
        col.addView(d);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(12));
        card.setBackground(pill(Palette.PANEL, 0, dp(16)));
        fpView = new FingerprintView(this);
        card.addView(fpView, new LinearLayout.LayoutParams(-1, dp(104)));
        roomStatus = text("Положи телефон на ровное место или держи неподвижно.", 13, Palette.DIM, false);
        roomStatus.setPadding(0, dp(10), 0, 0);
        card.addView(roomStatus);
        col.addView(card);

        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(14), 0, dp(6));
        btnWhere = button("Где я?", true);
        btnWhere.setOnClickListener(v -> {
            if (store.rooms.isEmpty()) {
                toast("Сначала научи меня хотя бы одной комнате");
                return;
            }
            startCapture(M_IDENT, null);
        });
        row.addView(btnWhere, new LinearLayout.LayoutParams(0, dp(52), 1));
        btnLearn = button("+ Запомнить", false);
        btnLearn.setOnClickListener(v -> askRoomName(null));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1);
        lp.leftMargin = dp(10);
        row.addView(btnLearn, lp);
        col.addView(row);

        roomResult = text("", 30, Palette.ACCENT, true);
        roomResult.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        roomResult.setPadding(0, dp(10), 0, 0);
        col.addView(roomResult);
        roomDetails = text("", 13, Palette.DIM, false);
        roomDetails.setLineSpacing(0, 1.2f);
        col.addView(roomDetails);

        TextView hdr = text("МОИ КОМНАТЫ", 12, Palette.DIM, true);
        hdr.setLetterSpacing(0.2f);
        hdr.setPadding(0, dp(22), 0, dp(8));
        col.addView(hdr);
        roomList = new LinearLayout(this);
        roomList.setOrientation(LinearLayout.VERTICAL);
        col.addView(roomList);

        TextView tip = text("Совет: запомни каждую комнату 2–3 раза из разных точек — точность вырастет. "
                + "Нажми на комнату, чтобы дообучить, удерживай — чтобы удалить.", 12, Palette.DIM, false);
        tip.setPadding(0, dp(14), 0, 0);
        tip.setLineSpacing(0, 1.15f);
        col.addView(tip);
        refreshRoomList();
        return sv;
    }

    private View buildPortraitPage() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(18), dp(8), dp(18), dp(18));
        portraitView = new PortraitView(this);
        col.addView(portraitView, new LinearLayout.LayoutParams(-1, 0, 1));
        portraitStatus = text("Портрет рисуется из отпечатка эха: форма — из реверберации, цвета — из частот.", 13, Palette.DIM, false);
        portraitStatus.setGravity(Gravity.CENTER);
        portraitStatus.setPadding(0, dp(10), 0, dp(10));
        col.addView(portraitStatus);
        LinearLayout row = new LinearLayout(this);
        btnListen = button("Слушать комнату", true);
        btnListen.setOnClickListener(v -> startCapture(M_PORTRAIT, null));
        row.addView(btnListen, new LinearLayout.LayoutParams(0, dp(52), 1.4f));
        TextView save = button("Сохранить", false);
        save.setOnClickListener(v -> saveOrShare(false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1);
        lp.leftMargin = dp(8);
        row.addView(save, lp);
        TextView share = button("↗", false);
        share.setOnClickListener(v -> saveOrShare(true));
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(dp(52), dp(52));
        lp2.leftMargin = dp(8);
        row.addView(share, lp2);
        col.addView(row);
        return col;
    }

    private void selectTab(int idx) {
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
            tabs[i].setTextColor(i == idx ? Palette.BG : Palette.DIM);
            tabs[i].setBackground(i == idx ? pill(Palette.ACCENT, 0, dp(22)) : null);
        }
        if (idx != 0 && mode == M_SONAR) stopAll();
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private GradientDrawable pill(int fill, int stroke, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(radius);
        g.setColor(fill);
        if (stroke != 0) g.setStroke(dp(1.2f), stroke);
        return g;
    }

    private TextView button(String s, boolean primary) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(15);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setTextColor(primary ? Palette.BG : Palette.TEXT);
        GradientDrawable g = primary ? pill(Palette.ACCENT, 0, dp(26)) : pill(0x00000000, 0x663CFFB4, dp(26));
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), g, null));
        return t;
    }

    private TextView chip(String s) {
        TextView t = button(s, false);
        t.setTextSize(13);
        styleChip(t, false);
        return t;
    }

    private void styleChip(TextView t, boolean on) {
        GradientDrawable g = on ? pill(0x333CFFB4, Palette.ACCENT, dp(26)) : pill(Palette.PANEL, 0x333CFFB4, dp(26));
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), g, null));
        t.setTextColor(on ? Palette.ACCENT : Palette.DIM);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private void showHelp() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Как это работает")
                .setMessage("Динамик телефона 12 раз в секунду издаёт короткий «чирп» — свист, "
                        + "скользящий от 2 до 16 кГц. Микрофон слушает, что вернулось.\n\n"
                        + "Согласованный фильтр сжимает каждый чирп в острый пик, и по задержке "
                        + "эха считается расстояние: 1 мм — это ~6 мкс пути звука туда и обратно.\n\n"
                        + "• Сонар — дальномер и эхограмма, как у рыбопоисковика. Направь низ телефона "
                        + "(там динамик и микрофон) на стену в 0,3–3 м.\n"
                        + "• Ультразвук — то же самое почти неслышно (17–21 кГц).\n"
                        + "• Вибро — «зрение летучей мыши»: чем ближе препятствие, тем чаще пульс.\n"
                        + "• Комнаты — телефон запоминает реверберацию помещения и узнаёт его вслепую.\n"
                        + "• Портрет — генеративная картина из акустики комнаты.\n\n"
                        + "Всё считается прямо на телефоне, звук никуда не отправляется.")
                .setPositiveButton("Понятно", null)
                .show();
    }

    // ------------------------------------------------------------------ audio control

    private void ensureMic(Runnable r) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            r.run();
        } else {
            pendingAfterPerm = r;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED && pendingAfterPerm != null) {
            pendingAfterPerm.run();
        } else {
            toast("Без микрофона летучая мышь глуха 🦇");
        }
        pendingAfterPerm = null;
    }

    private void boostVolume() {
        if (am == null || savedVol >= 0) return;
        savedVol = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int target = Math.round(max * 0.8f);
        if (savedVol < target) {
            try { am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0); } catch (Exception ignored) { }
        }
    }

    private void restoreVolume() {
        if (am == null || savedVol < 0) return;
        try { am.setStreamVolume(AudioManager.STREAM_MUSIC, savedVol, 0); } catch (Exception ignored) { }
        savedVol = -1;
    }

    private void toggleSonar() {
        if (mode == M_SONAR) stopAll();
        else ensureMic(this::startSonar);
    }

    private void startSonar() {
        if (mode != M_SONAR) stopAll();
        mode = M_SONAR;
        boostVolume();
        engine.start(P_SONAR, ultra, null);
        sonarView.setRunning(true, ultra);
        btnStart.setText("■  Стоп");
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        startVibLoop();
    }

    private void stopAll() {
        engine.stop();
        int was = mode;
        mode = M_IDLE;
        restoreVolume();
        sonarView.setRunning(false, ultra);
        btnStart.setText("▶  Старт");
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (was >= M_LEARN) {
            fpView.setProgress(-1);
            setCaptureButtons(true);
        }
    }

    private void startCapture(int m, String name) {
        ensureMic(() -> {
            stopAll();
            mode = m;
            learnName = name;
            fpAcc = new float[Fingerprint.N];
            fpCount = 0;
            boostVolume();
            engine.start(Fingerprint.PERIOD, false, Fingerprint.BAND_HZ);
            fpView.setProgress(0);
            setCaptureButtons(false);
            String msg = "Слушаю комнату… не шуми 3 секунды";
            roomStatus.setText(msg);
            roomStatus.setTextColor(Palette.ACCENT);
            portraitStatus.setText(msg);
            if (m == M_IDENT) { roomResult.setText(""); roomDetails.setText(""); }
        });
    }

    private void setCaptureButtons(boolean enabled) {
        float a = enabled ? 1f : 0.4f;
        for (View v : new View[]{btnWhere, btnLearn, btnListen}) {
            v.setEnabled(enabled);
            v.setAlpha(a);
        }
    }

    @Override
    public void onFrame(SonarEngine.Frame f) {
        if (mode == M_SONAR) {
            sonarView.onFrame(f);
            return;
        }
        if (mode < M_LEARN || f.bands == null) return;
        Fingerprint.accumulate(fpAcc, f.bands);
        fpCount++;
        float[] cur = Fingerprint.finish(fpAcc, fpCount);
        fpView.setData(cur);
        fpView.setProgress(fpCount / (float) CAPTURE_FRAMES);
        if (f.snrDb < 12) {
            roomStatus.setText("Слабый сигнал — прибавь громкость");
            roomStatus.setTextColor(Palette.AMBER);
        }
        if (fpCount >= CAPTURE_FRAMES) finishCapture(cur);
    }

    private void finishCapture(float[] fp) {
        int m = mode;
        stopAll();
        lastFp = fp;
        roomStatus.setTextColor(Palette.DIM);
        if (m == M_LEARN) {
            store.add(learnName, fp);
            RoomStore.Room r = store.find(learnName);
            int n = r != null ? r.samples.size() : 1;
            roomStatus.setText("Запомнил «" + learnName + "» (образцов: " + n + ")");
            lastFpLabel = learnName;
            refreshRoomList();
        } else if (m == M_IDENT) {
            List<RoomStore.Match> ms = store.classify(fp);
            if (ms.isEmpty()) return;
            RoomStore.Match best = ms.get(0);
            int pct;
            if (ms.size() >= 2) pct = Math.round(50 + 50 * (1 - best.dist / Math.max(1e-3f, ms.get(1).dist)));
            else pct = Math.round(100 * (float) Math.exp(-best.dist / 8f));
            if (best.dist > 6f) roomResult.setText("Незнакомое место?");
            else roomResult.setText(best.name + "  " + pct + "%");
            StringBuilder sb = new StringBuilder();
            for (RoomStore.Match x : ms) {
                sb.append(String.format(new Locale("ru"), "%s — отличие %.1f дБ%n", x.name, x.dist));
            }
            roomDetails.setText(sb.toString().trim());
            roomStatus.setText("Готово. Чем меньше отличие, тем увереннее");
            lastFpLabel = best.name;
        } else {
            roomStatus.setText("Отпечаток снят");
            lastFpLabel = null;
        }
        portraitView.setData(fp, lastFpLabel);
        portraitStatus.setText(m == M_PORTRAIT
                ? "Готово! Каждое место даёт свой узор — попробуй ванную и балкон."
                : "Портрет «" + (lastFpLabel == null ? "комнаты" : lastFpLabel) + "» готов во вкладке.");
        if (m == M_PORTRAIT) vibrateOnce(40, 180);
    }

    @Override
    public void onEngineError(String msg) {
        stopAll();
        toast("Ошибка звука: " + msg);
    }

    // ------------------------------------------------------------------ rooms

    private void askRoomName(String preset) {
        final EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        et.setHint("Кухня, спальня, ванная…");
        if (preset != null) et.setText(preset);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(et);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Где ты сейчас?")
                .setView(wrap)
                .setPositiveButton("Слушать", (d, w) -> {
                    String n = et.getText().toString().trim();
                    if (n.isEmpty()) n = "Комната " + (store.rooms.size() + 1);
                    startCapture(M_LEARN, n);
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void refreshRoomList() {
        roomList.removeAllViews();
        if (store.rooms.isEmpty()) {
            roomList.addView(text("Пока пусто. Нажми «+ Запомнить», находясь в комнате.", 14, Palette.DIM, false));
            return;
        }
        for (final RoomStore.Room r : store.rooms) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(12), dp(14), dp(12));
            row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x30FFFFFF), pill(Palette.PANEL, 0, dp(14)), null));
            TextView n = text(r.name, 16, Palette.TEXT, false);
            row.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
            int c = r.samples.size();
            row.addView(text(c + " " + plural(c, "образец", "образца", "образцов") + "  ＋", 13, Palette.DIM, false));
            row.setOnClickListener(v -> startCapture(M_LEARN, r.name));
            row.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Забыть «" + r.name + "»?")
                        .setPositiveButton("Удалить", (d, w) -> { store.remove(r); refreshRoomList(); })
                        .setNegativeButton("Отмена", null)
                        .show();
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(8);
            roomList.addView(row, lp);
        }
    }

    private static String plural(int n, String one, String few, String many) {
        int m10 = n % 10, m100 = n % 100;
        if (m10 == 1 && m100 != 11) return one;
        if (m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14)) return few;
        return many;
    }

    // ------------------------------------------------------------------ portrait export

    private void saveOrShare(boolean share) {
        if (!portraitView.hasData()) {
            toast("Сначала послушай комнату");
            return;
        }
        Bitmap bmp = portraitView.exportBitmap(2048);
        try {
            ContentValues cv = new ContentValues();
            String name = "echo_" + System.currentTimeMillis() + ".png";
            cv.put(MediaStore.Images.Media.DISPLAY_NAME, name);
            cv.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
            cv.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Echo");
            cv.put(MediaStore.Images.Media.IS_PENDING, 1);
            Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) throw new IllegalStateException("MediaStore");
            try (OutputStream os = getContentResolver().openOutputStream(uri)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
            }
            cv.clear();
            cv.put(MediaStore.Images.Media.IS_PENDING, 0);
            getContentResolver().update(uri, cv, null, null);
            if (share) {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("image/png");
                i.putExtra(Intent.EXTRA_STREAM, uri);
                i.putExtra(Intent.EXTRA_TEXT, "Так звучит моя комната — акустический портрет из приложения «Эхо»");
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(i, "Поделиться портретом"));
            } else {
                toast("Сохранено в Галерею → Pictures/Echo");
            }
        } catch (Exception e) {
            toast("Не удалось сохранить: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ haptics

    private void vibrateOnce(long ms, int amp) {
        if (vibrator == null || !vibrator.hasVibrator()) return;
        vibrator.vibrate(VibrationEffect.createOneShot(ms, Math.max(1, Math.min(255, amp))));
    }

    private final Runnable vibTick = new Runnable() {
        @Override
        public void run() {
            if (!vibro || mode != M_SONAR) { vibLoop = false; return; }
            float d = sonarView.getDistance();
            long next = 300;
            if (d > 0 && d < 3f) {
                vibrateOnce(22, Math.round(60 + 195 * (1 - d / 3f)));
                next = Math.round(60 + d * 320);
            }
            h.postDelayed(this, next);
        }
    };

    private void startVibLoop() {
        if (!vibro || mode != M_SONAR || vibLoop) return;
        vibLoop = true;
        h.post(vibTick);
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onPause() {
        super.onPause();
        if (mode != M_IDLE) stopAll();
    }

    @Override
    protected void onDestroy() {
        engine.stop();
        restoreVolume();
        super.onDestroy();
    }
}
