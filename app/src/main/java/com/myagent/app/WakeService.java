package com.myagent.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.StorageService;

import java.util.Locale;

/** Listens on the phone itself (no internet) for "Hi <name>" and then opens the assistant. */
public class WakeService extends Service {
    private static final String CHANNEL = "wake", STOP = "stop";
    private static WakeService instance;
    /** True while the assistant screen is in front and needs the mic. */
    private static boolean paused;

    private static final String[] HINDI = {"हाय ऋचा", "हे ऋचा", "हेलो ऋचा", "हाय रिचा", "हे रिचा", "हेलो रिचा"};

    private final Handler main = new Handler(Looper.getMainLooper());
    private Model model, hindiModel;
    private Thread listener;
    private volatile boolean listening;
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

    /** What must be heard in English: the user's own phrase, or a greeting plus the name. */
    private java.util.List<String> phrases() {
        java.util.List<String> out = new java.util.ArrayList<>();
        String own = custom();
        if (!own.isEmpty()) {
            out.add(own);
            return out;
        }
        for (String spoken : spokenNames()) for (String greeting : GREETINGS) out.add(greeting + spoken);
        return out;
    }

    private String custom() {
        return getSharedPreferences("agent", MODE_PRIVATE).getString("wake_phrase", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z ]", "").trim();
    }

    /** The mic rests while the screen is off: saves battery, and the app cannot open then anyway. */
    private boolean screenOff;
    private final android.content.BroadcastReceiver screen = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context c, Intent i) {
            screenOff = Intent.ACTION_SCREEN_OFF.equals(i.getAction());
            update();
        }
    };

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
                .setContentTitle("\"" + (custom().isEmpty() ? "Hi " + name() : custom()) + "\" sun raha hoon")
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
            android.content.IntentFilter filter = new android.content.IntentFilter(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            registerReceiver(screen, filter);
            screenOff = !getSystemService(android.os.PowerManager.class).isInteractive();
            load("model-en-in", "model", loaded -> {
                model = loaded;
                // The second (Hindi) model is skipped on low-memory phones.
                if (getSystemService(android.app.ActivityManager.class).isLowRamDevice()) {
                    update();
                    return;
                }
                load("model-hi", "model-hi", hindi -> {
                    hindiModel = hindi;
                    update();
                });
            });
        }
        return START_NOT_STICKY;
    }

    private void load(String asset, String folder, java.util.function.Consumer<Model> done) {
        StorageService.unpack(this, asset, folder, loaded -> {
            if (destroyed) loaded.close();
            else done.accept(loaded);
        }, error -> fail("Wake model load nahi hua"));
    }

    private void update() {
        boolean ready = model != null && (hindiModel != null
                || getSystemService(android.app.ActivityManager.class).isLowRamDevice());
        if (paused || screenOff) {
            stopMic();
        } else if (listener == null && ready) {
            listening = true;
            listener = new Thread(this::listenLoop);
            listener.start();
        }
    }

    /** Feeds the same microphone audio to the English and Hindi recognisers. */
    @SuppressWarnings("MissingPermission")
    private void listenLoop() {
        AudioRecord record = null;
        Recognizer english = null, hindi = null;
        try {
            JSONArray words = new JSONArray();
            java.util.List<String> wanted = phrases();
            for (String phrase : wanted) words.put(phrase);
            words.put("[unk]");
            english = new Recognizer(model, 16000f, words.toString());
            if (hindiModel != null && custom().isEmpty() && name().equals("richa")) {
                JSONArray said = new JSONArray();
                for (String spoken : HINDI) said.put(spoken);
                said.put("[unk]");
                hindi = new Recognizer(hindiModel, 16000f, said.toString());
            }
            record = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 32000);
            record.startRecording();
            short[] buffer = new short[3200];
            while (listening) {
                int n = record.read(buffer, 0, buffer.length);
                if (n < 0) throw new IllegalStateException("mic");
                String heard = feed(english, buffer, n);
                boolean called = false;
                for (String phrase : wanted) called |= heard.contains(phrase);
                if (hindi != null) {
                    String other = feed(hindi, buffer, n);
                    for (String spoken : HINDI) called |= other.contains(spoken);
                }
                if (called && listening) {
                    main.post(this::woke);
                    break;
                }
            }
        } catch (Exception e) {
            main.post(() -> fail("Mic shuru nahi hua"));
        } finally {
            if (record != null) record.release();
            if (english != null) english.close();
            if (hindi != null) hindi.close();
        }
    }

    private static String feed(Recognizer r, short[] buffer, int n) throws Exception {
        return r.acceptWaveForm(buffer, n) ? new JSONObject(r.getResult()).optString("text")
                : new JSONObject(r.getPartialResult()).optString("partial");
    }

    private void stopMic() {
        listening = false;
        if (listener == null) return;
        try {
            listener.join(1000);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        listener = null;
    }

    private void fail(String why) {
        Toast.makeText(this, why, Toast.LENGTH_LONG).show();
        stopSelf();
    }

    private void woke() {
        if (destroyed || paused) return;
        stopMic();
        if (!Settings.canDrawOverlays(this)) return;
        MainActivity.wakeRequested = true;
        startActivity(new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                );
        // If the screen did not open (phone locked), start listening again.
        main.postDelayed(() -> { if (!destroyed) update(); }, 4000);
    }

    @Override public void onDestroy() {
        destroyed = true;
        if (instance == this) unregisterReceiver(screen);
        stopMic();
        if (model != null) model.close();
        if (hindiModel != null) hindiModel.close();
        instance = null;
        super.onDestroy();
    }
}
