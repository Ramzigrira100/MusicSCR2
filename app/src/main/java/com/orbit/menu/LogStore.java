package com.orbit.menu;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Small local event log, capped, stored only on this device. */
final class LogStore {
    private static final int MAX = 60;
    private final SharedPreferences sp;

    LogStore(Context c) {
        sp = c.getSharedPreferences("orbit_log", Context.MODE_PRIVATE);
    }

    synchronized void add(String msg) {
        String stamp = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        List<String> lines = lines();
        lines.add(0, stamp + "  " + msg);
        while (lines.size() > MAX) lines.remove(lines.size() - 1);
        StringBuilder sb = new StringBuilder();
        for (String l : lines) sb.append(l.replace('\n', ' ')).append('\n');
        sp.edit().putString("lines", sb.toString()).apply();
    }

    synchronized List<String> lines() {
        String raw = sp.getString("lines", "");
        List<String> out = new ArrayList<>();
        if (raw != null) {
            for (String l : raw.split("\n")) if (!l.trim().isEmpty()) out.add(l);
        }
        return out;
    }

    synchronized void clear() { sp.edit().remove("lines").apply(); }
}
