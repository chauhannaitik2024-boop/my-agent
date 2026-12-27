package com.myagent.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.net.Uri;
import android.widget.CheckBox;
import android.text.InputType;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.widget.HorizontalScrollView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextClock;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Locale;

public class MainActivity extends Activity {
    static final String DEFAULT_MODEL = "gemini-3.5-flash-lite";
    static final String DEFAULT_NAME = "Nova";
    private static final int MIC = 3;

    private SharedPreferences prefs;
    private TextView title, status;
    private LinearLayout messages;
    private TextView info;
    private ScrollView scroll;
    private EditText input;
    private OrbView orb;
    private Voice voice;
    private boolean woken;
    private TextView wakeChip;
    private SpeechRecognizer recognizer;
    private Agent agent;
    private boolean busy, visible;
    /** True while hands-free conversation is on. */
    private boolean conversation;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("agent", MODE_PRIVATE);
        voice = new Voice(this, new Voice.Listener() {
            @Override public void started() { state(OrbView.SPEAKING, "Bol raha hoon"); }
            @Override public void finished() { next(); }
        });
        agent = new Agent(this, text -> runOnUiThread(() -> {
            add(false, text);
            voice.speak(text);
        }));

        int white = Color.rgb(230, 238, 255), dim = Color.rgb(130, 145, 180);
        getWindow().setStatusBarColor(Color.rgb(20, 16, 48));
        getWindow().setNavigationBarColor(Color.rgb(3, 5, 12));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        title = text(24, white);
        title.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        title.setLetterSpacing(0.3f);
        top.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        if (hasScreenService()) top.addView(chip("Screen control",
                () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))));
        wakeChip = chip("Hi " + name(), this::toggleWake);
        top.addView(wakeChip);
        top.addView(chip("\u2699", this::showSettings));
        root.addView(top);

        LinearLayout hud = new LinearLayout(this);
        hud.setGravity(Gravity.CENTER_VERTICAL);
        TextClock clock = new TextClock(this);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("HH:mm");
        clock.setTextSize(40);
        clock.setTextColor(white);
        clock.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
        hud.addView(clock);
        info = text(12, Color.rgb(125, 220, 255));
        info.setTypeface(Typeface.MONOSPACE);
        info.setGravity(Gravity.END);
        hud.addView(info, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        root.addView(hud);

        orb = new OrbView(this);
        orb.setContentDescription("Baat shuru ya band karo");
        orb.setTheme(prefs.getInt("character", 0));
        orb.setOnClickListener(v -> toggle());
        root.addView(orb, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 4));

        status = text(14, Color.rgb(120, 200, 255));
        status.setGravity(Gravity.CENTER);
        status.setTypeface(Typeface.MONOSPACE);
        status.setLetterSpacing(0.15f);
        status.setPadding(0, 0, 0, dp(8));
        root.addView(status);

        messages = new LinearLayout(this);
        messages.setOrientation(LinearLayout.VERTICAL);
        scroll = new ScrollView(this);
        scroll.addView(messages);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 4));

        LinearLayout chips = new LinearLayout(this);
        chips.addView(tile("\uD83C\uDF0D Meri Duniya", this::myWorld));
        chips.addView(tile("\uD83C\uDFAD Character", this::pickCharacter));
        chips.addView(tile("\uD83E\uDDE0 Memory", this::showMemory));
        for (String[] quick : new String[][]{
                {"\uD83D\uDD26 Torch", "torch on karo"}, {"\uD83C\uDF11 Torch off", "torch band karo"},
                {"\u23F1 Timer", "5 minute ka timer lagao"}, {"\uD83C\uDFB5 Gaane", "YouTube par naye hindi gaane dikhao"},
                {"\uD83D\uDD0B Battery", "battery kitni hai"}, {"\uD83D\uDCF7 Camera", "camera kholo"}, {"\u23EF Play/Pause", "music play pause karo"},
                {"\u23ED Next", "agla gaana"},
                {"\uD83D\uDCDD Notes", "meri saved baatein batao"}}) {
            chips.addView(tile(quick[0], () -> command(quick[1])));
        }
        HorizontalScrollView strip = new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        strip.setPadding(0, dp(8), 0, dp(8));
        strip.addView(chips);
        root.addView(strip);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        input = new EditText(this);
        input.setHint("Kuch bhi likho...");
        input.setTextColor(white);
        input.setHintTextColor(dim);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setBackground(rounded(Color.rgb(22, 30, 56)));
        input.setPadding(dp(18), dp(12), dp(18), dp(12));
        input.setOnEditorActionListener((v, action, event) -> {
            command(input.getText().toString());
            return true;
        });
        bar.addView(input, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        bar.addView(chip("\u27A4", () -> command(input.getText().toString())));
        root.addView(bar);
        FrameLayout screen = new FrameLayout(this);
        screen.addView(new BackgroundView(this));
        screen.addView(root);
        setContentView(screen);
        state(OrbView.IDLE, "Orb dabao aur bolo");
        add(false, "Namaste! Main " + name() + " hoon. Orb dabao ya neeche se kuch chuno.");

        ArrayList<String> wanted = new ArrayList<>();
        for (String p : new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.RECORD_AUDIO,
                "android.permission.POST_NOTIFICATIONS"}) {
            if (p.endsWith("NOTIFICATIONS") && android.os.Build.VERSION.SDK_INT < 33) continue;
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) wanted.add(p);
        }
        if (!wanted.isEmpty()) requestPermissions(wanted.toArray(new String[0]), MIC);
        woken = getIntent().getBooleanExtra("wake", false);
        getIntent().removeExtra("wake");
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.getBooleanExtra("wake", false)) woken = true;
    }

    private void toggleWake() {
        if (WakeService.running()) {
            prefs.edit().putBoolean("wake", false).apply();
            stopService(new Intent(this, WakeService.class));
            showWake(false);
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC);
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            add(false, "Pehle agle screen par My Agent ko \"Display over other apps\" do, "
                    + "phir wapas aakar Hi " + name() + " button dabao.");
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        prefs.edit().putBoolean("wake", true).apply();
        startWake();
        add(false, "Wake word on. App band karke bolo: Hi " + name()
                + ". Phone unlocked hona chahiye.");
    }

    private void startWake() {
        WakeService.setPaused(true);
        startForegroundService(new Intent(this, WakeService.class));
        showWake(true);
    }

    private void showWake(boolean on) {
        wakeChip.setText((on ? "\u25CF Hi " : "\u25CB Hi ") + name());
    }

    // The wake listener gives up the mic while this screen is in front.
    @Override protected void onStart() {
        super.onStart();
        WakeService.setPaused(true);
    }

    @Override protected void onStop() {
        super.onStop();
        WakeService.setPaused(false);
    }

    private void myWorld() {
        if (busy) return;
        if (prefs.getString("key", "").isEmpty()) { showSettings(); return; }
        busy = true;
        conversation = false;
        voice.stop();
        stopListening("Aapki duniya la raha hoon");
        orb.setState(OrbView.THINKING);
        new Thread(() -> {
            agent.myWorld();
            runOnUiThread(() -> { busy = false; next(); });
        }).start();
    }

    private void pickCharacter() {
        new android.app.AlertDialog.Builder(this)
                .setTitle("Character chuno")
                .setSingleChoiceItems(Characters.NAMES, prefs.getInt("character", 0), (d, which) -> {
                    prefs.edit().putInt("character", which).apply();
                    orb.setTheme(which);
                    d.dismiss();
                    add(false, Characters.NAMES[which] + " mode on.");
                    if (which == 3) showSettings();
                })
                .show();
    }

    private void showMemory() {
        String notes = prefs.getString("notes", "");
        new android.app.AlertDialog.Builder(this)
                .setTitle("Mujhe yaad hai")
                .setMessage(notes.isEmpty() ? "Abhi kuch nahi. Apne baare mein batao." : notes)
                .setPositiveButton("Theek hai", null)
                .setNegativeButton("Sab bhool jao", (d, w) -> prefs.edit().remove("notes").apply())
                .show();
    }

    /** A glowing square button: icon above its label. */
    private TextView tile(String label, Runnable action) {
        TextView t = chip(label.replaceFirst(" ", "\n"), action);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(12);
        t.setLineSpacing(dp(4), 1f);
        GradientDrawable shape = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0x553B6CFF, 0x22B56CFF});
        shape.setCornerRadius(dp(16));
        shape.setStroke(dp(1), 0x9922D3EE);
        t.setBackground(shape);
        t.setPadding(dp(4), dp(8), dp(4), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(84), dp(68));
        lp.setMarginStart(dp(8));
        t.setLayoutParams(lp);
        return t;
    }

    private void showInfo() {
        int battery = getSystemService(android.os.BatteryManager.class)
                .getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY);
        info.setText("SYSTEM ONLINE\n" + new java.text.SimpleDateFormat("EEE d MMM", Locale.US)
                .format(new java.util.Date()).toUpperCase(Locale.ROOT) + "\nPOWER " + battery + "%");
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(22));
        return d;
    }

    private TextView chip(String label, Runnable action) {
        TextView t = text(14, Color.rgb(200, 220, 255));
        t.setText(label);
        GradientDrawable shape = rounded(Color.rgb(22, 30, 56));
        shape.setStroke(dp(1), Color.rgb(55, 80, 140));
        t.setBackground(shape);
        t.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(dp(8));
        t.setLayoutParams(lp);
        t.setOnClickListener(v -> action.run());
        return t;
    }

    private TextView text(int size, int color) {
        TextView t = new TextView(this);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private String name() { return prefs.getString("name", DEFAULT_NAME); }

    private void state(int orbState, String label) {
        orb.setState(orbState);
        title.setText(name().toUpperCase(Locale.ROOT));
        status.setText(name() + " · " + label);
        if (conversation) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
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

    /** A chat bubble: the user's on the right, the assistant's on the left. */
    private void add(boolean mine, String line) {
        TextView bubble = text(15, Color.rgb(235, 242, 255));
        bubble.setText(line);
        GradientDrawable shape = rounded(mine ? 0x88344CC8 : 0x99101A38);
        shape.setStroke(dp(1), mine ? 0xAA8AA0FF : 0xAA22D3EE);
        bubble.setBackground(shape);
        bubble.setAlpha(0f);
        bubble.setTranslationY(dp(16));
        bubble.animate().alpha(1f).translationY(0).setDuration(300);
        bubble.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = mine ? Gravity.END : Gravity.START;
        lp.setMargins(mine ? dp(48) : 0, dp(4), mine ? 0 : dp(48), dp(4));
        messages.addView(bubble, lp);
        scroll.post(() -> scroll.fullScroll(ScrollView.FOCUS_DOWN));
    }

    private void toggle() {
        if (busy) { agent.stop(); conversation = false; return; }
        conversation = !conversation;
        voice.stop();
        if (conversation) listen();
        else stopListening("Orb dabao aur bolo");
    }

    /** After a reply: listen again if the conversation is still on and we are on screen. */
    private void next() {
        if (busy || voice.speaking()) return;
        if (conversation && visible) listen();
        else state(OrbView.IDLE, "Orb dabao aur bolo");
    }

    private void command(String text) {
        text = text.trim();
        if (text.isEmpty() || busy) return;
        if (prefs.getString("key", "").isEmpty()) { conversation = false; showSettings(); return; }
        busy = true;
        stopListening("Soch raha hoon");
        orb.setState(OrbView.THINKING);
        input.setText("");
        add(true, text);
        String command = text;
        new Thread(() -> {
            agent.run(command);
            runOnUiThread(() -> { busy = false; next(); });
        }).start();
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
                    conversation = false;
                    stopListening("Orb dabao aur bolo");
                } else {
                    command(heard);
                }
            }
            // Silence or an error ends hands-free mode, so the mic never loops on its own.
            @Override public void onError(int error) {
                conversation = false;
                state(OrbView.IDLE, "Sunai nahi diya, orb dabao");
            }
            @Override public void onReadyForSpeech(Bundle params) {}
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rms) { orb.setLevel(rms); }
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {}
            @Override public void onPartialResults(Bundle partial) {}
            @Override public void onEvent(int type, Bundle params) {}
        });
        recognizer.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN"));
        state(OrbView.LISTENING, "Sun raha hoon");
    }

    private void stopListening(String label) {
        if (recognizer != null) { recognizer.destroy(); recognizer = null; }
        state(OrbView.IDLE, label);
    }

    private void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 16, 48, 0);
        EditText key = field(box, "Gemini API key", prefs.getString("key", ""));
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText model = field(box, "Model", prefs.getString("model", DEFAULT_MODEL));
        EditText name = field(box, "Assistant ka naam", name());
        EditText style = field(box, "Personality (jaise: mazakiya, dost jaisa)", prefs.getString("style", ""));
        EditText voiceName = field(box, "Awaaz: Kore, Puck, Aoede, Charon", prefs.getString("voice", "Kore"));
        CheckBox natural = new CheckBox(this);
        natural.setText("Natural awaaz (Gemini, free limit kam hai)");
        natural.setChecked(prefs.getBoolean("natural", true));
        box.addView(natural);
        new android.app.AlertDialog.Builder(this)
                .setTitle("Settings")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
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
                    state(OrbView.IDLE, "Orb dabao aur bolo");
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

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        showInfo();
        boolean wakeOn = prefs.getBoolean("wake", false)
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (wakeOn && !WakeService.running()) startWake();
        else showWake(wakeOn);
        if (woken) {
            woken = false;
            orb.postDelayed(() -> {
                if (visible && !busy) { conversation = true; voice.stop(); listen(); }
            }, 400);
        }
    }

    // The mic is only used while this screen is in front.
    @Override protected void onPause() {
        super.onPause();
        visible = false;
        if (!busy) {
            conversation = false;
            stopListening("Orb dabao aur bolo");
        }
    }

    @Override protected void onDestroy() {
        if (recognizer != null) recognizer.destroy();
        voice.shutdown();
        super.onDestroy();
    }
}
