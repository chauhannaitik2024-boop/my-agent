package com.myagent.app;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Simple commands that work instantly, without internet. Only whole sentences match;
 * anything else goes to Gemini.
 */
final class LocalIntents {
    private static final String DO = "( karo| kar do| kardo| करो| कर दो)?";
    private static final Pattern TORCH = Pattern.compile(
            "(?:torch|flashlight|टॉर्च) (on|off|chalu|band|चालू|बंद|ऑन|ऑफ)" + DO);
    private static final Pattern VOLUME = Pattern.compile(
            "(?:volume|awaaz|आवाज़|आवाज|वॉल्यूम) (up|down|mute|badhao|kam|बढ़ाओ|कम)" + DO);
    private static final Pattern TIMER = Pattern.compile(
            "(\\d{1,3}) (second|seconds|sec|minute|minutes|min|मिनट|सेकंड)(?: ka| का)? (?:timer|टाइमर)(?: lagao| laga do| लगाओ| लगा दो)?");
    private static final Pattern TASK = Pattern.compile(
            "(?:add task|new task|task add karo|task likho|note likho|नोट लिखो)[: ]+(.+)");
    private static final Pattern BATTERY = Pattern.compile(
            "(?:battery|बैटरी) (?:kitni hai|kitni bachi hai|level|कितनी है)");
    private static final Pattern OPEN = Pattern.compile(
            "(?:open (.+)|(.+?) (?:kholo|khol do|open karo|खोलो|खोल दो))");

    /** Returns {kind, argument}, or null when Gemini should handle it. */
    static String[] parse(String said) {
        String s = said.toLowerCase(Locale.ROOT).replaceAll("[.!?।,]", "").replaceAll("\\s+", " ").trim();
        Matcher m = TORCH.matcher(s);
        if (m.matches()) return new String[]{"torch", m.group(1).matches("on|chalu|चालू|ऑन") ? "on" : "off"};
        m = VOLUME.matcher(s);
        if (m.matches()) {
            String how = m.group(1);
            return new String[]{"volume", how.equals("mute") ? "mute"
                    : how.matches("up|badhao|बढ़ाओ") ? "up" : "down"};
        }
        m = TIMER.matcher(s);
        if (m.matches()) {
            boolean seconds = m.group(2).startsWith("s") || m.group(2).equals("सेकंड");
            return new String[]{"timer", String.valueOf(Integer.parseInt(m.group(1)) * (seconds ? 1 : 60))};
        }
        m = TASK.matcher(s);
        if (m.matches()) return new String[]{"task", m.group(1).trim()};
        if (BATTERY.matcher(s).matches()) return new String[]{"battery", ""};
        m = OPEN.matcher(s);
        if (m.matches()) {
            String app = m.group(1) != null ? m.group(1) : m.group(2);
            // Longer requests and settings screens need real understanding.
            if (app.split(" ").length <= 2 && !app.matches(".*(settings|file|link|यह|ye).*"))
                return new String[]{"open", app};
        }
        return null;
    }
}
