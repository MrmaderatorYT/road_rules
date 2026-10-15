package com.ccs.road_test.practice;

import android.content.Context;
import android.content.SharedPreferences;

/** Saves acknowledged answers durably, including the original exam deadline. */
public final class SessionStore {
    private static final Object LOCK = new Object();
    private final SharedPreferences preferences;

    public SessionStore(Context context) {
        this(context.getApplicationContext().getSharedPreferences("pdr_preferences", Context.MODE_PRIVATE));
    }

    /** Allows isolated preference files in instrumented persistence tests. */
    SessionStore(SharedPreferences preferences) {
        this.preferences = preferences;
    }

    public PracticeSession load() {
        synchronized (LOCK) {
            return PracticeSession.fromJson(preferences.getString("session", ""));
        }
    }

    /** Call on a worker thread before acknowledging an answer in the UI. */
    public boolean save(PracticeSession session) {
        String snapshot = session == null ? "" : session.toJson();
        synchronized (LOCK) {
            return preferences.edit().putString("session", snapshot).commit();
        }
    }

    public boolean clear() {
        synchronized (LOCK) {
            return preferences.edit().remove("session").commit();
        }
    }
}
