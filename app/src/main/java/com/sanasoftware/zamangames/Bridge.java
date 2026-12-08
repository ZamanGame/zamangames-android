package com.sanasoftware.zamangames;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;

/**
 * The only door between the web UI and Android. Every method returns a JSON string.
 * Decisions (tier, which core, intent shape) live in the JS files under assets/www/core;
 * this class only reads device facts and does the Android calls.
 */
public class Bridge {
    private static final String[] RA_PACKAGES = {"com.retroarch.aarch64", "com.retroarch", "com.retroarch.ra32"};
    private static final int MAX_FILES = 3000;
    private static final int MAX_DEPTH = 4;

    private final Activity activity;
    private final WebView web;
    private static final String PREF_TREE = "tree";
    private final java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newSingleThreadExecutor();
    private volatile int scanGen = 0;
    private volatile java.util.Set<String> exts = new java.util.HashSet<>();

    Bridge(Activity a, WebView w) { activity = a; web = w; }

    // ---- device facts (input of capability.js) ----
    @JavascriptInterface
    public String getDeviceInfo() {
        try {
            ActivityManager am = (ActivityManager) activity.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            JSONObject o = new JSONObject();
            o.put("sdk", Build.VERSION.SDK_INT);
            o.put("ramMb", (int) (mi.totalMem / (1024 * 1024)));
            o.put("cores", Runtime.getRuntime().availableProcessors());
            o.put("maxMhz", maxCpuMhz());
            o.put("is64", Build.SUPPORTED_64_BIT_ABIS != null && Build.SUPPORTED_64_BIT_ABIS.length > 0);
            o.put("model", Build.MANUFACTURER + " " + Build.MODEL);
            o.put("release", Build.VERSION.RELEASE);
            return o.toString();
        } catch (JSONException e) { return "{}"; }
    }

    /** Highest core clock in MHz from sysfs. 0 if Android does not let us read it. */
    private int maxCpuMhz() {
        int best = 0;
        for (int i = 0; i < 16; i++) {
            File f = new File("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq");
            if (!f.canRead()) continue;
            try (java.util.Scanner sc = new java.util.Scanner(f)) {
                if (sc.hasNextLong()) best = Math.max(best, (int) (sc.nextLong() / 1000L));
            } catch (Exception ignored) { ZgLog.w("bridge", "ignored error at line 70", ignored); }
        }
        return best;
    }

    // ---- RetroArch detection ----
    @JavascriptInterface
    public String getInstalledRetroArch() {
        JSONArray arr = new JSONArray();
        PackageManager pm = activity.getPackageManager();
        for (String p : RA_PACKAGES) {
            try { pm.getPackageInfo(p, 0); arr.put(p); } catch (PackageManager.NameNotFoundException ignored) { }
        }
        return arr.toString();
    }

    /** Opens the Play Store page of the given RetroArch package (only our known names). */
    @JavascriptInterface
    public boolean openStore(String pkg) {
        boolean known = false;
        for (String p : RA_PACKAGES) if (p.equals(pkg)) known = true;
        if (!known) return false;
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg)));
            return true;
        } catch (ActivityNotFoundException e) {
            try {
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + pkg)));
                return true;
            } catch (ActivityNotFoundException e2) { return false; }
        }
    }

    /** Opens one of our verified RetroArch pages in the browser. Any other address is refused. */
    private static final String[] ALLOWED_URLS = {
        "https://www.retroarch.com/?page=platforms",
        "https://f-droid.org/packages/com.retroarch/",
        "https://docs.libretro.com/guides/install-android/",
        "https://github.com/ZamanGame/zamangames-releases/releases",
        // free/homebrew source pages the library's "حمّل" opens for systems with no direct link (kept in step with HOMEBREW in features/library.js, checked by test/library.test.js)
        "https://github.com/retrobrews/nes-games",
        "https://github.com/retrobrews/snes-games",
        "https://github.com/retrobrews/md-games",
        "https://github.com/retrobrews/gba-games",
        "https://github.com/retrobrews/gbc-games",
        "https://github.com/retrobrews/sms-games",
        "https://github.com/retrobrews/atari2600-games",
        "https://hh.gbdev.io",
        "https://n64brew.dev/wiki/Homebrew_Projects",
        "https://www.gamebrew.org/wiki/List_of_DS_homebrew_games",
        "https://dreamcast.wiki/Freeware_homebrew_games"
    };

    @JavascriptInterface
    public boolean openUrl(String url) {
        boolean ok = false;
        for (String u : ALLOWED_URLS) if (u.equals(url)) ok = true;
        // the user's own site only (https, no spaces, no credentials in the address)
        if (url != null && url.startsWith("https://zamangame.github.io/") && url.length() < 300 && !url.matches(".*[\\s@\\\\].*")) ok = true;
        // PS2 games (shown only, this app does not run them): a Google search limited to the user's chosen page, opened in the browser. The user downloads by hand.
        if (url != null && (url.startsWith("https://www.google.com/search?q=site%3Achdstation.com%2F") || url.startsWith("https://chdstation.com/")) && url.length() < 300 && !url.matches(".*[\\s@\\\\].*")) ok = true;
        if (!ok) return false;
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            return true;
        } catch (ActivityNotFoundException e) { return false; }
    }

    // ---- folder picking (system picker, no storage permission) ----
    /** The JS side tells us which file extensions count as games, so the 3000-entry cap only counts real candidates. */
    @JavascriptInterface
    public void setExtensions(String csv) {
        java.util.HashSet<String> set = new java.util.HashSet<>();
        if (csv != null) for (String e : csv.split(",")) { e = e.trim().toLowerCase(java.util.Locale.ROOT); if (!e.isEmpty()) set.add(e); }
        exts = set;
    }


    // ---- automatic folders: /storage/emulated/0/ZamanGames/<System> (all-files access; the picker stays as a fallback) ----
    static final String[] SYSTEM_DIRS = {"NES", "SNES", "GB", "GBC", "GBA", "Genesis", "MasterSystem", "Atari", "PS1", "PSP", "N64", "NDS", "Dreamcast"};
    static final String DIRECT = "direct";
    static final int REQ_LEGACY_STORAGE = 4102;

    boolean hasAllFiles() {
        if (Build.VERSION.SDK_INT >= 30) return android.os.Environment.isExternalStorageManager();
        return activity.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    @JavascriptInterface
    public boolean hasAutoAccess() { return hasAllFiles(); }

    /** Opens the system's one all-files switch for this app (Android 11+), or the normal storage prompt (Android 10). */
    @JavascriptInterface
    public boolean isPlay() { return BuildConfig.PLAY; }

    @JavascriptInterface
    public void requestAutoAccess() {
        if (BuildConfig.PLAY) return;
        try {
            ZgLog.w("storage", "request all-files access api=" + Build.VERSION.SDK_INT);
            if (Build.VERSION.SDK_INT >= 30) {
                Intent i = new Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + activity.getPackageName()));
                try { activity.startActivity(i); }
                catch (ActivityNotFoundException e) { activity.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)); }
            } else {
                activity.requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_LEGACY_STORAGE);
            }
        } catch (Exception e) { ZgLog.w("storage", "request failed", e); emit("folder", "{\"ok\":false,\"error\":\"no_access\"}"); }
    }

    /** Creates ZamanGames and one English-named folder per system (PS2 too, only to keep games in), a small README in each so file managers list it, and asks the media scanner to index them. */
    @JavascriptInterface
    public String ensureFolders() {
        try {
            File root = new File(android.os.Environment.getExternalStorageDirectory(), "ZamanGames");
            root.mkdirs();
            JSONArray fl = new JSONArray();
            java.util.List<String> scan = new java.util.ArrayList<>();
            scan.add(root.getAbsolutePath());
            java.util.List<String> dirs = new java.util.ArrayList<>(java.util.Arrays.asList(SYSTEM_DIRS)); dirs.add("PS2");
            for (String d : dirs) {
                File f = new File(root, d); f.mkdirs();
                File rd = new File(f, "README.txt");
                try { if (f.isDirectory() && !rd.exists()) java.nio.file.Files.write(rd.toPath(), ("ضع ألعاب " + d + " في الفولدر ده. Put your " + d + " games in this folder.\n").getBytes(StandardCharsets.UTF_8)); } catch (Exception ignored) { }
                fl.put(new JSONObject().put("dir", d).put("path", f.getAbsolutePath()).put("exists", f.isDirectory()));
                scan.add(f.getAbsolutePath()); if (rd.exists()) scan.add(rd.getAbsolutePath());
            }
            try { android.media.MediaScannerConnection.scanFile(activity, scan.toArray(new String[0]), null, null); } catch (Exception ignored) { ZgLog.w("bridge", "ignored error at line 181", ignored); }
            return root.isDirectory() ? new JSONObject().put("ok", true).put("root", root.getAbsolutePath()).put("folders", fl).toString() : "{\"ok\":false,\"error\":\"mkdir_failed\"}";
        } catch (Exception e) { return fail("mkdir_failed", e); }
    }

    private volatile int scanDirs = 0; private volatile long scanTickAt = 0;
    /** Progress while folders are listed: how many folders looked at and how many game files found so far (the total is not known up front). */
    private void scanTick(JSONArray out) {
        scanDirs++;
        long now = System.currentTimeMillis();
        if (now - scanTickAt > 300) { scanTickAt = now; emit("scanprog", "{\"dirs\":" + scanDirs + ",\"games\":" + out.length() + "}"); }
    }

    private void scanDirectAsync() {
        final int gen = ++scanGen; scanDirs = 0;
        emit("scanning", "{}");
        pool.execute(() -> {
            try {
                File root = new File(android.os.Environment.getExternalStorageDirectory(), "ZamanGames");
                JSONArray files = new JSONArray();
                boolean[] truncated = {false};
                walkDirect(root, 0, files, truncated, gen);
                if (gen != scanGen) return;
                JSONObject o = new JSONObject();
                o.put("ok", true); o.put("rootPath", root.getAbsolutePath()); o.put("removable", false);
                o.put("truncated", truncated[0]); o.put("files", files); o.put("auto", true);
                java.nio.file.Files.write(cacheFile().toPath(), o.put("tree", DIRECT).toString().getBytes(StandardCharsets.UTF_8));
                emit("folder", o.toString());
            } catch (Exception e) { emit("folder", fail("list_failed", e)); }
        });
    }

    private void walkDirect(File dir, int depth, JSONArray out, boolean[] truncated, int gen) throws JSONException {
        if (depth > MAX_DEPTH || truncated[0] || gen != scanGen) return;
        scanTick(out);
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (gen != scanGen) return;
            if (f.isDirectory()) { walkDirect(f, depth + 1, out, truncated, gen); if (truncated[0]) return; }
            else if (isCandidate(f.getName())) {
                if (out.length() >= MAX_FILES) { truncated[0] = true; return; }
                JSONObject j = new JSONObject();
                j.put("name", f.getName()); j.put("path", f.getAbsolutePath()); j.put("size", f.length());
                out.put(j);
            }
        }
    }

    /** Called when the app comes back from the system switch. Returns true when access is now on and a scan started. */
    @JavascriptInterface
    public boolean autoStart() {
        if (!hasAllFiles()) return false;
        ensureFolders();
        prefs().edit().remove(PREF_TREE).putBoolean("auto", true).apply();
        scanDirectAsync();
        return true;
    }

    @JavascriptInterface
    public void pickFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        activity.startActivityForResult(i, MainActivity.REQ_PICK_FOLDER);
    }

    void onFolderPicked(Uri tree) {
        if (tree == null) { emit("folder", "{\"ok\":false,\"error\":\"cancelled\"}"); return; }
        try {
            activity.getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) { ZgLog.w("bridge", "ignored error at line 242", ignored); }
        prefs().edit().putString(PREF_TREE, tree.toString()).apply();
        scanAsync(tree);
    }

    /**
     * Called once at start. Returns the cached list (instantly) when the saved folder is still allowed, and
     * starts a fresh scan in the background; the result arrives as a "folder" event.
     */
    @JavascriptInterface
    public String startRefresh() {
        if (hasAllFiles() && autoStart()) {
            try {
                File f = cacheFile();
                if (f.exists() && f.length() < 4_000_000) {
                    JSONObject o = new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                    if (DIRECT.equals(o.optString("tree"))) { o.put("cached", true); return o.toString(); }
                }
            } catch (Exception ignored) { ZgLog.w("bridge", "ignored error at line 260", ignored); }
            return "{\"ok\":false,\"error\":\"no_cache\"}";
        }
        String saved = prefs().getString(PREF_TREE, null);
        if (saved == null) return "{\"ok\":false,\"error\":\"no_folder\"}";
        Uri tree = Uri.parse(saved);
        if (!stillPermitted(tree)) {
            prefs().edit().remove(PREF_TREE).apply();
            cacheFile().delete();
            return "{\"ok\":false,\"error\":\"folder_denied\"}";
        }
        scanAsync(tree);
        try {
            File f = cacheFile();
            if (f.exists() && f.length() < 4_000_000) {
                String json = new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                JSONObject o = new JSONObject(json);
                if (saved.equals(o.optString("tree"))) { o.put("cached", true); return o.toString(); }
            }
        } catch (Exception ignored) { ZgLog.w("bridge", "ignored error at line 279", ignored); }
        return "{\"ok\":false,\"error\":\"no_cache\"}";
    }

    private boolean stillPermitted(Uri tree) {
        for (android.content.UriPermission p : activity.getContentResolver().getPersistedUriPermissions())
            if (p.getUri().equals(tree) && p.isReadPermission()) return true;
        return false;
    }

    private void scanAsync(final Uri tree) {
        final int gen = ++scanGen; scanDirs = 0;
        emit("scanning", "{}");
        pool.execute(() -> {
            String json = listFolder(tree, gen);
            if (json == null || gen != scanGen) return;            // a newer scan replaced this one
            try {
                JSONObject o = new JSONObject(json);
                if (o.optBoolean("ok")) {
                    o.put("tree", tree.toString());
                    java.nio.file.Files.write(cacheFile().toPath(), o.toString().getBytes(StandardCharsets.UTF_8));
                }
            } catch (Exception ignored) { ZgLog.w("bridge", "ignored error at line 301", ignored); }
            emit("folder", json);
        });
    }

    /** First start after an install attempt: says whether the installed version is the one the update aimed at. */
    static void confirmPendingUpdate(Context c) {
        try {
            android.content.SharedPreferences p = c.getSharedPreferences("zaman", Context.MODE_PRIVATE);
            int want = p.getInt("updPendingCode", 0); if (want == 0) return;
            int have = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
            ZgLog.w("update", "UPDATE_VERSION_CONFIRMED tx=" + p.getString("updPendingTx", "") + " from_code=" + p.getInt("updFromCode", 0) + " target_code=" + want + " installed_code=" + have + " success=" + (have >= want));
            p.edit().remove("updPendingCode").remove("updPendingTx").remove("updFromCode").commit();
        } catch (Throwable e) { ZgLog.w("update", "confirm failed: " + e.getClass().getSimpleName()); }
    }

    private android.content.SharedPreferences prefs() { return activity.getSharedPreferences("zaman", Context.MODE_PRIVATE); }
    private File cacheFile() { return new File(activity.getFilesDir(), "list-cache.json"); }

    /** Runs on the background thread. Returns null when a newer scan has started. */
    private String listFolder(Uri tree, int gen) {
        try {
            String rootId = DocumentsContract.getTreeDocumentId(tree);
            String rootPath = docIdToPath(rootId);
            if (rootPath == null) return "{\"ok\":false,\"error\":\"unmappable_folder\"}";
            JSONArray files = new JSONArray();
            boolean[] truncated = {false};
            walk(tree, rootId, 0, files, truncated, gen);
            if (gen != scanGen) return null;
            JSONObject o = new JSONObject();
            o.put("ok", true);
            o.put("rootPath", rootPath);
            o.put("removable", !rootPath.startsWith("/storage/emulated/"));
            o.put("truncated", truncated[0]);
            o.put("files", files);
            return o.toString();
        } catch (SecurityException e) {
            prefs().edit().remove(PREF_TREE).apply();
            return fail("folder_denied", e);
        } catch (Exception e) {
            return fail("list_failed", e);
        }
    }

    private void walk(Uri tree, String docId, int depth, JSONArray out, boolean[] truncated, int gen) throws JSONException {
        if (depth > MAX_DEPTH || truncated[0] || gen != scanGen) return;
        scanTick(out);
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
        String[] cols = {DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE};
        try (Cursor c = activity.getContentResolver().query(children, cols, null, null, null)) {
            if (c == null) return;
            while (c.moveToNext()) {
                if (gen != scanGen) return;
                String id = c.getString(0), name = c.getString(1), mime = c.getString(2);
                if (id == null || name == null) continue;
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    walk(tree, id, depth + 1, out, truncated, gen);
                    if (truncated[0]) return;
                } else if (isCandidate(name)) {
                    if (out.length() >= MAX_FILES) { truncated[0] = true; return; }
                    String path = docIdToPath(id);
                    if (path == null) continue;
                    JSONObject f = new JSONObject();
                    f.put("name", name);
                    f.put("path", path);
                    f.put("size", c.isNull(3) ? -1 : c.getLong(3));
                    out.put(f);
                }
            }
        }
    }

    private boolean isCandidate(String name) {
        if (exts.isEmpty()) return true;
        int i = name.lastIndexOf('.');
        return i >= 0 && exts.contains(name.substring(i + 1).toLowerCase(java.util.Locale.ROOT));
    }

    /**
     * "primary:Games/x" -> /storage/emulated/0/Games/x ; "1A2B-3C4D:x" -> /storage/1A2B-3C4D/x ; "raw:/abs/x" -> /abs/x.
     * Anything else (cloud providers, "msf:123", Downloads ids) cannot be turned into a path RetroArch can open: null.
     */
    static String docIdToPath(String docId) {
        if (docId == null) return null;
        if (docId.startsWith("raw:")) { String p = docId.substring(4); return p.startsWith("/") && !p.contains("..") ? p : null; }
        int i = docId.indexOf(':');
        if (i < 0) return null;
        String vol = docId.substring(0, i), rest = docId.substring(i + 1);
        if (rest.contains("..")) return null;
        String base;
        if ("primary".equals(vol)) base = "/storage/emulated/0";
        else if (vol.matches("[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}")) base = "/storage/" + vol;
        else return null;
        return rest.isEmpty() ? base : base + "/" + rest;
    }

    /** Copies text to the clipboard (used by "copy problem details"). */
    @JavascriptInterface
    public boolean copyText(final String text) {
        if (text == null || text.length() > 8000) return false;
        activity.runOnUiThread(() -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("Zaman Games", text));
        });
        return true;
    }

    /** Diagnostics consent: "yes" / "no" / "" (not asked). enabled = what is effective now (test builds default on). */
    @JavascriptInterface
    public String diagState() { return Diag.choice(activity) + "|" + (Diag.enabled(activity) ? "on" : "off") + "|" + (Diag.isTestBuild() ? "test" : "public"); }

    @JavascriptInterface
    public void setDiag(boolean on) { Diag.setChoice(activity, on); if (on) Diag.flush(activity); }

    /** Writes the full log (header, summary of the latest crash/exit lines, then everything) to a .txt file and shares it as an attachment. */
    @JavascriptInterface
    public boolean shareLogFile() {
        try {
            String all = ZgLog.readAll(activity);
            StringBuilder sum = new StringBuilder();
            java.util.ArrayDeque<String> hit = new java.util.ArrayDeque<>();
            for (String l : all.split("\n")) if (l.contains(" EXIT ") || l.contains(" NATIVE ") || l.contains(" CRASH") || l.contains(" TOMB ") || l.contains(" ANR ")) { hit.add(l.length() > 300 ? l.substring(0, 300) : l); if (hit.size() > 15) hit.removeFirst(); }
            for (String l : hit) sum.append(l).append('\n');
            String head = "Zaman Games " + getVersion() + " (vc " + vcode() + ") | Android " + android.os.Build.VERSION.RELEASE + " (API " + android.os.Build.VERSION.SDK_INT + ") | "
                + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + " | abi " + android.os.Build.SUPPORTED_ABIS[0] + "\n";
            String text = head + "\n== آخر حالات الخروج/الكراش ==\n" + (sum.length() == 0 ? "(مفيش)\n" : sum.toString()) + "\n== السجل الكامل ==\n" + all;
            File dir = new File(activity.getCacheDir(), "updates"); dir.mkdirs();
            final File f = new File(dir, "zaman-games-log.txt");
            java.nio.file.Files.write(f.toPath(), text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            activity.runOnUiThread(() -> {
                try {
                    Uri u = androidx.core.content.FileProvider.getUriForFile(activity, "com.sanasoftware.zamangames.fileprovider", f);
                    Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, u).putExtra(Intent.EXTRA_SUBJECT, "Zaman Games log").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    activity.startActivity(Intent.createChooser(i, "ابعت السجل").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                } catch (Exception e) { ZgLog.w("log", "share failed", e); }
            });
            return true;
        } catch (Exception e) { ZgLog.w("log", "share file failed", e); return false; }
    }

    // ---- update notice (manifest.json of ZamanGame/zamangames-releases; cores stay inside the APK) ----
    private volatile String updateUrl, updateSha = "";
    private volatile String updTx = "", lastChk = "";
    private volatile int updCode = 0;
    private volatile int lastProgBucket = -1;
    /** One structured line per step of the update transaction (check, compare, download, hash, package, signer, install, confirm). */
    private void utx(String ev, String kv) { ZgLog.w("update", ev + " tx=" + updTx + " " + kv); }
    private static String shortHex(String h) { return h == null ? "" : (h.length() > 12 ? h.substring(0, 12) : h); }
    private final java.util.concurrent.atomic.AtomicBoolean updating = new java.util.concurrent.atomic.AtomicBoolean(false);

    /** Last known manifest is kept this long, so a slow network never means a missed update. */
    private static final long UPDATE_CACHE_MAX_AGE_MS = 7L * 24 * 3600 * 1000;

    /** Checks at most every 45 seconds unless force. Two short attempts, then the last known manifest. The result arrives as an "update" event. */
    @JavascriptInterface
    public void checkUpdate(final boolean force) {
        if (BuildConfig.PLAY) return;   // Play updates come from Play
        final android.content.SharedPreferences p = prefs();
        long last = p.getLong("updLast", 0);
        if (!force && System.currentTimeMillis() - last < 45L * 1000) return;   // m47: was 30 min, which made the 2-minute timer and the resume check do nothing
        pool.execute(() -> {
            final long tChk = System.currentTimeMillis();
            String bodyTxt = null; int attempt = 0; boolean fromCache = false;
            for (attempt = 1; attempt <= 2 && bodyTxt == null; attempt++) {
                bodyTxt = UpdateCheck.fetch(attempt == 1 ? 2500 : 4000);   // 2.5 s, then one retry at 4 s; fast host then GitHub inside each attempt
            }
            final long ms = System.currentTimeMillis() - tChk;
            if (bodyTxt == null) {
                String cachedBody = p.getString("updManifest", "");
                long cachedAt = p.getLong("updManifestAt", 0);
                long age = System.currentTimeMillis() - cachedAt;
                if (!cachedBody.isEmpty() && cachedAt > 0 && age >= 0 && age < UPDATE_CACHE_MAX_AGE_MS) {
                    bodyTxt = cachedBody; fromCache = true;
                    utx("UPDATE_METADATA_CACHED", "age_ms=" + age + " attempts=" + (attempt - 1) + " ms=" + ms);
                } else {
                    ZgLog.w("update", "check failed: no manifest after " + (attempt - 1) + " attempts");
                    utx("UPDATE_CHECK_FAILED", "attempts=" + (attempt - 1) + " ms=" + ms + " cache_age_ms=" + (cachedAt == 0 ? -1 : age));
                    emit("update", "{\"newer\":false,\"checked\":false}");
                    return;
                }
            } else {
                p.edit().putString("updManifest", bodyTxt).putLong("updManifestAt", System.currentTimeMillis()).apply();
            }
            try {
                int code = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionCode;
                JSONObject r = UpdateCheck.parse(bodyTxt, code);
                try {
                    // The same rows the on-demand install shows: a core downloading in the background reports real bytes.
                    final long[] coreLast = {0};
                    CoreStore.syncRemote(activity.getApplicationContext(), new CoreStore.SyncSink() {
                        public void on(String core, long done, long total) { long now = System.currentTimeMillis(); if (now - coreLast[0] > 300) { coreLast[0] = now; emit("core", coreEv(core, "progress", done, total, null)); } }
                        public void done(String core, boolean ok, String code) { emit("core", coreEv(core, ok ? "done" : "error", 0, 0, code)); }
                    });
                } catch (Exception ignored) { }
                p.edit().putLong("updLast", System.currentTimeMillis()).apply();
                if (r.optBoolean("newer")) {
                    updateUrl = r.optString("url"); updateSha = r.optString("sha256", "");
                    if (r.optInt("code") != updCode || updTx.isEmpty()) { updCode = r.optInt("code"); updTx = Long.toHexString(System.nanoTime() & 0xffffffffL); }
                }
                String sg = code + "|" + r.optInt("code") + "|" + r.optBoolean("newer");
                if (!sg.equals(lastChk)) {
                    lastChk = sg;
                    utx("UPDATE_METADATA_RECEIVED", "http=200 bytes=" + bodyTxt.length() + " ms=" + ms + " success=true source=" + (fromCache ? "cache" : "network") + " attempt=" + (fromCache ? 0 : (attempt - 1)) + (fromCache ? "" : " host=" + UpdateCheck.lastHost));
                    utx("UPDATE_VERSION_COMPARE", "installed_code=" + code + " remote_code=" + r.optInt("code") + " remote_name=" + r.optString("name") + " newer=" + r.optBoolean("newer") + " sha_in_manifest=" + (updateSha.length() == 64) + " url_host=" + (updateUrl == null ? "" : Uri.parse(updateUrl).getHost()));
                }
                r.put("checked", true);
                emit("update", r.toString());
            } catch (Exception e) {
                ZgLog.w("update", "check failed: " + e.getClass().getSimpleName());
                String sg = "exc" + e.getClass().getSimpleName(); if (!sg.equals(lastChk)) { lastChk = sg; utx("UPDATE_CHECK_FAILED", "exc=" + e.getClass().getName() + " msg=" + String.valueOf(e.getMessage())); }
                emit("update", "{\"newer\":false,\"checked\":false}");
            }
        });
    }

    /** The page showed the update prompt: record that version so the background notification does not repeat it. */
    @JavascriptInterface
    public void updateAnnounced(int code) { ZgUpdateNotify.markAnnounced(activity, code); }

    @JavascriptInterface
    public boolean openUpdate() {
        if (BuildConfig.PLAY) return false;
        String u = updateUrl;
        if (u == null || !u.startsWith(UpdateCheck.URL_PREFIX)) return false;
        try { activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u))); return true; } catch (Exception e) { return false; }
    }

    // ---- in-app update: download with progress, check sha256 from the manifest, open the Android installer (m39) ----
    private File updateFile() { File d = new File(activity.getCacheDir(), "updates"); d.mkdirs(); return new File(d, "zamangames-update.apk"); }
    private void upd(String json) {
        try {
            JSONObject j = new JSONObject(json); String st = j.optString("state");
            if ("progress".equals(st)) { long t = j.optLong("total"), d = j.optLong("done"); int b = t > 0 ? (int) (d * 4 / t) : 0; if (b != lastProgBucket) { lastProgBucket = b; utx("UPDATE_DOWNLOAD_PROGRESS", "done=" + d + " total=" + t); } }
            else utx("UPDATE_STATE", "state=" + st + (j.has("code") ? " code=" + j.optString("code") : "") + (j.has("total") ? " bytes=" + j.optLong("total") : ""));
        } catch (Exception ignored) { }
        emit("upd", json);
    }

    @JavascriptInterface
    public void startUpdate() {
        final String url = updateUrl, sha = updateSha;
        if (url == null || !url.startsWith(UpdateCheck.URL_PREFIX)) { upd("{\"state\":\"error\",\"code\":\"no_url\"}"); return; }
        if (sha == null || sha.length() != 64) { upd("{\"state\":\"error\",\"code\":\"no_sha\"}"); return; }
        if (!updating.compareAndSet(false, true)) return;
        if (updTx.isEmpty()) updTx = Long.toHexString(System.nanoTime() & 0xffffffffL);
        lastProgBucket = -1;
        utx("UPDATE_DOWNLOAD_BEGIN", "url_host=" + Uri.parse(url).getHost() + " target_code=" + updCode + " sdk=" + android.os.Build.VERSION.SDK_INT + " free_mb=" + (activity.getCacheDir().getUsableSpace() >> 20));
        dlPool.execute(() -> {
            try {
                for (int attempt = 1; attempt <= 6; attempt++) {
                    boolean[] retry = {false};
                    updateOnce(url, sha, retry);
                    if (!retry[0]) return;
                    if (attempt == 6) { upd("{\"state\":\"error\",\"code\":\"network\"}"); return; }
                    ZgLog.w("update", "connection dropped, retry " + attempt + " of 5 (continues from the saved part)");
                    try { Thread.sleep(2000L * attempt); } catch (InterruptedException ie) { upd("{\"state\":\"error\",\"code\":\"network\"}"); return; }
                }
            } finally { updating.set(false); }
        });
    }

    /** One download pass. Sets retry[0] when the network dropped mid-way (the partial file stays and the next pass resumes from it). Emits its own error states otherwise. */
    private void updateOnce(final String url, final String sha, final boolean[] retry) {
        {
            File out = updateFile();
            File part = new File(out.getParentFile(), "zamangames-update.part"), tag = new File(out.getParentFile(), "zamangames-update.tag");
            try {
                out.delete();
                // resume: keep the partial file only if it belongs to this exact url + sha256
                String want = url + "\n" + sha;
                String have = ""; try { have = new String(java.nio.file.Files.readAllBytes(tag.toPath()), "UTF-8"); } catch (Exception ignored) { }
                if (!have.equals(want)) { part.delete(); java.nio.file.Files.write(tag.toPath(), want.getBytes("UTF-8")); }
                long have0 = part.isFile() ? part.length() : 0;
                upd("{\"state\":\"start\"}");
                // a parallel download that was cut off earlier continues in parallel
                if (new File(out.getParentFile(), "zamangames-update.pstate").exists() && runParallel(url, out, part, tag, sha)) return;
                String cur = url; final long t0 = System.currentTimeMillis(); int hops = 0;
                java.net.HttpURLConnection c = null;
                for (int i = 0; i < 6; i++) {
                    if (!cur.startsWith("https://")) throw new java.io.IOException("scheme");
                    c = (java.net.HttpURLConnection) new java.net.URL(cur).openConnection();
                    c.setInstanceFollowRedirects(false); c.setConnectTimeout(15000); c.setReadTimeout(20000);
                    c.setRequestProperty("Accept-Encoding", "identity"); c.setRequestProperty("User-Agent", "ZamanGames-Android");
                    if (have0 > 0) c.setRequestProperty("Range", "bytes=" + have0 + "-");
                    int code = c.getResponseCode();
                    if (code >= 300 && code < 400) { String loc = c.getHeaderField("Location"); c.disconnect(); hops++; if (loc == null) throw new java.io.IOException("redirect"); cur = new java.net.URL(new java.net.URL(cur), loc).toString(); c = null; continue; }
                    break;
                }
                if (c == null) { upd("{\"state\":\"error\",\"code\":\"http\"}"); return; }
                int rc = c.getResponseCode();
                if (rc == 416) { part.delete(); upd("{\"state\":\"error\",\"code\":\"network\"}"); return; }   // stale partial: next try starts clean
                if (rc != 200 && rc != 206) { upd("{\"state\":\"error\",\"code\":\"http\"}"); return; }
                boolean resumed = rc == 206 && have0 > 0;
                java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
                long done = 0;
                if (resumed) { try (java.io.InputStream pin = new java.io.FileInputStream(part)) { byte[] hb = new byte[1 << 16]; int hn; while ((hn = pin.read(hb)) > 0) { md.update(hb, 0, hn); done += hn; } } }
                final long ttfb = System.currentTimeMillis() - t0, tBody = System.currentTimeMillis(), done0 = done; final String dlHost = c.getURL().getHost(); final int dlHops = hops;
                boolean switchToParallel = false;
                long total = (resumed ? done : 0) + c.getContentLengthLong(), last = 0;
                try (java.io.InputStream in = c.getInputStream(); java.io.FileOutputStream fo = new java.io.FileOutputStream(part, resumed)) {
                    byte[] buf = new byte[1 << 18]; int n;
                    while ((n = in.read(buf)) > 0) {
                        fo.write(buf, 0, n); md.update(buf, 0, n); done += n;
                        long now = System.currentTimeMillis();
                        if (now - last > 250) { last = now; upd("{\"state\":\"progress\",\"done\":" + done + ",\"total\":" + total + "}"); }
                        // slow single connection (under 3 MB/s after 4 s, and plenty left): switch to 4 parallel connections
                        if (!noParallel && now - tBody > 4000 && (done - done0) * 1000f / (now - tBody) < 3_000_000f && total - done > 8_000_000L) { switchToParallel = true; break; }
                    }
                }
                if (switchToParallel) {
                    ZgLog.w("update", "single connection slow (" + String.format(java.util.Locale.US, "%.2f", (done - done0) * 1000f / Math.max(1, System.currentTimeMillis() - tBody) / 1048576f) + " MB/s ttfb=" + ttfb + "ms): trying 4 parallel connections");
                    if (runParallel(url, out, part, tag, sha)) return;
                    noParallel = true; retry[0] = true; return;
                }
                Diag.download(activity, "update", dlHost, done - done0, ttfb, System.currentTimeMillis() - tBody, dlHops);
                if (total > 0 && done != total) { retry[0] = true; return; }   // partial stays, next pass resumes
                { StringBuilder hx0 = new StringBuilder(); for (byte b : md.digest()) hx0.append(String.format("%02x", b)); finishUpdate(out, part, tag, sha, hx0.toString(), done); }
            } catch (Exception e) {
                ZgLog.w("update", "download failed: " + e.getClass().getSimpleName() + " " + e.getMessage(), e);
                // A dead DNS/host is not a dropped connection: retrying 6 passes x 4 parts just hammers the radio (118 UnknownHostException in one report).
                if (e instanceof ParallelDl.Offline || e instanceof java.net.UnknownHostException) { retry[0] = false; upd("{\"state\":\"error\",\"code\":\"network\"}"); return; }
                if (e instanceof java.io.IOException) retry[0] = true; else upd("{\"state\":\"error\",\"code\":\"network\"}");
            }
        }
    }

    private volatile boolean noParallel;

    /** Downloads with 4 connections. True when it finished the whole update flow (success or a reported error); false when the server has no ranges. Network trouble: marks a retry through the exception. */
    private boolean runParallel(String url, File out, File part, File tag, String sha) throws Exception {
        File pst = new File(out.getParentFile(), "zamangames-update.pstate");
        final long tp0 = System.currentTimeMillis();
        long pt = ParallelDl.fetch(url, part, pst, 4, (d, t) -> upd("{\"state\":\"progress\",\"done\":" + d + ",\"total\":" + t + "}"));
        if (pt <= 0) return false;
        Diag.download(activity, "update-parallel4", new java.net.URL(url).getHost(), pt, 0, System.currentTimeMillis() - tp0, 0);
        java.security.MessageDigest pm = java.security.MessageDigest.getInstance("SHA-256");
        try (java.io.InputStream pin = new java.io.FileInputStream(part)) { byte[] hb = new byte[1 << 18]; int hn; while ((hn = pin.read(hb)) > 0) pm.update(hb, 0, hn); }
        StringBuilder ph = new StringBuilder(); for (byte b : pm.digest()) ph.append(String.format("%02x", b));
        finishUpdate(out, part, tag, sha, ph.toString(), pt);
        return true;
    }

    /** After the whole file is on disk: move it into place, check sha256, package name, version and signer, then start the install. */
    private void finishUpdate(File out, File part, File tag, String sha, String gotSha, long done) throws Exception {
                if (!part.renameTo(out)) throw new java.io.IOException("rename");
                tag.delete();
                upd("{\"state\":\"verifying\",\"done\":" + done + ",\"total\":" + done + "}");
                utx("UPDATE_HASH_VERIFY", "bytes=" + done + " expected=" + shortHex(sha) + " got=" + shortHex(gotSha) + " match=" + gotSha.equals(sha));
                if (!gotSha.equals(sha)) { out.delete(); part.delete(); tag.delete(); upd("{\"state\":\"error\",\"code\":\"sha\"}"); return; }
                android.content.pm.PackageInfo pi = activity.getPackageManager().getPackageArchiveInfo(out.getAbsolutePath(), 0);
                int curCode = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionCode;
                utx("UPDATE_PACKAGE_VERIFY", "parsed=" + (pi != null) + " package=" + (pi == null ? "" : pi.packageName) + " apk_code=" + (pi == null ? -1 : pi.versionCode) + " installed_code=" + curCode);
                if (pi == null || !activity.getPackageName().equals(pi.packageName) || pi.versionCode <= curCode) { out.delete(); upd("{\"state\":\"error\",\"code\":\"bad_package\"}"); return; }
                boolean signerOk = sameSigner(out);
                utx("UPDATE_SIGNER_VERIFY", "same_signer=" + signerOk);
                if (!signerOk) { out.delete(); ZgLog.w("update", "signer mismatch", null); upd("{\"state\":\"error\",\"code\":\"bad_signature\"}"); return; }
                upd("{\"state\":\"ready\"}");
                installUpdate();
    }

    /** True when the downloaded APK is signed by the same certificate as the installed app. */
    private boolean sameSigner(File apk) {
        try {
            android.content.pm.PackageManager pm = activity.getPackageManager();
            android.content.pm.PackageInfo n = pm.getPackageArchiveInfo(apk.getAbsolutePath(), android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
            android.content.pm.PackageInfo o = pm.getPackageInfo(activity.getPackageName(), android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
            if (n == null || n.signingInfo == null || o.signingInfo == null) return false;
            java.util.Set<String> have = new java.util.HashSet<>();
            for (android.content.pm.Signature s : o.signingInfo.getApkContentsSigners()) have.add(sigHash(s));
            for (android.content.pm.Signature s : n.signingInfo.getApkContentsSigners()) if (!have.contains(sigHash(s))) return false;
            return true;
        } catch (Exception e) { ZgLog.w("update", "signer check failed", e); return false; }
    }
    private static String sigHash(android.content.pm.Signature s) throws Exception {
        StringBuilder hx = new StringBuilder(); for (byte b : java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray())) hx.append(String.format("%02x", b));
        return hx.toString();
    }

    /** Opens the Android installer for the downloaded (and sha256-checked) APK. When "install from this source" is off, opens that one setting and says so. */
    @JavascriptInterface
    public void installUpdate() {
        activity.runOnUiThread(() -> {
            try {
                File f = updateFile();
                if (!f.isFile()) { upd("{\"state\":\"error\",\"code\":\"missing\"}"); return; }
                boolean canInst = android.os.Build.VERSION.SDK_INT < 26 || activity.getPackageManager().canRequestPackageInstalls();
                utx("UPDATE_INSTALL_REQUEST", "canRequestPackageInstalls=" + canInst + " sdk=" + android.os.Build.VERSION.SDK_INT + " file_bytes=" + f.length());
                if (!canInst) {
                    upd("{\"state\":\"need_perm\"}");
                    boolean opened = false;
                    try { activity.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + activity.getPackageName()))); opened = true; } catch (Throwable ignored) { }
                    if (!opened) openDownloadsFallback(f);
                    return;
                }
                Uri u = androidx.core.content.FileProvider.getUriForFile(activity, "com.sanasoftware.zamangames.fileprovider", f);
                Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(u, "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                prefs().edit().putInt("updPendingCode", updCode).putString("updPendingTx", updTx).putInt("updFromCode", activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionCode).commit();
                try { activity.startActivity(i); } catch (android.content.ActivityNotFoundException noInstaller) { openDownloadsFallback(f); return; }
                utx("UPDATE_INSTALL_LAUNCHED", "intent=ACTION_VIEW target_code=" + updCode);
                upd("{\"state\":\"installing\"}");
            } catch (Exception e) { utx("UPDATE_INSTALL_RESULT", "success=false exc=" + e.getClass().getName() + " msg=" + String.valueOf(e.getMessage())); ZgLog.w("update", "install failed", e); upd("{\"state\":\"error\",\"code\":\"install\"}"); }
        });
    }

    /** Last resort when no installer can open the APK: open the download page and tell the user the file is already on the phone. */
    private void openDownloadsFallback(File f) {
        try { utx("UPDATE_INSTALL_FALLBACK", "file_bytes=" + f.length()); } catch (Throwable ignored) { }
        try { activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/ZamanGame/zamangames-releases/releases/latest")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Throwable ignored) { }
        upd("{\"state\":\"manual\"}");
    }

    // ---- own player (LibretroDroid, cores inside the APK) ----
    /** System id -> core file name inside the APK (lib<core>_libretro_android.so). Keep in sync with jniLibs. */
    /** Heavy cores that are not bundled and not downloaded until the user opens a game of that system. */
    static final java.util.Map<String, String> ON_DEMAND = new java.util.HashMap<>();
    static { ON_DEMAND.put("ps3", "rpcs3"); ON_DEMAND.put("ps2", "play"); ON_DEMAND.put("gc", "dolphin"); ON_DEMAND.put("wii", "dolphin"); ON_DEMAND.put("saturn", "yabause"); }
    static final java.util.Map<String, String> BUILTIN = new java.util.HashMap<>();
    static {
        BUILTIN.put("nes", "fceumm"); BUILTIN.put("snes", "snes9x"); BUILTIN.put("gba", "mgba"); BUILTIN.put("psx", "pcsx_rearmed");
        BUILTIN.put("gb", "gambatte"); BUILTIN.put("gbc", "gambatte"); BUILTIN.put("genesis", "genesis_plus_gx"); BUILTIN.put("mastersystem", "genesis_plus_gx");
        BUILTIN.put("atari", "stella"); BUILTIN.put("psp", "ppsspp"); BUILTIN.put("n64", "mupen64plus_next_gles3"); BUILTIN.put("nds", "melonds"); BUILTIN.put("dc", "flycast");
    }

    /** Comma list of systems our own player can run, so the UI can route them without RetroArch. */
    /** Installs one core by name from cores.json (fixed release). Emits "core" events: start, progress, done, error (code = network | not_published | core_bad | core_play). */
    @JavascriptInterface
    public boolean installCore(final String name) {
        if (name == null || !name.matches("[a-z0-9_]{2,40}")) return false;
        netPool.execute(() -> {
            try {
                if (BuildConfigPlay.on()) { emit("core", coreEv(name, "error", 0, 0, "core_play")); return; }
                emit("core", coreEv(name, "start", 0, 0, null));
                String json = CoreStore.fetchRemote();
                if (json == null) { emit("core", coreEv(name, "error", 0, 0, "network")); return; }
                CoreStore.Entry en = null;
                for (CoreStore.Entry x : CoreStore.parse(json)) if (x.name.equals(name)) en = x;
                if (en == null) { emit("core", coreEv(name, "error", 0, 0, "not_published")); return; }
                final long[] last = {0};
                String r = CoreStore.install(activity.getApplicationContext(), en, (core, d, t) -> { long now = System.currentTimeMillis(); if (now - last[0] > 300) { last[0] = now; emit("core", coreEv(core, "progress", d, t, null)); } });
                if (r.equals("ok") || r.equals("same")) emit("core", coreEv(name, "done", en.size, en.size, null));
                else emit("core", coreEv(name, "error", 0, 0, CoreStore.errorCode(r)));
            } catch (Exception e) { emit("core", coreEv(name, "error", 0, 0, "network")); }
        });
        return true;
    }

    private boolean ps3Busy = false;
    /** PS3 (alpha, heavy phones only): fetch the RPCS3 core, then the newest firmware from Sony's server (also re-checked once per app run), one after the other. Progress goes out as "core" events. */
    private static boolean ps3FwChecked = false;
    private synchronized void prepPs3() {
        if (ps3Busy) return;
        ps3Busy = true;
        Thread t = new Thread(() -> {
            try {
                final Context ctx = activity.getApplicationContext();
                if (CoreStore.pick(ctx, "rpcs3") == null) {
                    emit("core", coreEv("rpcs3", "start", 0, 0, null));
                    String json = CoreStore.fetchRemote(); CoreStore.Entry en = null;
                    if (json != null) for (CoreStore.Entry x : CoreStore.parse(json)) if (x.name.equals("rpcs3")) en = x;
                    if (en == null) { emit("core", coreEv("rpcs3", "error", 0, 0, json == null ? "network" : "not_published")); return; }
                    final long[] last = {0};
                    String r = CoreStore.install(ctx, en, (core, d, tt) -> { long now = System.currentTimeMillis(); if (now - last[0] > 400) { last[0] = now; emit("core", coreEv("rpcs3", "progress", d, tt, null)); } });
                    if (!(r.equals("ok") || r.equals("same"))) { emit("core", coreEv("rpcs3", "error", 0, 0, CoreStore.errorCode(r))); return; }
                    emit("core", coreEv("rpcs3", "done", en.size, en.size, null));
                }
                final boolean had = Ps3Firmware.present(ctx);
                if (!had) emit("core", coreEv("ps3fw", "start", 0, 0, null));
                String r = Ps3Firmware.install(ctx, (d, tt) -> emit("core", coreEv("ps3fw", "progress", d, tt, null)));
                ps3FwChecked = true;
                if (r.equals("ok") || (r.equals("have") && !had)) emit("core", coreEv("ps3fw", "done", 1, 1, null));
                else if (!r.equals("have")) { ZgLog.w("ps3fw", "install -> " + r); if (!had) emit("core", coreEv("ps3fw", "error", 0, 0, Ps3Firmware.errorCode(r))); }
            } catch (Exception e) { ZgLog.w("ps3", "prep failed", e); }
            finally { ps3Busy = false; }
        });
        t.start();
    }

    private static volatile boolean dolBusy = false;
    /** GameCube / Wii: fetch the Dolphin Sys data folder once, with a progress card. */
    private void prepDolphinSys() {
        if (dolBusy) return; dolBusy = true;
        final Context ctx = activity.getApplicationContext();
        new Thread(() -> {
            try {
                emit("core", coreEv("dolphinsys", "start", 0, 0, null));
                final long[] last = {0};
                String r = DolphinSys.install(ctx, (d, tt) -> emit("core", coreEv("dolphinsys", "progress", d, tt, null)));
                if (r.equals("ok") || r.equals("have")) emit("core", coreEv("dolphinsys", "done", 1, 1, null));
                else { ZgLog.w("dolphinsys", "install -> " + r); emit("core", coreEv("dolphinsys", "error", 0, 0, DolphinSys.errorCode(r))); }
            } catch (Exception e) { ZgLog.w("dolphinsys", "prep failed", e); }
            finally { dolBusy = false; }
        }).start();
    }

    private static String coreEv(String name, String state, long done, long total, String code) {
        try { JSONObject o = new JSONObject().put("name", name).put("state", state).put("done", done).put("total", total); if (code != null) o.put("code", code); return o.toString(); } catch (Exception e) { return "{}"; }
    }

    @JavascriptInterface
    public String builtinSystems() { java.util.Set<String> k = new java.util.HashSet<>(BUILTIN.keySet()); k.addAll(CoreStore.extraSystems(activity).keySet()); k.addAll(ON_DEMAND.keySet()); return new JSONArray(k).toString(); }

    @JavascriptInterface
    public String playBuiltin(String path, String system, String name) {
        try {
            String core = BUILTIN.get(system);
            if (core == null) core = CoreStore.extraSystems(activity).get(system);
            if (core == null) core = ON_DEMAND.get(system);
            if ("ps3".equals(system) && CoreStore.pick(activity, "rpcs3") == null || "ps3".equals(system) && !Ps3Firmware.present(activity)) { prepPs3(); return "{\"ok\":false,\"error\":\"ps3_preparing\"}"; }
            if ("ps3".equals(system) && !ps3FwChecked) prepPs3();   // firmware already here: once per app run, quietly ask Sony for a newer build while the game starts
            if (core == null) return "{\"ok\":false,\"error\":\"no_builtin_core\"}";
            if (!"ps3".equals(system) && ON_DEMAND.containsKey(system) && BUILTIN.get(system) == null && CoreStore.pick(activity, core) == null) {   // PS2 / GameCube / Wii / Saturn: core comes from the mirror the first time
                if (BuildConfigPlay.on()) return "{\"ok\":false,\"error\":\"core_play\"}";
                installCore(core);
                return "{\"ok\":false,\"error\":\"core_preparing\"}";
            }
            if (("gc".equals(system) || "wii".equals(system)) && !BuildConfigPlay.on() && !DolphinSys.present(activity)) { prepDolphinSys(); return "{\"ok\":false,\"error\":\"sys_preparing\"}"; }
            String tree = hasAllFiles() && prefs().getBoolean("auto", false) ? DIRECT : prefs().getString(PREF_TREE, null);
            if (tree == null) return "{\"ok\":false,\"error\":\"no_folder\"}";
            if (path == null || PlayerActivityPaths.docId(path) == null) return "{\"ok\":false,\"error\":\"unmappable_path\"}";
            ZgLog.w("play", "system=" + system + " core=" + core + " path=" + path);
            Intent i = new Intent(activity, PlayerActivity.class);
            i.putExtra("player_defaults", PlayerPrefs.snapshot(prefs()));
            i.putExtra("tree", tree).putExtra("path", path).putExtra("core", core).putExtra("sys", system).putExtra("name", name == null ? "" : name);
            rememberRecent(path, system, name);
            activity.startActivity(i);
            return "{\"ok\":true}";
        } catch (Exception e) { return fail("player_failed", e); }
    }

    // ---- recent games, saved moments, covers (m20) ----
    private static final int MAX_RECENT = 12;

    private void rememberRecent(String path, String system, String name) {
        try {
            JSONArray old = new JSONArray(prefs().getString("recent", "[]"));
            JSONArray out = new JSONArray();
            out.put(new JSONObject().put("path", path).put("system", system).put("name", name == null ? "" : name).put("ts", System.currentTimeMillis()));
            for (int i = 0; i < old.length() && out.length() < MAX_RECENT; i++) if (!path.equals(old.getJSONObject(i).optString("path"))) out.put(old.getJSONObject(i));
            prefs().edit().putString("recent", out.toString()).apply();
        } catch (Exception e) { /* recents are a nicety */ }
    }

    @JavascriptInterface
    public String getRecent() { return prefs().getString("recent", "[]"); }

    @JavascriptInterface
    public boolean hasState(String path) {
        if (path == null) return false;
        return new File(new File(new File(activity.getFilesDir(), "states"), Covers.key(path)), "auto.state").exists();
    }

    /** Deletes one game: its file (and the .bin files a .cue lists), its saved moments, cover, per-game settings and recent entry. Then rescans. */
    @JavascriptInterface
    public String deleteGame(String path) {
        try {
            if (path == null || PlayerActivityPaths.docId(path) == null) return "{\"ok\":false,\"error\":\"unmappable_path\"}";
            boolean direct = hasAllFiles() && prefs().getBoolean("auto", false);
            String tree = direct ? DIRECT : prefs().getString(PREF_TREE, null);
            if (tree == null) return "{\"ok\":false,\"error\":\"no_folder\"}";
            java.util.List<String> targets = new java.util.ArrayList<>();
            targets.add(path);
            if (path.toLowerCase().endsWith(".cue") && direct) {
                File cue = new File(path);
                File parent = cue.getParentFile();
                if (cue.isFile() && parent != null) {
                    for (String line : new String(java.nio.file.Files.readAllBytes(cue.toPath()), StandardCharsets.ISO_8859_1).split("\\r?\\n")) {
                        java.util.regex.Matcher m = java.util.regex.Pattern.compile("FILE\\s+\"([^\"]+)\"", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(line);
                        if (m.find()) {
                            String ref = m.group(1).replace('\\', '/');
                            if (!ref.contains("..") && !ref.startsWith("/")) targets.add(new File(parent, ref).getAbsolutePath());
                        }
                    }
                }
            }
            boolean mainGone = false;
            for (String t : targets) {
                boolean ok;
                if (direct) { File f = new File(t); ok = !f.exists() || f.delete(); }
                else {
                    String id = PlayerActivityPaths.docId(t);
                    try { ok = id != null && DocumentsContract.deleteDocument(activity.getContentResolver(), DocumentsContract.buildDocumentUriUsingTree(Uri.parse(tree), id)); }
                    catch (Exception e) { ok = false; }
                }
                if (t.equals(path)) mainGone = ok;
            }
            if (!mainGone) return "{\"ok\":false,\"error\":\"delete_failed\"}";
            String key = Covers.key(path);
            deleteTree(new File(new File(activity.getFilesDir(), "states"), key));
            new File(new File(activity.getFilesDir(), "covers"), key + ".jpg").delete();
            JSONArray old = new JSONArray(prefs().getString("recent", "[]"));
            JSONArray out = new JSONArray();
            for (int i = 0; i < old.length(); i++) if (!path.equals(old.getJSONObject(i).optString("path"))) out.put(old.getJSONObject(i));
            prefs().edit().putString("recent", out.toString()).remove("gmode_" + key).remove("gq_" + key).apply();
            ZgLog.w("delete", "deleted " + path);
            if (direct) scanDirectAsync(); else scanAsync(Uri.parse(tree));
            return "{\"ok\":true}";
        } catch (Exception e) { return fail("delete_failed", e); }
    }

    /** Moves one game (and the .bin files its .cue lists) to another console's folder. Needs all-files access. Keeps its title, drops the old cover so the right one is fetched. */
    @JavascriptInterface
    public String moveGame(String path, String system) {
        try {
            String dir = Downloads.DIR.get(system);
            if (path == null || dir == null) return "{\"ok\":false,\"error\":\"bad_system\"}";
            if (!hasAllFiles()) return "{\"ok\":false,\"error\":\"no_access\"}";
            File src = new File(path);
            if (!src.getCanonicalPath().startsWith(android.os.Environment.getExternalStorageDirectory().getCanonicalPath() + "/")) return "{\"ok\":false,\"error\":\"bad_path\"}";
            File root = new File(android.os.Environment.getExternalStorageDirectory(), "ZamanGames");
            File td = new File(root, dir); td.mkdirs();
            if (!src.isFile()) return "{\"ok\":false,\"error\":\"missing\"}";
            if (td.equals(src.getParentFile())) return "{\"ok\":true,\"same\":true}";
            File parent = src.getParentFile();
            if (src.getName().toLowerCase().endsWith(".cue") && parent != null) {
                for (String line : new String(java.nio.file.Files.readAllBytes(src.toPath()), StandardCharsets.ISO_8859_1).split("\\r?\\n")) {
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("FILE\\s+\"([^\"]+)\"", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(line);
                    if (m.find()) { String ref = m.group(1).replace('\\', '/'); if (!ref.contains("/") && !ref.contains("..")) { File b = new File(parent, ref); if (b.isFile() && !new File(td, ref).exists()) b.renameTo(new File(td, ref)); } }
                }
            }
            File dest = Downloads.uniqueFile(td, src.getName());
            boolean ok = src.renameTo(dest);
            if (!ok) { java.nio.file.Files.copy(src.toPath(), dest.toPath()); ok = src.delete(); }
            if (!ok) return "{\"ok\":false,\"error\":\"move_failed\"}";
            String title = Covers.savedTitle(activity, path);
            if (!title.isEmpty()) Covers.saveTitle(activity, dest.getAbsolutePath(), title);
            String key = Covers.key(path);
            new File(new File(activity.getFilesDir(), "covers"), key + ".jpg").delete();
            new File(new File(activity.getFilesDir(), "covers"), key + ".name").delete();
            ZgLog.w("move", "moved game to " + system);
            scanDirectAsync();
            return "{\"ok\":true}";
        } catch (Exception e) { return fail("move_failed", e); }
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }

    @JavascriptInterface
    public String getCover(String path) { return path == null ? "" : Covers.get(activity, path); }

    private volatile boolean fetchingCovers = false;
    private volatile String pendingCovers = null;

    /** gamesJson: [{"path":..,"system":..}]. Downloads missing covers one by one and emits "covers" after each new one. */
    @JavascriptInterface
    public String getTitle(String path) { return path == null ? "" : Covers.savedTitle(activity, path); }

    @JavascriptInterface
    public void clearCoverMisses() { Covers.clearMisses(activity); }

    @JavascriptInterface
    public void fetchCovers(final String gamesJson) {
        if (fetchingCovers) { pendingCovers = gamesJson; return; }
        fetchingCovers = true;
        new Thread(() -> {
            try {
                JSONArray a = new JSONArray(gamesJson);
                for (int i = 0; i < a.length(); i++) {
                    JSONObject g = a.getJSONObject(i);
                    if (Covers.fetch(activity, g.getString("path"), g.getString("system"))) emit("covers", "{}");
                }
            } catch (Exception e) { ZgLog.w("covers", "fetch failed", e); }
            fetchingCovers = false;
            String again = pendingCovers; pendingCovers = null;
            if (again != null) fetchCovers(again);
        }).start();
    }

    private long vcode() { try { android.content.pm.PackageInfo pi = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0); return android.os.Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode; } catch (Exception e) { return -1; } }

    @JavascriptInterface
    public String getLog() {
        return "Zaman Games " + getVersion() + " (vc " + vcode() + ") | Android " + android.os.Build.VERSION.RELEASE + " (API " + android.os.Build.VERSION.SDK_INT + ") | "
            + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + " | abi " + android.os.Build.SUPPORTED_ABIS[0] + "\n" + ZgLog.read(activity);
    }

    /** On-screen pad skin: "modern" (default), "classic", "minimal". Haptics on/off. */
    @JavascriptInterface
    public String getSkin() { return prefs().getString("padskin", "modern"); }

    @JavascriptInterface
    public void setSkin(String v) { if ("modern".equals(v) || "classic".equals(v) || "minimal".equals(v)) prefs().edit().putString("padskin", v).apply(); }

    @JavascriptInterface
    public boolean getHaptics() { return prefs().getBoolean("padHaptics", true); }

    @JavascriptInterface
    public void setHaptics(boolean on) { prefs().edit().putBoolean("padHaptics", on).apply(); }

    /** Graphics level: "low", "balanced" (default) or "high". */
    @JavascriptInterface
    public String getQuality() { return prefs().getString("quality", autoQuality(activity)); }
    /** Default graphics level picked from the phone. The rules live in DeviceTier, which is pure and unit tested; this only collects the inputs. Used until the user chooses. */
    public static String autoQuality(android.content.Context c) { return tier(c, true).level; }

    /** "level|reason" for a caller that needs the tier without a second device line in the log. */
    public static String tierNoLog(android.content.Context c) {
        DeviceTier.Tier t = tier(c, false);
        return t.level + "|" + t.reason;
    }

    /** Raw RAM in GB as the tier sees it (ActivityManager totalMem, /proc/meminfo when that reads 0). */
    public static double ramGb(android.content.Context c) {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(android.content.Context.ACTIVITY_SERVICE);
            android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo(); am.getMemoryInfo(mi);
            long totalBytes = mi.totalMem;
            if (totalBytes <= 0) {
                try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader("/proc/meminfo"))) {
                    String line; while ((line = r.readLine()) != null) {
                        if (line.startsWith("MemTotal:")) { String[] parts = line.trim().split("\\s+"); if (parts.length > 1) totalBytes = Long.parseLong(parts[1]) * 1024L; }
                    }
                } catch (Throwable ignored) { }
            }
            return totalBytes / 1073741824.0;
        } catch (Throwable t) { return 0; }
    }

    private static DeviceTier.Tier tier(android.content.Context c, boolean log) {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(android.content.Context.ACTIVITY_SERVICE);
            android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo(); am.getMemoryInfo(mi);
            // Raw numbers so the feed can tell a real 2 GB phone from a bad read: /proc/meminfo MemTotal (kB),
            // ActivityManager totalMem (bytes) and memoryClass (MB). The tier uses totalMem, with meminfo as a fallback.
            long meminfoKb = 0;
            try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader("/proc/meminfo"))) {
                String line; while ((line = r.readLine()) != null) { if (line.startsWith("MemTotal:")) { String[] parts = line.trim().split("\\s+"); if (parts.length > 1) meminfoKb = Long.parseLong(parts[1]); break; } }
            } catch (Throwable ignored) { }
            long totalBytes = mi.totalMem;
            String ramSource = "activitymanager";
            if (totalBytes <= 0 && meminfoKb > 0) { totalBytes = meminfoKb * 1024L; ramSource = "meminfo"; }
            double gb = totalBytes / 1073741824.0; int cores = Runtime.getRuntime().availableProcessors();
            boolean lowRam = am.isLowRamDevice();
            String soc = android.os.Build.VERSION.SDK_INT >= 31 ? String.valueOf(android.os.Build.SOC_MODEL) : "";
            // Written by GlInfo when the player probes the GPU, so it is already known on every launch after the first.
            String gpu = "";
            try { gpu = c.getSharedPreferences("zg_diag", android.content.Context.MODE_PRIVATE).getString("gpu", ""); } catch (Throwable ignored) { }
            DeviceTier.Tier tier = DeviceTier.pick(soc, android.os.Build.HARDWARE, gpu, gb, cores, lowRam);
            if (log) ZgLog.w("device", "tier=" + tier.level + " because=" + tier.reason + " ram_gb=" + String.format(java.util.Locale.US, "%.1f", gb)
                    + " cores=" + cores + " gpu=" + (gpu == null || gpu.isEmpty() ? "unknown" : gpu) + " soc=" + (soc.isEmpty() ? "?" : soc)
                    + " ram_kb_raw=" + meminfoKb + " ram_total_bytes=" + totalBytes + " memclass_mb=" + am.getMemoryClass() + " ram_source=" + ramSource);
            return tier;
        } catch (Throwable t) { }
        return new DeviceTier.Tier(DeviceTier.BALANCED, "fallback");
    }

    @JavascriptInterface
    public void setQuality(String q) { if ("low".equals(q) || "balanced".equals(q) || "high".equals(q)) prefs().edit().putString("quality", q).apply(); }

    /** FPS counter setting: "off", or the corner "tl" "tr" "bl" "br". */
    @JavascriptInterface
    public String notifState() {
        try { return ((android.app.NotificationManager) activity.getSystemService(android.content.Context.NOTIFICATION_SERVICE)).areNotificationsEnabled() ? "on" : "off"; } catch (Exception e) { return "on"; }
    }

    /** The settings switch «نبّهني بالتحديثات وأنا مش شغال»: on by default. */
    @JavascriptInterface
    public boolean getUpdateNotify() { return ZgUpdateNotify.enabled(activity); }

    @JavascriptInterface
    public void setUpdateNotify(boolean on) {
        try {
            prefs().edit().putBoolean("updateNotify", on).apply();
            ZgFcm.sync(activity);
            if (on) ZgUpdateWorker.schedule(activity); else ZgUpdateWorker.cancel(activity);
            ZgLog.w("update", "bg notify set " + on);
        } catch (Exception e) { ZgLog.w("update", "setUpdateNotify failed: " + e.getClass().getSimpleName()); }
    }

    /** State for the updates page: notifications on/off, and a version that arrived while they were off. */
    @JavascriptInterface
    public String updateStatus() {
        try {
            android.content.SharedPreferences sp = activity.getSharedPreferences("zg_upd", android.content.Context.MODE_PRIVATE);
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("notif", notifState());
            o.put("wanted", sp.getInt("wanted", 0));
            return o.toString();
        } catch (Exception e) { return "{}"; }
    }

    /** "on", "off", or "unconfigured" when this build has no Firebase values: the settings page says which. */
    @JavascriptInterface
    public String pushState() {
        try { return ZgFcm.configured(activity) ? (ZgUpdateNotify.enabled(activity) ? "on" : "off") : "unconfigured"; } catch (Exception e) { return "unconfigured"; }
    }

    /**
     * Everything the updates screen needs to say why a push did or did not arrive. Permission and the token are
     * read from the system; the topic is not readable from the system, so the app reports its own last attempt.
     */
    @JavascriptInterface
    public String pushDiag() {
        org.json.JSONObject o = new org.json.JSONObject();
        try {
            android.content.SharedPreferences sp = activity.getSharedPreferences("zg_push", android.content.Context.MODE_PRIVATE);
            android.content.SharedPreferences up = activity.getSharedPreferences("zg_upd", android.content.Context.MODE_PRIVATE);
            boolean allowed = ZgUpdateNotify.notificationsAllowed(activity);
            boolean asked = android.os.Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED;
            o.put("cfg", ZgFcm.configured(activity));
            o.put("gms", ZgFcm.gms(activity));
            o.put("set", ZgUpdateNotify.enabled(activity));
            o.put("perm", allowed ? "ok" : (asked ? "ask" : "off"));
            o.put("sub", sp.getString("sub", ""));
            o.put("subAt", sp.getLong("subAt", 0));
            o.put("tok", sp.getString("tok", ""));
            o.put("tokAt", sp.getLong("tokAt", 0));
            o.put("pushAt", up.getLong("pushAt", 0));
            o.put("pushCode", up.getInt("pushCode", 0));
            o.put("shownAt", up.getLong("shownAt", 0));
            o.put("shownCode", up.getInt("shownCode", 0));
            o.put("trayAt", up.getLong("trayAt", 0));
            o.put("trayCode", up.getInt("trayCode", 0));
            o.put("trayOk", up.getBoolean("trayOk", false));
            o.put("chanImp", up.getInt("chanImp", -1));
            o.put("notified", up.getInt("notified", 0));
        } catch (Throwable ignored) { }
        ZgFcm.refreshToken(activity);   // refreshed in the background; the next read shows the result
        return o.toString();
    }

    /** A notification from the app itself: separates a phone/permission problem from a delivery problem. */
    @JavascriptInterface
    public boolean testNotif() { return ZgUpdateNotify.showTest(activity); }

    /**
     * The local fallback for a phone where push cannot deliver (no Google services, or no FCM token):
     * the check the app runs when it opens raises the update notification itself, once per version.
     */
    @JavascriptInterface
    public boolean notifyUpdate(int code, String name) {
        try {
            if (ZgFcm.tokenOk(activity)) return false;
            ZgUpdateNotify.showUpdate(activity, name == null ? "" : name, code);
            return true;
        } catch (Throwable t) { return false; }
    }

    /** Re-subscribes to the update topic now and records the result for pushDiag(). */
    @JavascriptInterface
    public void resubscribe() { ZgFcm.subscribeNow(activity, null); }

    /** One line in the diagnostics log for the notification-tap path, so the feed can prove it ran. */
    @JavascriptInterface
    public void notifLog(String s) { try { ZgLog.w("notif", String.valueOf(s)); } catch (Throwable ignored) { } }

    /** True once when the app was opened by tapping the update notification. */
    @JavascriptInterface
    public boolean consumeOpenUpdate() {
        try { return activity instanceof MainActivity && ((MainActivity) activity).takeOpenUpdate(); } catch (Exception e) { return false; }
    }

    /** Asks for the notification permission (Android 13+); if the system will not ask again, opens the app's notification settings instead. */
    @JavascriptInterface
    public boolean askNotif() {
        activity.runOnUiThread(() -> {
            try {
                android.content.SharedPreferences sp = activity.getSharedPreferences("zg_upd", android.content.Context.MODE_PRIVATE);
                boolean can = android.os.Build.VERSION.SDK_INT >= 33 && (!sp.getBoolean("asked", false) || activity.shouldShowRequestPermissionRationale("android.permission.POST_NOTIFICATIONS"));
                if (can) { sp.edit().putBoolean("asked", true).apply(); activity.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 4102); return; }
                android.content.Intent i = new android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, activity.getPackageName());
                activity.startActivity(i);
            } catch (Exception e) { ZgLog.w("update", "askNotif failed: " + e.getClass().getSimpleName()); }
        });
        return true;
    }

    @JavascriptInterface
    public boolean openControls() {
        try { activity.startActivity(new android.content.Intent().setClassName(activity, "com.sanasoftware.zamangames.ControlsActivity").putExtra("player_defaults", PlayerPrefs.snapshot(prefs()))); return true; } catch (Exception e) { ZgLog.w("ctl", "open failed: " + e.getClass().getSimpleName()); return false; }
    }

    @JavascriptInterface
    public String getVersion() { try { return activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName; } catch (Exception e) { return ""; } }

    @JavascriptInterface
    public String getFps() { return prefs().getBoolean("showFps", false) ? prefs().getString("fpsCorner", "tr") : "off"; }

    @JavascriptInterface
    public void setFps(String v) {
        if ("off".equals(v)) prefs().edit().putBoolean("showFps", false).apply();
        else if ("tl".equals(v) || "tr".equals(v) || "bl".equals(v) || "br".equals(v)) prefs().edit().putBoolean("showFps", true).putString("fpsCorner", v).apply();
    }

    @JavascriptInterface
    public String getShape() { String v = prefs().getString("pictureShape", "fill"); return "fill".equals(v) ? "full" : v; }   // same pref the player reads (the old "shape" key was never read by the player)

    @JavascriptInterface
    public void setShape(String s) {
        if ("full".equals(s) || "orig".equals(s) || "43".equals(s)) prefs().edit().putString("pictureShape", "full".equals(s) ? "fill" : s).apply();
    }

    @JavascriptInterface public String getOrient() { return prefs().getString("orient", "auto"); }
    @JavascriptInterface public void setOrient(String v) { if ("auto".equals(v) || "land".equals(v) || "port".equals(v)) prefs().edit().putString("orient", v).apply(); }
    /** Default image filter for every game: "auto", "off" or "sharp" (a game can override it in its own menu). */
    @JavascriptInterface public String getFilter() { return prefs().getString("filter", "auto"); }
    @JavascriptInterface public void setFilter(String v) { if ("auto".equals(v) || "off".equals(v) || "sharp".equals(v)) prefs().edit().putString("filter", v).apply(); }
    @JavascriptInterface public boolean getBattDefault() { return prefs().getBoolean("battDefault", false); }
    @JavascriptInterface public void setBattDefault(boolean on) { prefs().edit().putBoolean("battDefault", on).apply(); }
    @JavascriptInterface public boolean getAutoResume() { return prefs().getBoolean("autoresume", true); }
    @JavascriptInterface public void setAutoResume(boolean on) { prefs().edit().putBoolean("autoresume", on).apply(); }

    // ---- launch ----
    /** intentJson = {component:"pkg/Activity", extras:{ROM:..,LIBRETRO:..}} built by core/intent.js. */
    @JavascriptInterface
    public String launch(String intentJson) {
        try {
            JSONObject j = new JSONObject(intentJson);
            String comp = j.getString("component");
            ComponentName cn = ComponentName.unflattenFromString(comp);
            if (cn == null) return "{\"ok\":false,\"error\":\"bad_component\"}";
            boolean known = false;
            for (String p : RA_PACKAGES) if (p.equals(cn.getPackageName())) known = true;
            if (!known) return "{\"ok\":false,\"error\":\"unknown_package\"}";
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.setComponent(cn);
            JSONObject ex = j.getJSONObject("extras");
            java.util.Iterator<String> it = ex.keys();
            while (it.hasNext()) {
                String k = it.next(), v = ex.getString(k);
                // Newer RetroArch builds refuse cores given as /data/data/<pkg>/..., only /data/user/0/<pkg>/... is accepted
                // (libretro/RetroArch issue 20131). Both name the same folder, so the longer form works everywhere.
                if ("LIBRETRO".equals(k) && v.startsWith("/data/data/")) v = "/data/user/0/" + v.substring("/data/data/".length());
                i.putExtra(k, v);
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            activity.startActivity(i);
            return "{\"ok\":true}";
        } catch (ActivityNotFoundException e) {
            return fail("not_found", e);
        } catch (SecurityException e) {
            return fail("denied", e);
        } catch (Exception e) {
            return fail("launch_failed", e);
        }
    }

    /** Opens RetroArch itself (so the user can download a core). Only our known RetroArch packages. */
    @JavascriptInterface
    public boolean openApp(String pkg) {
        try {
            boolean known = false;
            for (String p : RA_PACKAGES) if (p.equals(pkg)) known = true;
            if (!known) return false;
            Intent i = activity.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) return false;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(i);
            return true;
        } catch (Exception e) { return false; }
    }

    // ---- Arabic voice search (feature module www/features): the system's RecognizerIntent does the mic work,
    // so our manifest needs no RECORD_AUDIO. The result goes back to the page as a "voice" event. ----
    static final int REQ_VOICE = 4103;

    /** True when the device has any speech recognizer activity. The page hides the mic button otherwise. */
    @JavascriptInterface
    public boolean voiceSearchAvailable() {
        try {
            return !activity.getPackageManager().queryIntentActivities(new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0).isEmpty();
        } catch (Exception e) { return false; }
    }

    /** Opens the system recognizer dialog listening for Egyptian Arabic. False (and a voice event) when there is none. */
    @JavascriptInterface
    public boolean startVoiceSearch() {
        try {
            Intent i = new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "ar-EG");
            i.putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "قول اسم اللعبة");
            activity.startActivityForResult(i, REQ_VOICE);
            return true;
        } catch (Exception e) { emit("voice", "{\"ok\":false,\"error\":\"no_recognizer\"}"); return false; }
    }

    /** MainActivity forwards REQ_VOICE results here. */
    void onVoiceResult(int res, Intent data) {
        if (res != Activity.RESULT_OK || data == null) { emit("voice", "{\"ok\":false,\"error\":\"cancelled\"}"); return; }
        java.util.ArrayList<String> r = data.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS);
        String t = (r == null || r.isEmpty()) ? "" : r.get(0).trim();
        if (t.isEmpty()) emit("voice", "{\"ok\":false,\"error\":\"no_match\"}");
        else emit("voice", "{\"ok\":true,\"text\":" + JSONObject.quote(t) + "}");
    }

    /** Error JSON with a short technical detail, shown in the in-app diagnostics log. */
    private String fail(String code, Exception e) {
        String d = e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage());
        if (d.length() > 300) d = d.substring(0, 300);
        android.util.Log.w("ZamanGames", code + " " + d);
        try { return new JSONObject().put("ok", false).put("error", code).put("detail", d).toString(); }
        catch (JSONException x) { return "{\"ok\":false,\"error\":\"" + code + "\"}"; }
    }


    // ---- library: in-app downloader, catalog, Downloads watcher (m24). The app ships no links; every URL is the user's. ----
    private Downloads downloads;
    private final java.util.concurrent.ExecutorService dlPool = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final java.util.concurrent.ExecutorService netPool = java.util.concurrent.Executors.newSingleThreadExecutor();

    private Downloads dl() {
        Downloads.appCtx = activity.getApplicationContext(); if (downloads == null) downloads = new Downloads(new File(android.os.Environment.getExternalStorageDirectory(), "ZamanGames"), (n, j) -> emit(n, j));
        return downloads;
    }

    /** Starts (or resumes) a download. system may be "" (decided by the file extension). Returns {"ok":true,"id":..}. */
    @JavascriptInterface
    public String startDownload(String url, String system, String name) {
        if (!Downloads.isHttp(url)) return "{\"ok\":false,\"error\":\"bad_link\"}";
        if (!hasAllFiles()) return "{\"ok\":false,\"error\":\"no_access\"}";
        String id = "d" + System.currentTimeMillis() % 100000000L + (int) (Math.random() * 100);
        ensureFolders();
        dl().start(id, url, system == null ? "" : system, name == null ? "" : name);
        return "{\"ok\":true,\"id\":\"" + id + "\"}";
    }

    @JavascriptInterface
    public void cancelDownload(String id) { if (downloads != null) downloads.cancel(id); }

    /** System id from a file name, or "" when the extension does not decide it. */
    @JavascriptInterface
    public String systemForName(String name) { return Downloads.systemForName(name); }

    /** Optional catalog the user can edit by hand: ZamanGames/catalog.json. */
    @JavascriptInterface
    public String readLocalCatalog() {
        try {
            File f = new File(android.os.Environment.getExternalStorageDirectory(), "ZamanGames/catalog.json");
            if (!f.isFile() || f.length() > 2000000) return "";
            return new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) { return ""; }
    }

    private File catalogCache() { return new File(activity.getFilesDir(), "catalog-cache.json"); }

    @JavascriptInterface
    public String getCatalogCache() {
        try { File f = catalogCache(); return f.isFile() ? new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : ""; } catch (Exception e) { return ""; }
    }

    /** Fetches the catalog JSON from the address the user typed, checks it parses, caches it. Emits "catalog". */
    @JavascriptInterface
    public void fetchCatalog(final String url) {
        netPool.execute(() -> {
            try {
                if (!Downloads.isHttp(url)) { emit("catalog", "{\"ok\":false,\"error\":\"bad_link\"}"); return; }
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(Downloads.secure(url)).openConnection();
                c.setConnectTimeout(12000); c.setReadTimeout(15000);
                c.setRequestProperty("Accept-Encoding", "identity");
                if (c.getResponseCode() != 200) { emit("catalog", "{\"ok\":false,\"error\":\"http_" + c.getResponseCode() + "\"}"); return; }
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                try (java.io.InputStream in = c.getInputStream()) {
                    byte[] b = new byte[8192]; int n;
                    while ((n = in.read(b)) > 0) { bo.write(b, 0, n); if (bo.size() > 2000000) { emit("catalog", "{\"ok\":false,\"error\":\"too_big\"}"); return; } }
                }
                String text = bo.toString("UTF-8");
                new JSONObject(text);
                java.nio.file.Files.write(catalogCache().toPath(), text.getBytes(StandardCharsets.UTF_8));
                emit("catalog", "{\"ok\":true,\"json\":" + JSONObject.quote(text) + "}");
            } catch (JSONException e) { emit("catalog", "{\"ok\":false,\"error\":\"bad_json\"}"); }
            catch (Exception e) { ZgLog.w("catalog", "fetch failed", e); emit("catalog", "{\"ok\":false,\"error\":\"network\"}"); }
        });
    }

    /** Game files sitting in the Download folder whose extension says which console they are. Needs all-files access. */
    @JavascriptInterface
    public String scanDownloads() {
        JSONArray out = new JSONArray();
        try {
            if (!hasAllFiles()) return "[]";
            File[] list = new File(android.os.Environment.getExternalStorageDirectory(), "Download").listFiles();
            if (list != null) for (File f : list) {
                if (!f.isFile() || f.getName().endsWith(".part") || f.getName().endsWith(".crdownload")) continue;
                if (System.currentTimeMillis() - f.lastModified() < 4000) continue;   // still being written
                String sys = Downloads.systemForName(f.getName());
                if (sys.isEmpty() && f.getName().toLowerCase().endsWith(".zip") && f.length() < 536870912L) sys = Downloads.systemForZip(f);
                if (sys.isEmpty() && !Downloads.isSharedDiscExt(f.getName())) continue;   // disc images: the page decides the system
                if (out.length() >= 50) continue;
                JSONObject si = sys.isEmpty() && f.length() > 64 ? Downloads.sniffInfo(f) : new JSONObject();
                String sniff = si.optString("sniff", "");
                out.put(new JSONObject().put("name", f.getName()).put("path", f.getAbsolutePath()).put("system", sys).put("sniff", sniff).put("kind", si.optString("kind", "")).put("lsize", si.optLong("lsize", f.length())).put("size", f.length()));
            }
        } catch (Exception e) { ZgLog.w("downloads", "scan failed", e); }
        return out.toString();
    }

    /** Looks inside one game file (under ZamanGames or Download) and says which console it is: {sniff, kind, lsize}. */
    @JavascriptInterface
    public String sniffGame(String path) {
        try {
            File f = new File(path).getCanonicalFile();
            File ext = android.os.Environment.getExternalStorageDirectory();
            String p = f.getPath();
            if (!f.isFile() || !(p.startsWith(new File(ext, "ZamanGames").getPath() + "/") || p.startsWith(new File(ext, "Download").getPath() + "/"))) return "{\"sniff\":\"\"}";
            return Downloads.sniffInfo(f).toString();
        } catch (Exception e) { return "{\"sniff\":\"\"}"; }
    }

    /** Moves the chosen files (from scanDownloads) into ZamanGames/<System>. Only paths inside Download are touched. */
    @JavascriptInterface
    public String moveDownloads(String json) {
        int moved = 0;
        try {
            File dlDir = new File(android.os.Environment.getExternalStorageDirectory(), "Download");
            File root = new File(android.os.Environment.getExternalStorageDirectory(), "ZamanGames");
            if (!hasAllFiles()) return "{\"ok\":false,\"error\":\"no_access\"}";
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                File src = new File(o.getString("path"));
                String dir = Downloads.DIR.get(o.getString("system"));
                if (dir == null || !src.isFile() || !dlDir.equals(src.getParentFile())) continue;
                File td = new File(root, dir); td.mkdirs();
                if (src.getName().toLowerCase().endsWith(".zip")) {
                    File rom = Downloads.extractRom(src, td, o.getString("system"));
                    if (rom != null) { src.delete(); moved++; }
                    continue;
                }
                if (src.getName().toLowerCase().endsWith(".cue")) {   // the .bin files the .cue lists travel with it
                    for (String line : new String(java.nio.file.Files.readAllBytes(src.toPath()), StandardCharsets.ISO_8859_1).split("\\r?\\n")) {
                        java.util.regex.Matcher m = java.util.regex.Pattern.compile("FILE\\s+\"([^\"]+)\"", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(line);
                        if (m.find()) { String ref = m.group(1).replace('\\', '/'); if (!ref.contains("/") && !ref.contains("..")) { File b = new File(dlDir, ref); if (b.isFile()) b.renameTo(new File(td, ref)); } }
                    }
                }
                File dest = Downloads.uniqueFile(td, src.getName());
                boolean mv = src.renameTo(dest);
                if (!mv) { java.nio.file.Files.copy(src.toPath(), dest.toPath()); mv = src.delete(); }
                if (mv) { moved++; String title = o.optString("title", ""); if (!title.isEmpty()) Covers.saveTitle(activity, dest.getAbsolutePath(), title); }
            }
        } catch (Exception e) { return fail("move_failed", e); }
        return "{\"ok\":true,\"moved\":" + moved + "}";
    }


    /** The user's game links (id -> url) live in two places: app storage and ZamanGames/.zg-links.json, which survives an uninstall. */
    private File linksLocal() { return new File(activity.getFilesDir(), "links.json"); }
    private File linksShared() { return new File(android.os.Environment.getExternalStorageDirectory(), "ZamanGames/.zg-links.json"); }

    @JavascriptInterface
    public boolean saveLinks(String json) {
        try {
            if (json == null || json.length() > 1000000) return false;
            new JSONObject(json);
            byte[] b = json.getBytes(StandardCharsets.UTF_8);
            java.nio.file.Files.write(linksLocal().toPath(), b);
            if (hasAllFiles()) { File f = linksShared(); f.getParentFile().mkdirs(); java.nio.file.Files.write(f.toPath(), b); }
            if (gsync != null) gsync.syncNow();
            return true;
        } catch (Exception e) { return false; }
    }

    /** Returns the saved links JSON ("{}" when none). The shared copy wins when it is newer (after a reinstall). */
    @JavascriptInterface
    public String loadLinks() {
        try {
            File l = linksLocal(), s = hasAllFiles() ? linksShared() : null;
            File pick = (s != null && s.isFile() && (!l.isFile() || s.lastModified() > l.lastModified())) ? s : (l.isFile() ? l : null);
            if (pick == null || pick.length() > 1000000) return "{}";
            String t = new String(java.nio.file.Files.readAllBytes(pick.toPath()), StandardCharsets.UTF_8);
            new JSONObject(t);
            return t;
        } catch (Exception e) { return "{}"; }
    }

    // ---- optional Google sync (m30) ----
    private GoogleSync gsync;
    GoogleSync gs() {
        if (gsync == null) gsync = new GoogleSync(activity, prefs(), (n, j) -> emit(n, j), () -> loadLinks(), j -> saveLinks(j));
        return gsync;
    }
    @JavascriptInterface public String googleStatus() { return gs().status(); }
    @JavascriptInterface public boolean googleSignIn() { return gs().startSignIn(); }
    void onGoogleRedirect(android.net.Uri u) { gs().onRedirect(u); }
    @JavascriptInterface public void googleSignOut() { gs().signOut(); }
    @JavascriptInterface public void googleSync() { gs().syncNow(); }
    void onGoogleResult(int res, Intent data) { gs().onActivityResult(res, data); }

    /** Writes ZamanGames/catalog.json for the user to fill in (only if it does not exist yet). Returns the path or "". */
    @JavascriptInterface
    public String writeCatalogTemplate(String json) {
        try {
            if (!hasAllFiles() || json == null || json.length() > 500000) return "";
            new JSONObject(json);
            ensureFolders();
            File f = new File(android.os.Environment.getExternalStorageDirectory(), "ZamanGames/catalog.json");
            if (!f.exists()) java.nio.file.Files.write(f.toPath(), json.getBytes(StandardCharsets.UTF_8));
            return f.getAbsolutePath();
        } catch (Exception e) { return ""; }
    }

    private void emit(String name, String json) {
        final String js = "window.onZamanEvent&&window.onZamanEvent(" + JSONObject.quote(name) + "," + json + ")";
        activity.runOnUiThread(() -> web.evaluateJavascript(js, null));
    }
}
