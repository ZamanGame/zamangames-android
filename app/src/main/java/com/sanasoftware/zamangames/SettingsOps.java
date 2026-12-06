package com.sanasoftware.zamangames;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;

/** Proof that player settings survive process death. After every menu save the per-game and per-system keys are written to a small journal file
 *  (synchronously, fsync). At the next player start the journal is compared with the real preferences file and the result is logged as
 *  settings_operation lines. No credentials or tokens are ever stored here. */
final class SettingsOps {
    static final int SCHEMA = 1;
    private static final String[] PREFIXES = {"gq_", "gf_", "orient_", "noprof_", "batt_", "gmode_", "padmode_", "padmap_", "ps2", "showPerf", "pictureShape", "padHaptics"};
    private SettingsOps() { }

    static boolean tracked(String k) { for (String p : PREFIXES) if (k.startsWith(p)) return true; return false; }
    private static File journal(Context c) { return new File(c.getFilesDir(), "settings-journal.txt"); }

    static Map<String, String> snapshot(SharedPreferences sp) {
        Map<String, String> m = new TreeMap<>();
        for (Map.Entry<String, ?> e : sp.getAll().entrySet()) if (tracked(e.getKey())) m.put(e.getKey(), String.valueOf(e.getValue()));
        return m;
    }

    static void writeJournal(File f, Map<String, String> m) throws java.io.IOException {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : m.entrySet()) b.append(e.getKey().replace('\t', ' ').replace('\n', ' ')).append('\t').append(e.getValue().replace('\t', ' ').replace('\n', ' ')).append('\n');
        File t = new File(f.getPath() + ".tmp");
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(t)) { o.write(b.toString().getBytes(StandardCharsets.UTF_8)); o.getFD().sync(); }
        if (!t.renameTo(f)) throw new java.io.IOException("rename");
    }

    /** Number of journal keys that are missing or different in {@code now}. */
    static int mismatches(File f, Map<String, String> now) throws java.io.IOException {
        int bad = 0;
        for (String line : new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).split("\n")) {
            int i = line.indexOf('\t'); if (i < 1) continue;
            String cur = now.get(line.substring(0, i));
            if (cur == null || !cur.replace('\t', ' ').replace('\n', ' ').equals(line.substring(i + 1))) bad++;
        }
        return bad;
    }

    /** Writes the current state of the tracked keys and logs the operation. Call after the preference edit was committed. */
    static void record(Context c, SharedPreferences sp, String gameId, String key, String value, boolean committed, String source) {
        try {
            Map<String, String> m = snapshot(sp);
            writeJournal(journal(c), m);
            ZgLog.w("settings", "settings_operation op=save game_id=" + gameId + " key=" + key + " value=" + (value.length() > 40 ? value.substring(0, 40) : value) + " source=" + source + " schema=" + SCHEMA + " committed=" + committed + " journal_keys=" + m.size());
        } catch (Throwable e) { ZgLog.w("settings", "settings_operation op=save game_id=" + gameId + " key=" + key + " success=false error=" + e.getClass().getSimpleName() + ": " + e.getMessage()); }
    }

    /** Compares the journal of the previous session with the preferences file now. Logs ok=true, or every key that is missing or different. */
    static void verify(Context c, SharedPreferences sp) {
        try {
            File f = journal(c);
            if (!f.isFile()) { ZgLog.w("settings", "settings_operation op=verify journal=none schema=" + SCHEMA); return; }
            String all = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            Map<String, String> now = snapshot(sp);
            int n = 0, bad = 0;
            for (String line : all.split("\n")) {
                int i = line.indexOf('\t'); if (i < 1) continue;
                String k = line.substring(0, i), v = line.substring(i + 1); n++;
                String cur = now.get(k);
                if (cur == null || !cur.replace('\t', ' ').replace('\n', ' ').equals(v)) { bad++; if (bad <= 8) ZgLog.w("settings", "settings_operation op=verify key=" + k + " success=false expected=" + (v.length() > 40 ? v.substring(0, 40) : v) + " found=" + (cur == null ? "<missing>" : (cur.length() > 40 ? cur.substring(0, 40) : cur))); }
            }
            ZgLog.w("settings", "settings_operation op=verify journal_keys=" + n + " mismatches=" + bad + " success=" + (bad == 0) + " schema=" + SCHEMA);
        } catch (Throwable e) { ZgLog.w("settings", "settings_operation op=verify success=false error=" + e.getClass().getSimpleName()); }
    }
}
