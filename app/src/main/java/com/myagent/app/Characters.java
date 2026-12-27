package com.myagent.app;

import android.content.SharedPreferences;

/** The personalities the user can pick from. */
final class Characters {
    static final String[] NAMES = {"Assistant", "Mentor", "Best friend", "Apna banao"};
    private static final String[] STYLES = {
            "You are a sharp, polite assistant. Be brief and practical.",
            "You are a patient mentor. Encourage, explain the why, and be honest about mistakes.",
            "You are a cheerful best friend. Talk casually, joke lightly, and be honest.",
            "You are a warm companion."};

    static String prompt(SharedPreferences prefs) {
        int i = Math.max(0, Math.min(STYLES.length - 1, prefs.getInt("character", 0)));
        String extra = prefs.getString("style", "");
        return STYLES[i] + (extra.isEmpty() ? "" : " Speaking style the user asked for: " + extra);
    }
}
