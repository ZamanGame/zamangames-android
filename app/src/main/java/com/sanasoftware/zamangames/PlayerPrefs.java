package com.sanasoftware.zamangames;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Map;
import org.json.JSONObject;

/** Only :player writes this file. The main process sends global defaults in the launch Intent. */
final class PlayerPrefs {
    static final String NAME = "zaman_player_v1";
    static SharedPreferences get(Context c) { return c.getSharedPreferences(NAME, Context.MODE_PRIVATE); }
    static boolean globalDefault(String k) {
        return k.equals("quality") || k.equals("filter") || k.equals("battDefault") ||
            k.equals("padskin") || k.equals("fps") || k.equals("showFps") || k.equals("fpsCorner") || k.equals("autoresume");
    }
    static String snapshot(SharedPreferences main) {
        JSONObject j = new JSONObject();
        for (Map.Entry<String, ?> e : main.getAll().entrySet()) if (globalDefault(e.getKey())) {
            try { j.put(e.getKey(), e.getValue()); } catch (Exception ignored) { }
        }
        return j.toString();
    }
    static void put(SharedPreferences.Editor e, String k, Object v) {
        if (v instanceof String) e.putString(k, (String)v);
        else if (v instanceof Boolean) e.putBoolean(k, (Boolean)v);
        else if (v instanceof Integer) e.putInt(k, (Integer)v);
        else if (v instanceof Long) e.putLong(k, (Long)v);
        else if (v instanceof Float) e.putFloat(k, (Float)v);
    }
    static void initialize(Context c, String snapshot) {
        initialize(get(c), c.getSharedPreferences("zaman", Context.MODE_PRIVATE), snapshot);
    }
    static void initialize(SharedPreferences own, SharedPreferences legacy, String snapshot) {
        SharedPreferences.Editor e = own.edit();
        // Non-destructive one-time copy. Legacy file stays untouched and recoverable.
        if (!own.getBoolean("_migration_v1", false)) {
            for (Map.Entry<String, ?> x : legacy.getAll().entrySet()) {
                if (!own.contains(x.getKey())) put(e, x.getKey(), x.getValue());
            }
            e.putBoolean("_migration_v1", true);
        }
        try {
            JSONObject j = new JSONObject(snapshot == null ? "{}" : snapshot);
            java.util.Iterator<String> keys = j.keys();
            while (keys.hasNext()) { String k = keys.next(); if (globalDefault(k)) put(e, k, j.get(k)); }
        } catch (Exception ex) { ZgLog.w("settings", "global defaults import failed", ex); }
        e.apply();
    }
}
