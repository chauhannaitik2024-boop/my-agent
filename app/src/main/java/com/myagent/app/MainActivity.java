package com.myagent.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.InputType;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.Chronometer;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    static final String DEFAULT_MODEL = "gemini-3.5-flash-lite";
    static final String DEFAULT_NAME = "Richa";
    private static final int MIC = 3, PHOTO = 4;
    private static final int WHITE = 0xFFEAF6FF, DIM = 0xFF8FB4C4;

    private SharedPreferences prefs;
    private TextView link, transcript, title, status, speaker, muteIcon;
    private OrbView orb;
    private WaveView wave;
    private View pocket;
    private SpeechRecognizer recognizer;
    private Voice voice;
    private Agent agent;
    private Uri photo;
    private final TextView[] tabs = new TextView[4];
    private View[] pages;
    private int current, failures;
    /** When the current stretch of silence began. */
    private long quietSince;
    /** How long hands-free mode waits in silence before switching the mic off. */
    private static final long QUIET_LIMIT = 2 * 60 * 1000;
    private LinearLayout messages;
    private ScrollView chatScroll;
    private boolean busy, visible, woken;
    /** True while hands-free conversation is on. */
    private boolean conversation;
    /** True after Minimize: the conversation carries on behind other apps. */
    private boolean background;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("agent", MODE_PRIVATE);
        // The old default name becomes the new one, once.
        if (!prefs.getBoolean("richa", false)) {
            if ("Nova".equals(prefs.getString("name", null))) prefs.edit().remove("name").apply();
            prefs.edit().putBoolean("richa", true).apply();
        }
        if (saved != null && saved.getString("photo") != null) photo = Uri.parse(saved.getString("photo"));
        voice = new Voice(this, new Voice.Listener() {
            @Override public void started() { state(OrbView.SPEAKING, "Speaking"); }
            @Override public void finished() { next(); }
        });
        agent = new Agent(this, text -> runOnUiThread(() -> {
            add(name() + ": " + text);
            if (prefs.getBoolean("sound", true)) voice.speak(text);
        }));
        buildScreen();

        ArrayList<String> wanted = new ArrayList<>();
        for (String p : new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.RECORD_AUDIO,
                "android.permission.POST_NOTIFICATIONS"}) {
            if (p.endsWith("NOTIFICATIONS") && Build.VERSION.SDK_INT < 33) continue;
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) wanted.add(p);
        }
        if (!wanted.isEmpty()) requestPermissions(wanted.toArray(new String[0]), MIC);
        woken = getIntent().getBooleanExtra("wake", false);
        getIntent().removeExtra("wake");
    }

    private void buildScreen() {
        getWindow().setStatusBarColor(0xFF0A2630);
        getWindow().setNavigationBarColor(0xFF020A0E);
        LinearLayout root = column();
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF0A2630, 0xFF06171F, 0xFF020A0E}));
        root.setPadding(dp(20), dp(12), dp(20), dp(12));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        link = text(12, 0xFFFF9BC8);
        link.setTypeface(Typeface.MONOSPACE);
        link.setLetterSpacing(0.25f);
        top.addView(link, new LinearLayout.LayoutParams(0, -2, 1));
        Chronometer clock = new Chronometer(this);
        clock.setBase(SystemClock.elapsedRealtime());
        clock.setTextColor(WHITE);
        clock.setTypeface(Typeface.MONOSPACE);
        clock.start();
        top.addView(clock);
        root.addView(top);

        transcript = pill("", () -> show(1));
        transcript.setSingleLine();
        transcript.setEllipsize(TextUtils.TruncateAt.END);
        root.addView(transcript, spaced(-1, 10));

        orb = new OrbView(this);
        orb.setTheme(prefs.getInt("character", 0));
        orb.setContentDescription("Baat shuru ya band karo");
        orb.setOnClickListener(v -> toggle());
        root.addView(orb, new LinearLayout.LayoutParams(-1, 0, 1));

        title = text(34, WHITE);
        title.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        title.setLetterSpacing(0.15f);
        title.setGravity(Gravity.CENTER);
        title.setShadowLayer(dp(14), 0, 0, 0xFF22C8FF);
        root.addView(title);
        status = text(14, DIM);
        status.setGravity(Gravity.CENTER);
        root.addView(status);
        wave = new WaveView(this);
        root.addView(wave, spaced(dp(220), 6));
        ((LinearLayout.LayoutParams) wave.getLayoutParams()).height = dp(28);

        speaker = pill("", this::toggleSound);
        root.addView(speaker, spaced(-2, 6));
        TextView hint = text(12, 0xFFD9A6C0);
        hint.setGravity(Gravity.CENTER);
        hint.setText("Minimize dabao aur doosri apps chalate hue baat karo.");
        root.addView(hint, spaced(-1, 10));

        LinearLayout bar = new LinearLayout(this);
        muteIcon = round(bar, "\uD83C\uDFA4", "Mute", 0x331FB8D6, this::toggle);
        round(bar, "\uD83D\uDCF7", "Camera", 0x331FB8D6, this::takePhoto);
        round(bar, "\u25A3", "Minimize", 0x331FB8D6, this::minimize);
        round(bar, "\uD83D\uDD12", "Pocket", 0x331FB8D6, () -> pocketMode(true));
        round(bar, "\u2715", "End", 0xFFE5446D, this::end);
        root.addView(bar, spaced(-1, 14));

        pages = new View[]{root, chatPage(), skillsPage(), column()};
        FrameLayout body = new FrameLayout(this);
        for (View page : pages) body.addView(page);

        LinearLayout shell = column();
        shell.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF0A2630, 0xFF06171F, 0xFF020A0E}));
        shell.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout nav = new LinearLayout(this);
        nav.setBackgroundColor(0xFF03131A);
        nav.setPadding(0, dp(6), 0, dp(6));
        String[] names = {"\uD83C\uDFE0\nHome", "\uD83D\uDCAC\nChat", "\u2728\nSkills", "\u2699\nSettings"};
        for (int i = 0; i < names.length; i++) {
            int page = i;
            TextView t = text(12, WHITE);
            t.setText(names[i]);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(6), 0, dp(6));
            t.setOnClickListener(v -> show(page));
            tabs[i] = t;
            nav.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        shell.addView(nav);

        FrameLayout screen = new FrameLayout(this);
        screen.addView(shell);
        pocket = pocketCover();
        screen.addView(pocket);
        screen.addView(splash());
        setContentView(screen);

        showSound();
        show(0);
        state(OrbView.IDLE, "Mujhe tap karo aur bolo");
        add(name() + ": Hii! Main " + name() + " hoon. Batao, kya karun?");
    }

    private void show(int page) {
        current = page;
        if (page == 3) fillSettings((LinearLayout) pages[3]);
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(i == page ? View.VISIBLE : View.GONE);
            tabs[i].setAlpha(i == page ? 1f : 0.45f);
            tabs[i].setBackground(i == page ? shape(0x3322C8FF, 18) : null);
        }
        if (page == 1) chatScroll.post(() -> chatScroll.fullScroll(ScrollView.FOCUS_DOWN));
    }

    @Override public void onBackPressed() {
        if (pocket.getVisibility() == View.VISIBLE) return;
        if (current != 0) show(0);
        else super.onBackPressed();
    }

    private View splash() {
        LinearLayout cover = column();
        cover.setGravity(Gravity.CENTER);
        cover.setBackgroundColor(0xFF04141C);
        OrbView face = new OrbView(this);
        cover.addView(face, new LinearLayout.LayoutParams(dp(260), dp(260)));
        TextView hello = text(30, WHITE);
        hello.setText(name().toUpperCase(Locale.ROOT));
        hello.setLetterSpacing(0.4f);
        hello.setGravity(Gravity.CENTER);
        cover.addView(hello);
        cover.animate().alpha(0f).setStartDelay(1100).setDuration(400)
                .withEndAction(() -> cover.setVisibility(View.GONE));
        return cover;
    }

    private TextView heading(String label) {
        TextView t = text(24, WHITE);
        t.setText(label);
        t.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        t.setPadding(0, dp(8), 0, dp(10));
        return t;
    }

    private View chatPage() {
        LinearLayout page = column();
        page.setPadding(dp(16), dp(12), dp(16), dp(8));
        page.addView(heading("Chat"));
        messages = column();
        chatScroll = new ScrollView(this);
        chatScroll.addView(messages);
        page.addView(chatScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        EditText box = new EditText(this);
        box.setHint("Message likho...");
        box.setTextColor(WHITE);
        box.setHintTextColor(DIM);
        box.setBackground(shape(0x22FFFFFF, 24));
        box.setPadding(dp(18), dp(12), dp(18), dp(12));
        bar.addView(box, new LinearLayout.LayoutParams(0, -2, 1));
        TextView send = pill("\u27A4", () -> {
            command(box.getText().toString());
            box.setText("");
        });
        bar.addView(send);
        page.addView(bar);
        return page;
    }

    /** A short note of what she can do; tapping a row tries it. */
    private View skillsPage() {
        LinearLayout list = column();
        list.setPadding(dp(16), dp(12), dp(16), dp(16));
        list.addView(heading("Main kya kar sakti hoon"));
        String[][] skills = {
                {"\uD83C\uDFB5", "Gaana chalao", "Arijit Singh ke gaane chalao"},
                {"\u25B6", "YouTube par dhundo", "YouTube par cricket highlights dikhao"},
                {"\u23EF", "Play / pause", "music play pause karo"},
                {"\uD83D\uDD26", "Torch", "torch on karo"},
                {"\u23F1", "Timer", "5 minute ka timer lagao"},
                {"\u23F0", "Alarm", "subah 7 baje ka alarm lagao"},
                {"\uD83C\uDF26", "Mausam", "aaj ka mausam batao"},
                {"\uD83D\uDCF0", "News", "aaj ki badi khabrein batao"},
                {"\uD83D\uDD0B", "Battery", "battery kitni hai"},
                {"\uD83D\uDCF7", "Camera", "camera kholo"},
                {"\uD83D\uDCF6", "Wi-Fi settings", "wifi settings kholo"}};
        for (String[] skill : skills) {
            list.addView(card(skill[0] + "  " + skill[1], "\u201C" + skill[2] + "\u201D", () -> {
                show(0);
                command(skill[2]);
            }));
        }
        list.addView(card("\uD83C\uDF0D  Meri Duniya", "Aaj ki teen cheezein", () -> {
            show(0);
            work(agent::myWorld);
        }));
        list.addView(card("\uD83D\uDCDE  Call / WhatsApp / SMS", "Bolo: \u201CMummy ko call lagao\u201D", () -> show(0)));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        return scroll;
    }

    private View card(String title, String detail, Runnable action) {
        LinearLayout c = column();
        c.setBackground(shape(0x1A22C8FF, 18));
        c.setPadding(dp(16), dp(12), dp(16), dp(12));
        TextView head = text(16, WHITE);
        head.setText(title);
        c.addView(head);
        TextView small = text(12, DIM);
        small.setText(detail);
        c.addView(small);
        c.setOnClickListener(v -> action.run());
        c.setLayoutParams(spaced(-1, 8));
        return c;
    }

    // ---- small view helpers ----

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView text(int size, int color) {
        TextView t = new TextView(this);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private LinearLayout.LayoutParams spaced(int width, int topMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, -2);
        lp.topMargin = dp(topMargin);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        return lp;
    }

    private GradientDrawable shape(int fill, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radius));
        d.setStroke(dp(1), 0x66BFEFFF);
        return d;
    }

    private TextView pill(String label, Runnable action) {
        TextView t = text(14, WHITE);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        t.setBackground(shape(0x22FFFFFF, 24));
        t.setPadding(dp(18), dp(9), dp(18), dp(9));
        t.setOnClickListener(v -> action.run());
        return t;
    }

    /** A round call-style button with a caption underneath. */
    private TextView round(LinearLayout bar, String icon, String label, int fill, Runnable action) {
        LinearLayout cell = column();
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView button = text(22, WHITE);
        button.setText(icon);
        button.setGravity(Gravity.CENTER);
        button.setContentDescription(label);
        button.setBackground(shape(fill, 30));
        button.setOnClickListener(v -> action.run());
        cell.addView(button, new LinearLayout.LayoutParams(dp(56), dp(56)));
        TextView caption = text(11, DIM);
        caption.setText(label);
        caption.setGravity(Gravity.CENTER);
        cell.addView(caption);
        bar.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        return button;
    }

    private View pocketCover() {
        TextView cover = text(14, 0xFF3A5560);
        cover.setText("\uD83D\uDD12\n\nPocket mode\nHatane ke liye do baar tap karo");
        cover.setGravity(Gravity.CENTER);
        cover.setBackgroundColor(Color.BLACK);
        cover.setVisibility(View.GONE);
        GestureDetector taps = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDoubleTap(MotionEvent e) {
                pocketMode(false);
                return true;
            }
        });
        cover.setOnTouchListener((v, e) -> {
            taps.onTouchEvent(e);
            return true;
        });
        return cover;
    }

    // ---- state ----

    private String name() { return prefs.getString("name", DEFAULT_NAME); }

    private void state(int orbState, String label) {
        orb.setState(orbState);
        wave.set(OrbView.THEMES[prefs.getInt("character", 0)],
                orbState == OrbView.LISTENING || orbState == OrbView.SPEAKING);
        title.setText(name().toUpperCase(Locale.ROOT));
        status.setText("\u25CF " + label);
        muteIcon.setAlpha(conversation ? 1f : 0.55f);
        link.setText(WakeService.running() ? "\u25CF WAKE ON" : "\u25CB PHONE LINK");
        if (conversation) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void idle() { state(OrbView.IDLE, "Mujhe tap karo aur bolo"); }

    private void add(String line) {
        transcript.setText("\uD83D\uDCAC " + line + "  \u25BE");
        boolean mine = line.startsWith("Aap:");
        String said = line.substring(line.indexOf(':') + 1).trim();
        TextView bubble = text(15, WHITE);
        bubble.setText(said.isEmpty() ? line : said);
        bubble.setTextIsSelectable(true);
        bubble.setBackground(shape(mine ? 0x88344CC8 : 0x99101A38, 20));
        bubble.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = mine ? Gravity.END : Gravity.START;
        lp.setMargins(mine ? dp(48) : 0, dp(4), mine ? 0 : dp(48), dp(4));
        messages.addView(bubble, lp);
        if (messages.getChildCount() > 60) messages.removeViewAt(0);
        chatScroll.post(() -> chatScroll.fullScroll(ScrollView.FOCUS_DOWN));
    }

    private void showSound() {
        speaker.setText(prefs.getBoolean("sound", true) ? "\uD83D\uDD0A Speaker" : "\uD83D\uDD07 Chup");
    }

    private void toggleSound() {
        boolean on = !prefs.getBoolean("sound", true);
        prefs.edit().putBoolean("sound", on).apply();
        if (!on) { voice.stop(); next(); }
        showSound();
    }

    private void toggle() {
        if (busy) { agent.stop(); conversation = false; return; }
        conversation = !conversation;
        voice.stop();
        quietSince = SystemClock.elapsedRealtime();
        failures = 0;
        if (conversation) listen();
        else stopListening("Mute");
    }

    /** After a reply: listen again if the conversation is still on. */
    private void next() {
        if (busy || voice.speaking()) return;
        if (conversation && (visible || background)) {
            quietSince = SystemClock.elapsedRealtime();
            listen();
        } else {
            idle();
        }
    }

    private void end() {
        conversation = false;
        background = false;
        agent.stop();
        voice.stop();
        stopListening("Band");
        finish();
    }

    private void minimize() {
        if (!WakeService.running()) {
            add("Minimize ke liye pehle Settings mein Hi " + name() + " on karo.");
            return;
        }
        background = true;
        conversation = true;
        voice.stop();
        quietSince = SystemClock.elapsedRealtime();
        if (!busy) listen();
        moveTaskToBack(true);
    }

    private void pocketMode(boolean on) {
        pocket.setVisibility(on ? View.VISIBLE : View.GONE);
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = on ? 0.01f : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(lp);
        if (on && !conversation && !busy) toggle();
    }

    // ---- talking ----

    private boolean needsKey() {
        if (!prefs.getString("key", "").isEmpty()) return false;
        conversation = false;
        showSettings();
        return true;
    }

    /** Runs one request to the assistant on a background thread. */
    private void work(Runnable job) {
        if (busy || needsKey()) return;
        busy = true;
        stopListening("Thinking");
        orb.setState(OrbView.THINKING);
        new Thread(() -> {
            job.run();
            runOnUiThread(() -> { busy = false; next(); });
        }).start();
    }

    private void command(String heard) {
        String command = heard.trim();
        if (command.isEmpty() || busy || needsKey()) return;
        add("Aap: " + command);
        work(() -> agent.run(command));
    }

    private void typeCommand() {
        EditText box = new EditText(this);
        box.setHint("Kuch bhi likho...");
        new AlertDialog.Builder(this).setView(box)
                .setPositiveButton("Bhejo", (d, w) -> command(box.getText().toString()))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void listen() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            conversation = false;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            conversation = false;
            state(OrbView.IDLE, "Speech recognition nahi mila");
            return;
        }
        if (recognizer != null) recognizer.destroy();
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onResults(Bundle results) {
                ArrayList<String> words = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (words == null || words.isEmpty()) { onError(SpeechRecognizer.ERROR_NO_MATCH); return; }
                String heard = words.get(0).trim();
                failures = 0;
                if (isGoodbye(heard)) {
                    finishTalk("Theek hai, bye!");
                } else {
                    command(heard);
                }
            }
            // Silence is not the end: keep listening until goodbye or a long quiet spell.
            @Override public void onError(int error) {
                boolean silence = error == SpeechRecognizer.ERROR_NO_MATCH
                        || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
                if (!silence) failures++;
                boolean retry = error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
                        && failures < 5
                        && SystemClock.elapsedRealtime() - quietSince < QUIET_LIMIT;
                if (retry && conversation) {
                    orb.postDelayed(() -> {
                        if (conversation && !busy && !voice.speaking() && (visible || background)) listen();
                    }, silence ? 250 : 900);
                    return;
                }
                finishTalk(null);
            }
            @Override public void onRmsChanged(float rms) {
                orb.setLevel(rms);
                wave.setLevel(rms);
            }
            @Override public void onReadyForSpeech(Bundle params) {}
            @Override public void onBeginningOfSpeech() {}
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {}
            @Override public void onPartialResults(Bundle partial) {}
            @Override public void onEvent(int type, Bundle params) {}
        });
        recognizer.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                // Give a pause in the middle of a sentence more time (some phones ignore this).
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L));
        state(OrbView.LISTENING, "Listening");
    }

    private boolean isGoodbye(String heard) {
        String h = heard.toLowerCase(Locale.ROOT).replaceAll("[.!?।]", "").trim();
        for (String word : new String[]{"bye", "bye bye", "stop", "bas", "bas karo", "band karo",
                "बाय", "बाय बाय", "बस", "बस करो", "बंद करो", "रुको", "स्टॉप"}) {
            if (h.equals(word) || h.equals(word + " " + name().toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    private void finishTalk(String farewell) {
        conversation = false;
        failures = 0;
        stopListening("Mujhe tap karo aur bolo");
        if (farewell != null) {
            add(name() + ": " + farewell);
            if (prefs.getBoolean("sound", true)) voice.speak(farewell);
        }
        if (background) {
            background = false;
            WakeService.setPaused(false);
        }
    }

    private void stopListening(String label) {
        if (recognizer != null) { recognizer.destroy(); recognizer = null; }
        state(OrbView.IDLE, label);
    }

    // ---- camera: show the assistant something ----

    private void takePhoto() {
        if (busy || needsKey()) return;
        Intent camera = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        photo = null;
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, "richa-" + System.currentTimeMillis() + ".jpg");
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            photo = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            camera.putExtra(MediaStore.EXTRA_OUTPUT, photo);
        }
        conversation = false;
        try {
            startActivityForResult(camera, PHOTO);
        } catch (Exception e) {
            add("Camera nahi khula.");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PHOTO) return;
        byte[] jpeg = null;
        if (result == RESULT_OK) jpeg = readPhoto(data);
        // The picture was only needed for this question.
        if (photo != null) getContentResolver().delete(photo, null, null);
        photo = null;
        if (jpeg == null) return;
        byte[] picture = jpeg;
        EditText box = new EditText(this);
        box.setHint("Is photo ke baare mein kya poochna hai?");
        new AlertDialog.Builder(this).setView(box)
                .setPositiveButton("Poocho", (d, w) -> {
                    String q = box.getText().toString().trim();
                    add("Aap: [photo] " + q);
                    work(() -> agent.look(q, picture));
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private byte[] readPhoto(Intent data) {
        try {
            Bitmap picture = null;
            if (photo != null) {
                BitmapFactory.Options size = new BitmapFactory.Options();
                size.inJustDecodeBounds = true;
                try (InputStream in = getContentResolver().openInputStream(photo)) {
                    BitmapFactory.decodeStream(in, null, size);
                }
                BitmapFactory.Options read = new BitmapFactory.Options();
                read.inSampleSize = Math.max(1, Math.max(size.outWidth, size.outHeight) / 1280);
                try (InputStream in = getContentResolver().openInputStream(photo)) {
                    picture = BitmapFactory.decodeStream(in, null, read);
                }
            } else if (data != null && data.getExtras() != null) {
                picture = (Bitmap) data.getExtras().get("data");
            }
            if (picture == null) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            picture.compress(Bitmap.CompressFormat.JPEG, 85, out);
            return out.toByteArray();
        } catch (Exception e) {
            add("Photo padh nahi paya.");
            return null;
        }
    }

    // ---- settings ----

    private void pickCharacter() {
        new AlertDialog.Builder(this)
                .setTitle("Character chuno")
                .setSingleChoiceItems(Characters.NAMES, prefs.getInt("character", 0), (d, which) -> {
                    prefs.edit().putInt("character", which).apply();
                    orb.setTheme(which);
                    d.dismiss();
                    add(Characters.NAMES[which] + " mode on.");
                    idle();
                    if (which == 3) showSettings();
                })
                .show();
    }

    private void showMemory() {
        String notes = prefs.getString("notes", "");
        new AlertDialog.Builder(this)
                .setTitle("Mujhe yaad hai")
                .setMessage(notes.isEmpty() ? "Abhi kuch nahi. Apne baare mein batao." : notes)
                .setPositiveButton("Theek hai", null)
                .setNegativeButton("Sab bhool jao", (d, w) -> prefs.edit().remove("notes").apply())
                .show();
    }

    private void showSettings() {
        if (current != 3) show(3);
    }

    private void fillSettings(LinearLayout page) {
        page.removeAllViews();
        LinearLayout box = column();
        box.setPadding(dp(16), dp(12), dp(16), dp(16));
        box.addView(heading("Settings"));
        box.addView(card((WakeService.running() ? "\u25CF" : "\u25CB") + "  Hi " + name(),
                WakeService.running() ? "On hai. Band karne ke liye tap karo" : "Aawaz se jagane ke liye tap karo",
                () -> { toggleWake(); orb.postDelayed(() -> { if (current == 3) show(3); }, 300); }));
        box.addView(card("\uD83C\uDFAD  Character", "Andaaz badlo", this::pickCharacter));
        box.addView(card("\uD83E\uDDE0  Memory", "Mujhe kya yaad hai", this::showMemory));
        if (hasScreenService()) box.addView(card("\u267F  Screen control", "Accessibility on karo",
                () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))));
        EditText key = field(box, "Gemini API key", prefs.getString("key", ""));
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText model = field(box, "Model", prefs.getString("model", DEFAULT_MODEL));
        EditText name = field(box, "Assistant ka naam", name());
        EditText style = field(box, "Personality (jaise: mazakiya)", prefs.getString("style", ""));
        EditText voiceName = field(box, "Awaaz: Leda, Aoede, Kore, Zephyr", prefs.getString("voice", "Leda"));
        CheckBox natural = new CheckBox(this);
        natural.setText("Meethi natural awaaz (Gemini, free limit kam hai)");
        natural.setTextColor(WHITE);
        natural.setChecked(prefs.getBoolean("natural", true));
        box.addView(natural);
        box.addView(pill("Save", () -> {
            String n = name.getText().toString().trim();
            prefs.edit()
                    .putString("key", key.getText().toString().trim())
                    .putString("model", model.getText().toString().trim())
                    .putString("name", n.isEmpty() ? DEFAULT_NAME : n)
                    .putString("style", style.getText().toString().trim())
                    .putString("voice", voiceName.getText().toString().trim())
                    .putBoolean("natural", natural.isChecked()).apply();
            // Restart so a new name becomes the new wake phrase.
            if (WakeService.running()) {
                stopService(new Intent(this, WakeService.class));
                orb.postDelayed(this::startWake, 500);
            }
            show(0);
            idle();
        }), spaced(-1, 12));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        page.addView(scroll);
    }

    private EditText field(LinearLayout box, String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setTextColor(WHITE);
        e.setHintTextColor(DIM);
        TextView label = text(12, DIM);
        label.setText(hint);
        label.setPadding(0, dp(12), 0, 0);
        box.addView(label);
        box.addView(e);
        return e;
    }

    /** False in the lite build. */
    private boolean hasScreenService() {
        try {
            getPackageManager().getServiceInfo(
                    new android.content.ComponentName(this, ScreenService.class), 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    // ---- wake word ----

    private void toggleWake() {
        if (WakeService.running()) {
            prefs.edit().putBoolean("wake", false).apply();
            stopService(new Intent(this, WakeService.class));
            link.setText("\u25CB PHONE LINK");
            add("Wake word band.");
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC);
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            add("Agle screen par \"Display over other apps\" on karo, phir Hi " + name() + " dobara on karo.");
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        prefs.edit().putBoolean("wake", true).apply();
        startWake();
        add("Wake word on. Home par jao aur bolo: Hi " + name());
    }

    private void startWake() {
        WakeService.setPaused(true);
        startForegroundService(new Intent(this, WakeService.class));
        link.setText("\u25CF WAKE ON");
    }

    // ---- lifecycle ----

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.getBooleanExtra("wake", false)) woken = true;
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (photo != null) out.putString("photo", photo.toString());
    }

    // The wake listener gives up the mic while this screen is in front.
    @Override protected void onStart() {
        super.onStart();
        WakeService.setPaused(true);
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        background = false;
        boolean wakeOn = prefs.getBoolean("wake", false)
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (wakeOn && !WakeService.running()) startWake();
        link.setText(wakeOn ? "\u25CF WAKE ON" : "\u25CB PHONE LINK");
        if (woken) {
            woken = false;
            orb.postDelayed(() -> {
                if (!visible || busy) return;
                conversation = true;
                quietSince = SystemClock.elapsedRealtime();
                failures = 0;
                voice.stop();
                // Greet first; listening starts when the greeting ends.
                if (prefs.getBoolean("sound", true)) voice.speak("Hii, bolo na!");
                else listen();
            }, 300);
        }
    }

    // Outside Minimize, the mic is only used while this screen is in front.
    @Override protected void onPause() {
        super.onPause();
        visible = false;
        if (agent.tookSound()) {
            conversation = false;
            background = false;
        } else if (conversation && WakeService.running()) {
            background = true;
        }
        if (!busy && !background) {
            conversation = false;
            stopListening("Mujhe tap karo aur bolo");
        }
    }

    @Override protected void onStop() {
        super.onStop();
        if (!background) WakeService.setPaused(false);
    }

    @Override protected void onDestroy() {
        if (recognizer != null) recognizer.destroy();
        voice.shutdown();
        WakeService.setPaused(false);
        super.onDestroy();
    }
}
