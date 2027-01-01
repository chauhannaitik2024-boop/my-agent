package com.myagent.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Saved facts, conversation history and tasks. Everything stays in the app's private storage. */
final class Store {
    private static final int HISTORY_LIMIT = 40;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("agent", Context.MODE_PRIVATE);
    }

    // ---- facts (same "- line" format older versions saved) ----

    static List<String> notes(Context c) {
        List<String> out = new ArrayList<>();
        for (String line : prefs(c).getString("notes", "").split("\n")) {
            String s = line.startsWith("- ") ? line.substring(2).trim() : line.trim();
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    static void saveNotes(Context c, List<String> notes) {
        StringBuilder out = new StringBuilder();
        for (String n : notes) {
            String s = n.replace('\n', ' ').trim();
            if (!s.isEmpty()) out.append("\n- ").append(s);
        }
        prefs(c).edit().putString("notes", out.toString()).apply();
    }

    static void addNote(Context c, String note) {
        List<String> all = notes(c);
        for (String n : all) if (n.equalsIgnoreCase(note.trim())) return;
        all.add(note);
        saveNotes(c, all);
    }

    // ---- conversation history ----

    static synchronized JSONArray history(Context c) {
        try {
            return new JSONArray(prefs(c).getString("history", "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    static synchronized void addHistory(Context c, String asked, String answer) {
        if (!prefs(c).getBoolean("keep_history", true)) return;
        JSONArray all = history(c);
        all.put(new JSONArray().put(asked).put(answer));
        while (all.length() > HISTORY_LIMIT) all.remove(0);
        prefs(c).edit().putString("history", all.toString()).apply();
    }

    static synchronized void removeHistory(Context c, int index) {
        JSONArray all = history(c);
        all.remove(index);
        prefs(c).edit().putString("history", all.toString()).apply();
    }

    static synchronized void clearHistory(Context c) {
        prefs(c).edit().remove("history").apply();
    }

    // ---- tasks and reminders ----

    static final class Task {
        long id, due;
        String text;
        boolean done;
    }

    static synchronized List<Task> tasks(Context c) {
        List<Task> out = new ArrayList<>();
        try {
            JSONArray all = new JSONArray(prefs(c).getString("tasks", "[]"));
            for (int i = 0; i < all.length(); i++) {
                JSONObject o = all.getJSONObject(i);
                Task t = new Task();
                t.id = o.getLong("id");
                t.text = o.getString("text");
                t.due = o.optLong("due");
                t.done = o.optBoolean("done");
                out.add(t);
            }
        } catch (JSONException ignored) {}
        return out;
    }

    private static void write(Context c, List<Task> tasks) {
        JSONArray all = new JSONArray();
        try {
            for (Task t : tasks) all.put(new JSONObject().put("id", t.id).put("text", t.text)
                    .put("due", t.due).put("done", t.done));
        } catch (JSONException ignored) {}
        prefs(c).edit().putString("tasks", all.toString()).apply();
    }

    static synchronized Task addTask(Context c, String text, long due) {
        List<Task> all = tasks(c);
        Task t = new Task();
        t.id = System.currentTimeMillis();
        t.text = text.trim();
        t.due = due;
        all.add(t);
        write(c, all);
        schedule(c, t);
        return t;
    }

    static synchronized void setDone(Context c, long id, boolean done) {
        List<Task> all = tasks(c);
        for (Task t : all) if (t.id == id) { t.done = done; schedule(c, t); }
        write(c, all);
    }

    static synchronized void removeTask(Context c, long id) {
        List<Task> all = tasks(c);
        for (int i = all.size() - 1; i >= 0; i--) {
            Task t = all.get(i);
            if (t.id == id) { t.done = true; schedule(c, t); all.remove(i); }
        }
        write(c, all);
    }

    static String openTasks(Context c) {
        StringBuilder out = new StringBuilder();
        for (Task t : tasks(c)) {
            if (t.done) continue;
            out.append("\n- ").append(t.text);
            if (t.due > 0) out.append(" (").append(new java.util.Date(t.due)).append(')');
        }
        return out.length() == 0 ? "none" : out.toString();
    }

    /** Sets or cancels the reminder alarm. Android may deliver it a few minutes late. */
    static void schedule(Context c, Task t) {
        PendingIntent ring = PendingIntent.getBroadcast(c, (int) t.id,
                new Intent(c, Reminders.class).setData(android.net.Uri.parse("task:" + t.id))
                        .putExtra("text", t.text),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        AlarmManager alarms = c.getSystemService(AlarmManager.class);
        if (!t.done && t.due > System.currentTimeMillis())
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.due, ring);
        else alarms.cancel(ring);
    }
}
