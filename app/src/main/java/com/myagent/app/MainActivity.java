package com.myagent.app;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Locale;

public class MainActivity extends Activity {
    static final String DEFAULT_MODEL = "gemini-3.5-flash-lite";
    private static final int SPEECH = 1;

    private SharedPreferences prefs;
    private TextView log;
    private ScrollView scroll;
    private EditText input;
    private TextToSpeech tts;
    private Agent agent;
    private boolean busy;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("agent", MODE_PRIVATE);
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) tts.setLanguage(new Locale("en", "IN"));
        });
        agent = new Agent(this, text -> runOnUiThread(() -> {
            add("Agent: " + text);
            tts.speak(text, TextToSpeech.QUEUE_ADD, null, "reply");
        }));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 32, 32, 32);

        root.addView(button("Settings: API key", this::showSettings));
        if (hasScreenService()) root.addView(button("Accessibility on karo",
                () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))));

        log = new TextView(this);
        log.setTextSize(16);
        log.setText("Bolo ya likho, jaise: \"subah 7 baje ka alarm lagao\"");
        scroll = new ScrollView(this);
        scroll.addView(log);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        input = new EditText(this);
        input.setHint("Command likho");
        root.addView(input);
        root.addView(button("Bhejo", () -> command(input.getText().toString())));
        root.addView(button("🎤 Bolo", this::listen));
        setContentView(root);

        if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.READ_CONTACTS}, 2);
        }
    }

    /** False in the lite build. */
    private boolean hasScreenService() {
        try {
            getPackageManager().getServiceInfo(
                    new android.content.ComponentName(this, ScreenService.class), 0);
            return true;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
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
        log.append("\n\n" + line);
        scroll.post(() -> scroll.fullScroll(ScrollView.FOCUS_DOWN));
    }

    private void command(String text) {
        text = text.trim();
        if (text.isEmpty() || busy) return;
        if (prefs.getString("key", "").isEmpty()) { showSettings(); return; }
        busy = true;
        input.setText("");
        add("Aap: " + text);
        String command = text;
        new Thread(() -> {
            agent.run(command);
            runOnUiThread(() -> busy = false);
        }).start();
    }

    private void listen() {
        tts.stop();
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN");
        try {
            startActivityForResult(i, SPEECH);
        } catch (Exception e) {
            Toast.makeText(this, "Speech recognition nahi mila", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != SPEECH || result != RESULT_OK || data == null) return;
        ArrayList<String> words = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (words != null && !words.isEmpty()) command(words.get(0));
    }

    private void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 16, 48, 0);
        EditText key = new EditText(this);
        key.setHint("Gemini API key");
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setText(prefs.getString("key", ""));
        EditText model = new EditText(this);
        model.setHint("Model");
        model.setText(prefs.getString("model", DEFAULT_MODEL));
        box.addView(key);
        box.addView(model);
        new android.app.AlertDialog.Builder(this)
                .setTitle("Settings")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> prefs.edit()
                        .putString("key", key.getText().toString().trim())
                        .putString("model", model.getText().toString().trim()).apply())
                .setNegativeButton("Cancel", null)
                .show();
    }

    @Override protected void onDestroy() {
        tts.shutdown();
        super.onDestroy();
    }
}
