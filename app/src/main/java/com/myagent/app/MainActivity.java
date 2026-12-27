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
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.text.InputType;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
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
    private TextView log, status;
    private ScrollView scroll;
    private EditText input;
    private OrbView orb;
    private TextToSpeech tts;
    private SpeechRecognizer recognizer;
    private Agent agent;
    private boolean busy, visible;
    /** True while hands-free conversation is on. */
    private boolean conversation;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("agent", MODE_PRIVATE);
        tts = new TextToSpeech(this, result -> {
            if (result != TextToSpeech.SUCCESS) return;
            tts.setLanguage(new Locale("en", "IN"));
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { runOnUiThread(() -> state(OrbView.SPEAKING, "Bol raha hoon")); }
                @Override public void onDone(String id) { runOnUiThread(MainActivity.this::next); }
                @Override public void onError(String id) { runOnUiThread(MainActivity.this::next); }
            });
        });
        agent = new Agent(this, text -> runOnUiThread(() -> {
            add(name() + ": " + text);
            tts.speak(text, TextToSpeech.QUEUE_ADD, null, "reply");
        }));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(5, 8, 18));
        root.setPadding(32, 32, 32, 32);

        LinearLayout top = new LinearLayout(this);
        top.addView(button("Settings", this::showSettings), weight());
        if (hasScreenService()) top.addView(button("Accessibility",
                () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))), weight());
        root.addView(top);

        orb = new OrbView(this);
        orb.setContentDescription("Baat shuru ya band karo");
        orb.setOnClickListener(v -> toggle());
        root.addView(orb, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 3));

        status = text(18, Color.rgb(120, 200, 255));
        status.setGravity(Gravity.CENTER);
        root.addView(status);

        log = text(16, Color.rgb(220, 230, 245));
        scroll = new ScrollView(this);
        scroll.addView(log);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 2));

        input = new EditText(this);
        input.setHint("Ya yahan likho");
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(Color.GRAY);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setOnEditorActionListener((v, action, event) -> {
            command(input.getText().toString());
            return true;
        });
        root.addView(input);
        setContentView(root);
        state(OrbView.IDLE, "Orb dabao aur bolo");

        ArrayList<String> wanted = new ArrayList<>();
        for (String p : new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.RECORD_AUDIO}) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) wanted.add(p);
        }
        if (!wanted.isEmpty()) requestPermissions(wanted.toArray(new String[0]), MIC);
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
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

    private Button button(String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private void add(String line) {
        log.append(line + "\n\n");
        scroll.post(() -> scroll.fullScroll(ScrollView.FOCUS_DOWN));
    }

    private void toggle() {
        if (busy) { agent.stop(); conversation = false; return; }
        conversation = !conversation;
        tts.stop();
        if (conversation) listen();
        else stopListening("Orb dabao aur bolo");
    }

    /** After a reply: listen again if the conversation is still on and we are on screen. */
    private void next() {
        if (busy || tts.isSpeaking()) return;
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
        add("Aap: " + text);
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
            @Override public void onRmsChanged(float rms) {}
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
        new android.app.AlertDialog.Builder(this)
                .setTitle("Settings")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    String n = name.getText().toString().trim();
                    prefs.edit()
                            .putString("key", key.getText().toString().trim())
                            .putString("model", model.getText().toString().trim())
                            .putString("name", n.isEmpty() ? DEFAULT_NAME : n)
                            .putString("style", style.getText().toString().trim()).apply();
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
        tts.shutdown();
        super.onDestroy();
    }
}
