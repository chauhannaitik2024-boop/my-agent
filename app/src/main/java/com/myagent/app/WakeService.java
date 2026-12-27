package com.myagent.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;
import org.vosk.android.StorageService;

import java.util.Locale;

/** Listens on the phone itself (no internet) for "Hi <name>" and then opens the assistant. */
public class WakeService extends Service implements RecognitionListener {
    private static final String CHANNEL = "wake", STOP = "stop";
    private static WakeService instance;
    /** True while the assistant screen is in front and needs the mic. */
    private static boolean paused;

    private Model model;
    private SpeechService mic;
    private boolean destroyed;

    static boolean running() { return instance != null; }

    static void setPaused(boolean value) {
        paused = value;
        if (instance != null) instance.update();
    }

    private String name() {
        return getSharedPreferences("agent", MODE_PRIVATE)
                .getString("name", MainActivity.DEFAULT_NAME).toLowerCase(Locale.ROOT);
    }

    private static final String[] GREETINGS = {"hi ", "hey ", "hello ", "ok "};

    /** The name, plus English words that sound like it in case the model does not know it. */
    private String[] spokenNames() {
        return name().equals("richa") ? new String[]{"richa", "reach a", "rich a"} : new String[]{name()};
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) {
            getSharedPreferences("agent", MODE_PRIVATE).edit().putBoolean("wake", false).apply();
            stopSelf();
            return START_NOT_STICKY;
        }
        NotificationChannel channel = new NotificationChannel(CHANNEL, "Wake word",
                NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("\"Hi " + name() + "\" sun raha hoon")
                .setContentText("Mic chalu hai. Band karne ke liye Stop dabao.")
                .setContentIntent(PendingIntent.getActivity(this, 0,
                        new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .addAction(new Notification.Action.Builder(null, "Stop", PendingIntent.getService(this, 1,
                        new Intent(this, WakeService.class).setAction(STOP),
                        PendingIntent.FLAG_IMMUTABLE)).build())
                .build();
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(1, n);
        }
        if (instance == null) {
            instance = this;
            StorageService.unpack(this, "model-en-in", "model",
                    loaded -> {
                        if (destroyed) { loaded.close(); return; }
                        model = loaded;
                        update();
                    },
                    error -> fail("Wake model load nahi hua"));
        }
        return START_NOT_STICKY;
    }

    private void update() {
        if (paused) {
            stopMic();
        } else if (mic == null && model != null) {
            try {
                JSONArray words = new JSONArray();
                for (String spoken : spokenNames()) {
                    for (String greeting : GREETINGS) words.put(greeting + spoken);
                }
                words.put("[unk]");
                mic = new SpeechService(new Recognizer(model, 16000f, words.toString()), 16000f);
                mic.startListening(this);
            } catch (Exception e) {
                fail("Mic shuru nahi hua");
            }
        }
    }

    private void stopMic() {
        if (mic == null) return;
        mic.stop();
        mic.shutdown();
        mic = null;
    }

    private void fail(String why) {
        Toast.makeText(this, why, Toast.LENGTH_LONG).show();
        stopSelf();
    }

    @Override public void onResult(String hypothesis) { check(hypothesis, "text"); }

    // Reacting to the partial result wakes her without waiting for silence.
    @Override public void onPartialResult(String hypothesis) { check(hypothesis, "partial"); }

    private void check(String hypothesis, String field) {
        if (mic == null) return;
        String heard;
        try {
            heard = new JSONObject(hypothesis).optString(field);
        } catch (Exception e) {
            return;
        }
        boolean called = false;
        for (String spoken : spokenNames()) {
            for (String greeting : GREETINGS) called |= heard.contains(greeting + spoken);
        }
        if (!called) return;
        if (!Settings.canDrawOverlays(this)) return;
        stopMic();
        startActivity(new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("wake", true));
        // If the screen did not open (phone locked), start listening again.
        new android.os.Handler(getMainLooper()).postDelayed(() -> { if (!destroyed) update(); }, 4000);
    }

    @Override public void onFinalResult(String hypothesis) {}
    @Override public void onTimeout() {}
    @Override public void onError(Exception e) { fail("Wake word band ho gaya"); }

    @Override public void onDestroy() {
        destroyed = true;
        stopMic();
        if (model != null) model.close();
        instance = null;
        super.onDestroy();
    }
}
