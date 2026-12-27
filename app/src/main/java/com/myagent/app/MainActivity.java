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
    private final List<String> history = new ArrayList<>();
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
        TextView menu = text(26, WHITE);
        menu.setText("  \u22EE");
        menu.setContentDescription("Menu");
        menu.setOnClickListener(v -> showMenu());
        top.addView(menu);
        root.addView(top);

        transcript = pill("", this::showHistory);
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

        FrameLayout screen = new FrameLayout(this);
        screen.addView(root);
        pocket = pocketCover();
        screen.addView(pocket);
        setContentView(screen);

        showSound();
        state(OrbView.IDLE, "Orb dabao aur bolo");
        add("Namaste! Main " + name() + " hoon.");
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

    private void idle() { state(OrbView.IDLE, "Orb dabao aur bolo"); }

    private void add(String line) {
        history.add(line);
        if (history.size() > 60) history.remove(0);
        transcript.setText("\uD83D\uDCAC " + line + "  \u25BE");
    }

    private void showHistory() {
        TextView all = text(15, WHITE);
        all.setText(TextUtils.join("\n\n", history));
        all.setPadding(dp(20), dp(12), dp(20), dp(12));
        all.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(all);
        new AlertDialog.Builder(this).setTitle("Baatcheet").setView(scroll)
                .setPositiveButton("Band karo", null)
                .setNeutralButton("Type karo", (d, w) -> typeCommand())
                .show();
        scroll.post(() -> scroll.fullScroll(ScrollView.FOCUS_DOWN));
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
        if (conversation) listen();
        else stopListening("Mute");
    }

    /** After a reply: listen again if the conversation is still on. */
    private void next() {
        if (busy || voice.speaking()) return;
        if (conversation && (visible || background)) listen();
        else idle();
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
            add("Minimize ke liye pehle menu (\u22EE) se Hi " + name() + " on karo.");
            return;
        }
        background = true;
        conversation = true;
        voice.stop();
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
                if (heard.equalsIgnoreCase("stop") || heard.equals("बंद करो") || heard.equals("रुको")) {
                    onError(SpeechRecognizer.ERROR_CLIENT);
                } else {
                    command(heard);
                }
            }
            // Silence or an error ends hands-free mode, so the mic never loops on its own.
            @Override public void onError(int error) {
                conversation = false;
                stopListening("Orb dabao aur bolo");
                if (background) {
                    background = false;
                    WakeService.setPaused(false);
                }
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
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN"));
        state(OrbView.LISTENING, "Listening");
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

    // ---- menu ----

    private void showMenu() {
        List<String> items = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        items.add(WakeService.running() ? "\u25CF Hi " + name() + " band karo" : "\u25CB Hi " + name() + " on karo");
        actions.add(this::toggleWake);
        items.add("\u2328 Type karke poocho");
        actions.add(this::typeCommand);
        items.add("\uD83C\uDF0D Meri Duniya");
        actions.add(() -> work(agent::myWorld));
        items.add("\uD83C\uDFAD Character");
        actions.add(this::pickCharacter);
        items.add("\uD83E\uDDE0 Memory");
        actions.add(this::showMemory);
        items.add("\u26A1 Quick commands");
        actions.add(this::showQuick);
        items.add("\u2699 Settings");
        actions.add(this::showSettings);
        if (hasScreenService()) {
            items.add("\u267F Screen control on karo");
            actions.add(() -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        }
        new AlertDialog.Builder(this)
                .setItems(items.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .show();
    }

    private void showQuick() {
        String[] labels = {"Torch on", "Torch off", "5 minute timer", "Naye gaane", "Play / Pause",
                "Agla gaana", "Battery", "Aaj ka mausam"};
        String[] commands = {"torch on karo", "torch band karo", "5 minute ka timer lagao",
                "YouTube par naye hindi gaane dikhao", "music play pause karo", "agla gaana",
                "battery kitni hai", "aaj ka mausam batao"};
        new AlertDialog.Builder(this).setItems(labels, (d, which) -> command(commands[which])).show();
    }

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
        LinearLayout box = column();
        box.setPadding(dp(24), dp(8), dp(24), 0);
        EditText key = field(box, "Gemini API key", prefs.getString("key", ""));
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText model = field(box, "Model", prefs.getString("model", DEFAULT_MODEL));
        EditText name = field(box, "Assistant ka naam", name());
        EditText style = field(box, "Personality (jaise: mazakiya)", prefs.getString("style", ""));
        EditText voiceName = field(box, "Awaaz: Kore, Puck, Aoede, Charon", prefs.getString("voice", "Kore"));
        CheckBox natural = new CheckBox(this);
        natural.setText("Natural awaaz (Gemini, free limit kam hai)");
        natural.setChecked(prefs.getBoolean("natural", true));
        box.addView(natural);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("Settings")
                .setView(scroll)
                .setPositiveButton("Save", (d, w) -> {
                    String n = name.getText().toString().trim();
                    prefs.edit()
                            .putString("key", key.getText().toString().trim())
                            .putString("model", model.getText().toString().trim())
                            .putString("name", n.isEmpty() ? DEFAULT_NAME : n)
                            .putString("style", style.getText().toString().trim())
                            .putString("voice", voiceName.getText().toString().trim())
                            .putBoolean("natural", natural.isChecked()).apply();
                    idle();
                    // Restart so a new name becomes the new wake phrase.
                    if (WakeService.running()) {
                        stopService(new Intent(this, WakeService.class));
                        orb.postDelayed(this::startWake, 500);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private EditText field(LinearLayout box, String hint, String value) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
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
                voice.stop();
                // Greet first; listening starts when the greeting ends.
                if (prefs.getBoolean("sound", true)) voice.speak("Haan, boliye");
                else listen();
            }, 300);
        }
    }

    // Outside Minimize, the mic is only used while this screen is in front.
    @Override protected void onPause() {
        super.onPause();
        visible = false;
        if (!busy && !background) {
            conversation = false;
            stopListening("Orb dabao aur bolo");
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
