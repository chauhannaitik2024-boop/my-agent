package com.myagent.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Scanner;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Speaks replies: Gemini's natural voice when allowed, otherwise the phone's best voice. */
class Voice {
    interface Listener { void started(); void finished(); }

    private final SharedPreferences prefs;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService queue = Executors.newSingleThreadExecutor();
    private final TextToSpeech tts;
    private volatile int generation, pending;
    private volatile AudioTrack track;
    /** After a quota or network failure, stay on the phone voice for a while. */
    private volatile long skipGeminiUntil;

    Voice(Context context, Listener listener) {
        this.prefs = context.getSharedPreferences("agent", Context.MODE_PRIVATE);
        this.listener = listener;
        tts = new TextToSpeech(context, result -> {
            if (result == TextToSpeech.SUCCESS) pickPhoneVoice();
        });
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { main.post(listener::started); }
            @Override public void onDone(String id) { done(); }
            @Override public void onError(String id) { done(); }
        });
    }

    private void pickPhoneVoice() {
        Locale india = new Locale("en", "IN");
        tts.setLanguage(india);
        try {
            android.speech.tts.Voice best = null;
            for (android.speech.tts.Voice v : tts.getVoices()) {
                if (!v.getLocale().getCountry().equals("IN") || !v.getLocale().getLanguage().equals("en")
                        || v.isNetworkConnectionRequired()) continue;
                if (best == null || v.getQuality() > best.getQuality()) best = v;
            }
            if (best != null) tts.setVoice(best);
        } catch (Exception ignored) {
            // Some speech engines cannot list voices; the language default is fine.
        }
        tts.setPitch(1.2f);
        tts.setSpeechRate(0.98f);
    }

    private volatile String mood = "neutral";

    /** Colours the tone of the next replies. */
    void setMood(String value) {
        mood = value;
        float pitch = "excited".equals(value) ? 1.35f : "happy".equals(value) ? 1.27f
                : "sad".equals(value) || "caring".equals(value) ? 1.08f : 1.2f;
        tts.setPitch(pitch);
        float pace = "excited".equals(value) ? 1.08f : "sad".equals(value) || "caring".equals(value) ? 0.9f : 0.98f;
        tts.setSpeechRate(pace * prefs.getInt("speed", 100) / 100f);
    }

    boolean speaking() { return pending > 0; }

    void speak(String text) {
        synchronized (this) { pending++; }
        int mine = generation;
        queue.execute(() -> {
            if (mine != generation) return;
            boolean useGemini = prefs.getBoolean("natural", true)
                    && System.currentTimeMillis() > skipGeminiUntil;
            if (useGemini) {
                try {
                    play(fetch(text), mine);
                    done();
                    return;
                } catch (Exception e) {
                    skipGeminiUntil = System.currentTimeMillis() + 10 * 60 * 1000;
                }
            }
            // If the phone voice refuses, do not leave the app waiting for it.
            if (mine == generation
                    && tts.speak(text, TextToSpeech.QUEUE_ADD, null, "reply") != TextToSpeech.SUCCESS) done();
        });
    }

    private void done() {
        synchronized (this) { if (pending > 0) pending--; }
        main.post(listener::finished);
    }

    void stop() {
        generation++;
        synchronized (this) { pending = 0; }
        tts.stop();
        AudioTrack t = track;
        if (t != null) {
            try { t.pause(); t.flush(); } catch (IllegalStateException ignored) {}
        }
    }

    void shutdown() {
        stop();
        tts.shutdown();
        queue.shutdown();
    }

    private byte[] fetch(String text) throws Exception {
        try {
            return fetch(text, true);
        } catch (BadRequest e) {
            return fetch(text, false);
        }
    }

    private static class BadRequest extends Exception {}

    private byte[] fetch(String text, boolean styled) throws Exception {
        URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/"
                + "gemini-3.8-flash-lite-tts:generateContent");
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(8000);
        c.setReadTimeout(20000);
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty("x-goog-api-key", Secret.load(prefs));
        c.setDoOutput(true);
        JSONObject words = new JSONObject().put("text", text);
        if (styled) words.put("speech_metadata", new JSONObject()
                .put("style", "sweet, warm young woman talking to a close friend, sounding "
                        + ("neutral".equals(mood) ? "cheerful" : mood)));
        JSONObject body = new JSONObject()
                .put("contents", new JSONArray().put(new JSONObject().put("role", "user")
                        .put("parts", new JSONArray().put(words))))
                .put("generationConfig", new JSONObject()
                        .put("responseModalities", new JSONArray().put("AUDIO"))
                        .put("speechConfig", new JSONObject().put("voiceConfig", new JSONObject()
                                .put("prebuiltVoiceConfig", new JSONObject()
                                        .put("voiceName", prefs.getString("voice", "Leda"))))));
        try (OutputStream out = c.getOutputStream()) {
            out.write(body.toString().getBytes(StandardCharsets.UTF_8));
        }
        if (styled && c.getResponseCode() == 400) throw new BadRequest();
        if (c.getResponseCode() >= 400) throw new Exception("TTS " + c.getResponseCode());
        try (Scanner s = new Scanner(c.getInputStream(), "UTF-8").useDelimiter("\\A")) {
            String data = new JSONObject(s.next()).getJSONArray("candidates").getJSONObject(0)
                    .getJSONObject("content").getJSONArray("parts").getJSONObject(0)
                    .getJSONObject("inlineData").getString("data");
            return Base64.decode(data, Base64.DEFAULT);
        }
    }

    /** Plays 16-bit mono audio, with or without a WAV header. */
    private void play(byte[] audio, int mine) throws Exception {
        int offset = 0, rate = 24000;
        if (audio.length > 44 && audio[0] == 'R' && audio[1] == 'I' && audio[2] == 'F' && audio[3] == 'F') {
            rate = ByteBuffer.wrap(audio, 24, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
            offset = 44;
        }
        int length = (audio.length - offset) & ~1;
        if (length <= 0) throw new Exception("empty audio");
        if (mine != generation) return;
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(length)
                .build();
        track = t;
        try {
            t.write(audio, offset, length);
            main.post(listener::started);
            t.play();
            long end = System.currentTimeMillis() + length * 500L / rate + 300;
            while (mine == generation && System.currentTimeMillis() < end) Thread.sleep(50);
        } finally {
            track = null;
            t.release();
        }
    }
}
