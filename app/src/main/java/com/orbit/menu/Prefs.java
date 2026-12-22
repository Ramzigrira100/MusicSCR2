package com.orbit.menu;

import android.content.Context;
import android.content.SharedPreferences;

/** All Orbit Mod Menu settings, persisted locally. Nothing leaves the device. */
final class Prefs {
    static final String[] THEMES = {"Orbit", "Ember", "Aurora", "Violet"};
    // accent, accent2, background per theme
    static final int[][] THEME_COLORS = {
            {0xFF00E5FF, 0xFFFF00C8, 0xF20A0E1E},
            {0xFFFF9100, 0xFFFF1744, 0xF21A0D08},
            {0xFF00E676, 0xFF00B0FF, 0xF2061410},
            {0xFFB388FF, 0xFFFF4081, 0xF2120A24},
    };

    private final SharedPreferences sp;

    Prefs(Context c) {
        sp = c.getSharedPreferences("orbit", Context.MODE_PRIVATE);
    }

    int theme() { return clamp(sp.getInt("theme", 0), 0, THEMES.length - 1); }
    void theme(int v) { sp.edit().putInt("theme", clamp(v, 0, THEMES.length - 1)).apply(); }
    int accent() { return THEME_COLORS[theme()][0]; }
    int accent2() { return THEME_COLORS[theme()][1]; }
    int bg() { return THEME_COLORS[theme()][2]; }

    float scale() { return clampF(sp.getFloat("scale", 1f), 0.8f, 1.25f); }
    void scale(float v) { sp.edit().putFloat("scale", clampF(v, 0.8f, 1.25f)).apply(); }

    float opacity() { return clampF(sp.getFloat("opacity", 0.95f), 0.4f, 1f); }
    void opacity(float v) { sp.edit().putFloat("opacity", clampF(v, 0.4f, 1f)).apply(); }

    int buttonDp() { return clamp(sp.getInt("buttonDp", 58), 44, 84); }
    void buttonDp(int v) { sp.edit().putInt("buttonDp", clamp(v, 44, 84)).apply(); }

    int btnX() { return sp.getInt("btnX", 24); }
    int btnY() { return sp.getInt("btnY", 240); }
    void btnPos(int x, int y) { sp.edit().putInt("btnX", x).putInt("btnY", y).apply(); }

    int panelX() { return sp.getInt("panelX", 24); }
    int panelY() { return sp.getInt("panelY", 160); }
    void panelPos(int x, int y) { sp.edit().putInt("panelX", x).putInt("panelY", y).apply(); }

    boolean showFps() { return sp.getBoolean("showFps", true); }
    void showFps(boolean v) { sp.edit().putBoolean("showFps", v).apply(); }
    boolean showBattery() { return sp.getBoolean("showBattery", true); }
    void showBattery(boolean v) { sp.edit().putBoolean("showBattery", v).apply(); }
    boolean snapEdge() { return sp.getBoolean("snapEdge", true); }
    void snapEdge(boolean v) { sp.edit().putBoolean("snapEdge", v).apply(); }
    boolean askedOverlay() { return sp.getBoolean("askedOverlay", false); }
    void askedOverlay(boolean v) { sp.edit().putBoolean("askedOverlay", v).apply(); }

    String get(String key, String def) {
        String v = sp.getString(key, def);
        return v == null ? def : v;
    }

    void put(String key, String value) {
        sp.edit().putString(key, value == null ? "" : value).apply();
    }

    /** Save current look as a named profile slot (1..3). */
    void saveProfile(int slot) {
        sp.edit()
                .putInt("p" + slot + "theme", theme())
                .putFloat("p" + slot + "scale", scale())
                .putFloat("p" + slot + "opacity", opacity())
                .putInt("p" + slot + "buttonDp", buttonDp())
                .putBoolean("p" + slot + "set", true)
                .apply();
    }

    boolean hasProfile(int slot) { return sp.getBoolean("p" + slot + "set", false); }

    void loadProfile(int slot) {
        if (!hasProfile(slot)) return;
        theme(sp.getInt("p" + slot + "theme", 0));
        scale(sp.getFloat("p" + slot + "scale", 1f));
        opacity(sp.getFloat("p" + slot + "opacity", 0.95f));
        buttonDp(sp.getInt("p" + slot + "buttonDp", 58));
    }

    static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
    static float clampF(float v, float lo, float hi) {
        if (Float.isNaN(v)) return lo;
        return Math.max(lo, Math.min(hi, v));
    }
}
