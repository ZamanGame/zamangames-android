package com.sanasoftware.zamangames;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.Scope;
import com.google.android.gms.tasks.Tasks;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Optional Google sign-in + sync of the user's game links and saved moments.
 * Sign-in is the standard browser flow with PKCE (no secret, no Play Services library).
 * Data goes only to the app's hidden Drive folder (scope drive.appdata): the app cannot see any other Drive file.
 */
final class GoogleSync {
    static final int REQ_GOOGLE = 4301;
    static final String DRIVE_APPDATA = "https://www.googleapis.com/auth/drive.appdata";
    static final long MAX_STATE_BYTES = 24L * 1024 * 1024;
    private static final String LINKS_NAME = "zg-links.json";

    private final Activity activity;
    private final SharedPreferences prefs;
    private final File filesDir;
    private final Downloads.Sink sink;
    private final Supplier<String> loadLinks;
    private final Consumer<String> saveLinks;
    /** The refresh token lives encrypted (Android Keystore). An old plain one is migrated on first read. */
    private String refreshToken() {
        String enc = prefs.getString("g_refresh_enc", "");
        if (!enc.isEmpty()) return TokenVault.decrypt(enc);
        String old = prefs.getString("g_refresh", "");
        if (!old.isEmpty()) { saveRefreshToken(old); return old; }
        return "";
    }
    private void saveRefreshToken(String t) {
        if (t == null || t.isEmpty()) return;
        String e = TokenVault.encrypt(t);
        if (e.isEmpty()) { prefs.edit().putString("g_refresh", t).apply(); return; }
        prefs.edit().putString("g_refresh_enc", e).remove("g_refresh").apply();
    }

    private final java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newSingleThreadExecutor();
    private String access = ""; private long accessUntil = 0;

    GoogleSync(Activity a, SharedPreferences prefs, Downloads.Sink sink, Supplier<String> loadLinks, Consumer<String> saveLinks) {
        this.activity = a; this.prefs = prefs; this.filesDir = a.getFilesDir(); this.sink = sink; this.loadLinks = loadLinks; this.saveLinks = saveLinks;
    }

    // ---------------------------------------------------------------- pure helpers (unit tested)

    static String randomToken(int bytes) {
        byte[] b = new byte[bytes]; new SecureRandom().nextBytes(b);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private static String enc(String s) { try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; } }

    /** A synced link is only text the user may tap later: http(s) scheme, one line, bounded length, no spaces. */
    static boolean validLink(String k, String v) {
        if (k == null || k.isEmpty() || k.length() > 300 || v.length() > 2048) return false;
        String l = v.toLowerCase(java.util.Locale.ROOT);
        if (!(l.startsWith("http://") || l.startsWith("https://"))) return false;
        for (int i = 0; i < v.length(); i++) if (Character.isWhitespace(v.charAt(i)) || Character.isISOControl(v.charAt(i))) return false;
        return true;
    }

    /** Remote links first, local links win on the same game. Anything that is not a plain id -> text pair is dropped. */
    static JSONObject mergeLinks(JSONObject remote, JSONObject local) {
        JSONObject out = new JSONObject();
        try {
            for (JSONObject src : new JSONObject[]{remote, local}) {
                if (src == null) continue;
                Iterator<String> it = src.keys();
                while (it.hasNext()) { String k = it.next(); Object v = src.get(k); if (v instanceof String && validLink(k, (String) v)) out.put(k, v); }
            }
        } catch (Exception ignored) { ZgLog.w("gsync", "ignored error at line 73", ignored); }
        return out;
    }

    /** Remote file name for a saved moment: st~<game key>~<slot>.state. Returns {key, slot} or null. */
    static String[] parseStateName(String n) {
        if (n == null || !n.startsWith("st~") || !n.endsWith(".state")) return null;
        String[] p = n.substring(3, n.length() - 6).split("~");
        if (p.length != 2 || !p[0].matches("-?[0-9a-f]{1,9}") || !p[1].matches("(auto|slot[1-4])")) return null;
        return p;
    }

    // ---------------------------------------------------------------- sign in / out (Google Play services authorization, no secret)

    boolean signedIn() { return prefs.getBoolean("g_in", false); }
    String email() { return prefs.getString("g_email", ""); }

    String status() {
        try { return new JSONObject().put("signedIn", signedIn()).put("email", email()).put("name", prefs.getString("g_name", "")).put("pic", avatar()).put("last", prefs.getLong("g_last", 0)).toString(); }
        catch (Exception e) { return "{}"; }
    }

    private static AuthorizationRequest request() {
        java.util.List<Scope> scopes = new java.util.ArrayList<>();
        scopes.add(new Scope(DRIVE_APPDATA)); scopes.add(new Scope("email")); scopes.add(new Scope("profile"));
        return AuthorizationRequest.builder().setRequestedScopes(scopes).build();
    }

    /** Opens Google's own account chooser and consent sheet (it always lists the accounts on the phone). */
    private static volatile long authT0; private static volatile String authTx = "";
    private void stage(String ev, String kv) { ZgLog.w("gsync", ev + " tx=" + authTx + " t=" + (authT0 == 0 ? 0 : System.currentTimeMillis() - authT0) + "ms " + kv); }
    private static String errDetail(Throwable e) {
        String m = String.valueOf(e.getMessage()); if (m.length() > 160) m = m.substring(0, 160);
        String d = "exc=" + e.getClass().getName() + " msg=" + m;
        if (e instanceof com.google.android.gms.common.api.ApiException) { com.google.android.gms.common.api.ApiException a = (com.google.android.gms.common.api.ApiException) e; d += " status_code=" + a.getStatusCode() + " status_msg=" + a.getStatus().getStatusMessage() + " status_text=" + com.google.android.gms.common.api.CommonStatusCodes.getStatusCodeString(a.getStatusCode()); }
        return d;
    }
    private String authEnv() {
        StringBuilder b = new StringBuilder("sdk=" + android.os.Build.VERSION.SDK_INT + " device=" + android.os.Build.MODEL);
        try { b.append(" gms=").append(activity.getPackageManager().getPackageInfo("com.google.android.gms", 0).versionName); } catch (Throwable t) { b.append(" gms=missing"); }
        try {
            android.content.pm.PackageInfo o = activity.getPackageManager().getPackageInfo(activity.getPackageName(), android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
            StringBuilder hx = new StringBuilder(); for (byte x : java.security.MessageDigest.getInstance("SHA-256").digest(o.signingInfo.getApkContentsSigners()[0].toByteArray())) hx.append(String.format("%02x", x));
            b.append(" pkg=").append(activity.getPackageName()).append(" cert_sha256=").append(hx.substring(0, 16));
        } catch (Throwable t) { b.append(" cert=unreadable"); }
        return b.toString();
    }

    private static volatile boolean authRetried;
    boolean startSignIn() {
        if (authT0 != 0 && System.currentTimeMillis() - authT0 < 8000) { stage("AUTH_DUPLICATE_IGNORED", "a sign-in started less than 8s ago"); return true; }
        authRetried = false;
        authT0 = System.currentTimeMillis(); authTx = Long.toHexString(System.nanoTime() & 0xffffffffL);
        stage("AUTH_BUTTON_CLICKED", authEnv());
        // gms_8 UNREGISTERED_ON_API_CONSOLE means this signing key is not in the Google Cloud project: the Play-services sheet
        // can only fail again on the same build, so go straight to the browser path that does work. A new build tries GMS once more.
        if (prefs.getInt("g_skip_gms_vc", -1) == BuildConfig.VERSION_CODE && startBrowserSignIn()) {
            stage("AUTH_GMS_SKIPPED", "last attempt was gms_8 (UNREGISTERED_ON_API_CONSOLE) on vc=" + BuildConfig.VERSION_CODE);
            return true;
        }
        stage("AUTH_REQUEST_CREATED", "api=AuthorizationClient scopes=drive.appdata,email,profile");
        try {
            Identity.getAuthorizationClient(activity).authorize(request())
                    .addOnSuccessListener(r -> {
                        stage("AUTH_PROVIDER_RETURNED", "has_resolution=" + r.hasResolution() + " has_token=" + (r.getAccessToken() != null));
                        try {
                            if (r.hasResolution() && r.getPendingIntent() != null) { stage("AUTH_ACTIVITY_STARTED", "request=" + REQ_GOOGLE); activity.startIntentSenderForResult(r.getPendingIntent().getIntentSender(), REQ_GOOGLE, null, 0, 0, 0); }
                            else onAuthorized(r);
                        } catch (Exception e) { ZgLog.w("gsync", "resolution failed", e); event("error", "gms_ui", ""); }
                    })
                    .addOnFailureListener(e -> { ZgLog.w("gsync", "authorize failed", e); stage("AUTH_FAILED", "stage=authorize code=" + errCode(e) + " " + errDetail(e)); if (e instanceof com.google.android.gms.common.api.ApiException && ((com.google.android.gms.common.api.ApiException) e).getStatusCode() == 8) prefs.edit().putInt("g_skip_gms_vc", BuildConfig.VERSION_CODE).apply(); if (!startBrowserSignIn()) event("error", errCode(e), ""); });
            return true;
        } catch (Throwable e) { ZgLog.w("gsync", "no play services?", e); event("error", "gms_missing", ""); return false; }
    }

    private static String errCode(Exception e) {
        if (e instanceof com.google.android.gms.common.api.ApiException) return "gms_" + ((com.google.android.gms.common.api.ApiException) e).getStatusCode();
        return "network";
    }

    /** MainActivity forwards the consent sheet's result here. */
    void onActivityResult(int res, Intent data) {
        ZgLog.w("gsync", "consent result=" + res + " data=" + (data != null));
        stage("AUTH_ACTIVITY_RESULT", "result_code=" + res + " has_data=" + (data != null));
        if (res == Activity.RESULT_OK && data != null) {
            try { onAuthorized(Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(data)); return; }
            catch (Exception e) { ZgLog.w("gsync", "result failed", e); stage("AUTH_FAILED", "stage=result_parse " + errDetail(e)); }
        }
        // The sheet can report "cancelled" even though the user already agreed: ask again without any screen.
        String code = "cancelled";
        if (data != null) {
            try { Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(data); }
            catch (com.google.android.gms.common.api.ApiException e) { code = "gms_" + e.getStatusCode(); stage("AUTH_FAILED", "stage=consent_result code=" + code + " " + errDetail(e)); if (e.getStatusCode() == 8) prefs.edit().putInt("g_skip_gms_vc", BuildConfig.VERSION_CODE).apply(); }
            catch (Exception ignored) { ZgLog.w("gsync", "ignored error at line 133", ignored); }
        }
        final String fallback = code;
        if (code.startsWith("gms_") && startBrowserSignIn()) return;
        // one silent retry per sign-in; a second cancel is the user's answer
        if (authRetried) { stage("AUTH_FAILED", "stage=consent_result code=cancelled retry=used"); event("error", fallback, ""); return; }
        authRetried = true;
        Identity.getAuthorizationClient(activity).authorize(request())
                .addOnSuccessListener(r -> { if (!r.hasResolution() && r.getAccessToken() != null) onAuthorized(r); else event("error", fallback, ""); })
                .addOnFailureListener(e -> event("error", "cancelled".equals(fallback) ? errCode(e) : fallback, ""));
    }

    private void onAuthorized(AuthorizationResult r) {
        final String t = r.getAccessToken();
        stage("AUTH_CREDENTIAL_RECEIVED", "has_token=" + (t != null && !t.isEmpty()));
        if (t == null || t.isEmpty()) { event("error", "no_token", ""); return; }
        access = t; accessUntil = System.currentTimeMillis() + 45 * 60 * 1000L;
        String mail0 = "";
        try { if (r.toGoogleSignInAccount() != null && r.toGoogleSignInAccount().getEmail() != null) mail0 = r.toGoogleSignInAccount().getEmail(); } catch (Exception ignored) { }
        prefs.edit().putBoolean("g_in", true).putString("g_email", mail0).apply();
        pool.execute(() -> {
            fetchProfile(t);
            stage("AUTH_COMPLETED", "path=authorization_client");
            event("signed_in", "", email());
            syncNow();
        });
    }

    private File avatarFile() { return new File(filesDir, "g-avatar.jpg"); }

    /** data: URL of the saved account picture, or "". */
    private String avatar() {
        try { File f = avatarFile(); if (!f.exists() || f.length() > 400000) return ""; return "data:image/jpeg;base64," + android.util.Base64.encodeToString(java.nio.file.Files.readAllBytes(f.toPath()), android.util.Base64.NO_WRAP); }
        catch (Exception e) { return ""; }
    }

    /** Name, email and picture of the signed-in account (scopes email + profile). Failures are fine: the screen just shows less. */
    private void fetchProfile(String t) {
        try {
            HttpURLConnection h = (HttpURLConnection) new URL("https://www.googleapis.com/oauth2/v3/userinfo").openConnection();
            h.setRequestProperty("Authorization", "Bearer " + t); h.setConnectTimeout(8000); h.setReadTimeout(10000);
            int pc = h.getResponseCode(); stage("AUTH_BACKEND_RESPONSE", "call=userinfo http=" + pc);
            if (pc != 200) { h.disconnect(); return; }
            JSONObject o = new JSONObject(new String(readAll(h.getInputStream()), StandardCharsets.UTF_8)); h.disconnect();
            SharedPreferences.Editor ed = prefs.edit();
            if (o.optString("email").length() > 0) ed.putString("g_email", o.optString("email"));
            ed.putString("g_name", o.optString("name", ""));
            ed.apply();
            String pic = o.optString("picture", "");
            if (pic.startsWith("https://") && pic.contains(".googleusercontent.com/")) {
                HttpURLConnection p = (HttpURLConnection) new URL(pic).openConnection(); p.setConnectTimeout(8000); p.setReadTimeout(10000);
                if (p.getResponseCode() == 200) { byte[] b = readAll(p.getInputStream()); if (b.length > 0 && b.length < 400000) java.nio.file.Files.write(avatarFile().toPath(), b); }
                p.disconnect();
            }
        } catch (Exception e) { ZgLog.w("gsync", "profile failed", e); }
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[8192]; int n;
        while ((n = in.read(b)) > 0) o.write(b, 0, n);
        in.close(); return o.toByteArray();
    }

    void signOut() {
        final String t = access;
        access = ""; accessUntil = 0;
        prefs.edit().remove("g_refresh").remove("g_refresh_enc").remove("g_in").remove("g_email").remove("g_name").remove("g_last").apply(); avatarFile().delete();
        try { if (!t.isEmpty()) com.google.android.gms.auth.GoogleAuthUtil.clearToken(activity, t); } catch (Throwable ignored) { }
        event("signed_out", "", "");
    }

    /** A fresh access token. Google Play services hands it out silently once the user agreed. */
    private String token() throws Exception {
        if (!access.isEmpty() && System.currentTimeMillis() < accessUntil) return access;
        if (!signedIn()) throw new IllegalStateException("not_signed_in");
        String rt = refreshToken();
        if (!rt.isEmpty()) {
            JSONObject o = postForm("https://oauth2.googleapis.com/token", "client_id=" + enc(CLIENT_ID) + "&grant_type=refresh_token&refresh_token=" + enc(rt));
            if (o == null || o.optString("access_token").isEmpty()) { signOut(); throw new IllegalStateException("relogin"); }
            access = o.optString("access_token"); accessUntil = System.currentTimeMillis() + Math.max(60, o.optInt("expires_in", 3000) - 120) * 1000L;
            return access;
        }
        AuthorizationResult r = Tasks.await(Identity.getAuthorizationClient(activity).authorize(request()), 30, java.util.concurrent.TimeUnit.SECONDS);
        if (r.hasResolution() || r.getAccessToken() == null) { signOut(); throw new IllegalStateException("relogin"); }
        access = r.getAccessToken(); accessUntil = System.currentTimeMillis() + 45 * 60 * 1000L;
        return access;
    }

    // ---------------------------------------------------------------- sync

    private volatile boolean syncing = false;

    void syncNow() {
        if (!signedIn() || syncing) return;
        syncing = true;
        pool.execute(() -> {
            event("syncing", "", email());
            int up = 0, down = 0;
            try {
                Map<String, String[]> remote = list();   // name -> {id, modifiedMillis, size}
                // links: merge both sides, keep the union
                JSONObject local = parseObj(loadLinks.get());
                String[] rl = remote.get(LINKS_NAME);
                JSONObject rem = rl == null ? new JSONObject() : parseObj(new String(download(rl[0]), StandardCharsets.UTF_8));
                JSONObject merged = mergeLinks(rem, local);
                if (!merged.toString().equals(local.toString())) { saveLinks.accept(merged.toString()); down++; }
                if (!merged.toString().equals(rem.toString())) { upload(LINKS_NAME, rl == null ? null : rl[0], merged.toString().getBytes(StandardCharsets.UTF_8)); up++; }
                // saved moments
                File states = new File(filesDir, "states");
                File[] games = states.listFiles();
                if (games != null) for (File g : games) {
                    File[] fs = g.listFiles(); if (fs == null) continue;
                    for (File f : fs) {
                        if (!f.getName().endsWith(".state") || f.length() > MAX_STATE_BYTES || f.length() == 0) continue;
                        String rn = "st~" + g.getName() + "~" + f.getName();
                        if (parseStateName(rn) == null) continue;
                        String[] r = remote.get(rn);
                        if (r == null || f.lastModified() > Long.parseLong(r[1]) + 2000) {
                            long mt = upload(rn, r == null ? null : r[0], java.nio.file.Files.readAllBytes(f.toPath()));
                            if (mt > 0) f.setLastModified(mt);
                            up++;
                        }
                    }
                }
                for (Map.Entry<String, String[]> e : remote.entrySet()) {
                    String[] p = parseStateName(e.getKey()); if (p == null) continue;
                    if (Long.parseLong(e.getValue()[2]) > MAX_STATE_BYTES) continue;
                    File f = new File(new File(states, p[0]), p[1] + ".state");
                    long rm = Long.parseLong(e.getValue()[1]);
                    if (!f.exists() || rm > f.lastModified() + 2000) {
                        f.getParentFile().mkdirs();
                        File t = new File(f.getPath() + ".tmp");
                        java.nio.file.Files.write(t.toPath(), download(e.getValue()[0]));
                        if (t.renameTo(f)) { f.setLastModified(rm); down++; }
                    }
                }
                prefs.edit().putLong("g_last", System.currentTimeMillis()).apply();
                event("done", up + "," + down, email());
            } catch (IllegalStateException e) { event("error", String.valueOf(e.getMessage()), ""); }
            catch (Exception e) { ZgLog.w("gsync", "sync failed", e); event("error", "network", ""); }
            finally { syncing = false; }
        });
    }

    private static JSONObject parseObj(String t) { try { return t == null || t.isEmpty() ? new JSONObject() : new JSONObject(t); } catch (Exception e) { return new JSONObject(); } }

    private Map<String, String[]> list() throws Exception {
        Map<String, String[]> out = new HashMap<>();
        String page = "";
        do {
            String url = "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&pageSize=200&fields=nextPageToken,files(id,name,modifiedTime,size)" + (page.isEmpty() ? "" : "&pageToken=" + enc(page));
            Resp r = http("GET", url, null, null, token());
            if (r.code != 200) throw new java.io.IOException("list " + r.code);
            JSONObject j = new JSONObject(new String(r.body, StandardCharsets.UTF_8));
            JSONArray a = j.optJSONArray("files");
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject f = a.getJSONObject(i);
                out.put(f.getString("name"), new String[]{f.getString("id"), String.valueOf(java.time.Instant.parse(f.getString("modifiedTime")).toEpochMilli()), f.optString("size", "0")});
            }
            page = j.optString("nextPageToken", "");
        } while (!page.isEmpty());
        return out;
    }

    private byte[] download(String id) throws Exception {
        Resp r = http("GET", "https://www.googleapis.com/drive/v3/files/" + enc(id) + "?alt=media", null, null, token());
        if (r.code != 200) throw new java.io.IOException("download " + r.code);
        return r.body;
    }

    /** Creates (id == null) or replaces a file in the hidden app folder. Returns the new modified time in millis, or 0. */
    private long upload(String name, String id, byte[] data) throws Exception {
        Resp r;
        if (id == null) {
            String b = "zgBoundary" + randomToken(6).replace('-', 'x').replace('_', 'y');
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            o.write(("--" + b + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n" + new JSONObject().put("name", name).put("parents", new JSONArray().put("appDataFolder")) + "\r\n--" + b + "\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            o.write(data);
            o.write(("\r\n--" + b + "--").getBytes(StandardCharsets.UTF_8));
            r = http("POST", "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,modifiedTime", "multipart/related; boundary=" + b, o.toByteArray(), token());
        } else {
            r = http("PATCH", "https://www.googleapis.com/upload/drive/v3/files/" + enc(id) + "?uploadType=media&fields=id,modifiedTime", "application/octet-stream", data, token());
        }
        if (r.code != 200) throw new java.io.IOException("upload " + r.code);
        try { return java.time.Instant.parse(new JSONObject(new String(r.body, StandardCharsets.UTF_8)).getString("modifiedTime")).toEpochMilli(); } catch (Exception e) { return 0; }
    }

    private static final class Resp { int code; byte[] body; }

    private static Resp http(String method, String url, String ctype, byte[] body, String bearer) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000); c.setReadTimeout(60000);
        if ("PATCH".equals(method)) { c.setRequestMethod("POST"); c.setRequestProperty("X-HTTP-Method-Override", "PATCH"); } else c.setRequestMethod(method);
        if (bearer != null) c.setRequestProperty("Authorization", "Bearer " + bearer);
        if (ctype != null) c.setRequestProperty("Content-Type", ctype);
        if (body != null) { c.setDoOutput(true); c.setFixedLengthStreamingMode(body.length); try (OutputStream o = c.getOutputStream()) { o.write(body); } }
        Resp r = new Resp(); r.code = c.getResponseCode();
        InputStream in = r.code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        if (in != null) { byte[] b = new byte[16384]; int n; while ((n = in.read(b)) > 0) bo.write(b, 0, n); in.close(); }
        r.body = bo.toByteArray(); c.disconnect();
        return r;
    }

    // ---------------------------------------------------------------- browser sign-in (used when Play services refuses, e.g. gms_8)
    // Google's own sign-in page in the browser, PKCE, no secret. The redirect comes back as com.sanasoftware.zamangames:/oauth2redirect.
    static final String CLIENT_ID = "9509791108-qtdgn9vu4024t9hcarhujeg7krt77188.apps.googleusercontent.com";
    static final String REDIRECT = "com.sanasoftware.zamangames:/oauth2redirect";

    /** PKCE challenge for a verifier: base64url(sha256(verifier)) without padding. */
    static String pkceChallenge(String verifier) {
        try { return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII))); }
        catch (Exception e) { return verifier; }
    }

    boolean startBrowserSignIn() {
        try {
            String ver = randomToken(48), st = randomToken(16);
            prefs.edit().putString("g_pkce", ver).putString("g_state", st).putLong("g_pkce_t", System.currentTimeMillis()).apply();
            String url = "https://accounts.google.com/o/oauth2/v2/auth?client_id=" + enc(CLIENT_ID) + "&redirect_uri=" + enc(REDIRECT)
                    + "&response_type=code&scope=" + enc(DRIVE_APPDATA + " email profile") + "&code_challenge=" + enc(pkceChallenge(ver))
                    + "&code_challenge_method=S256&access_type=offline&prompt=select_account%20consent&state=" + enc(st);
            Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE);
            activity.startActivity(i);
            ZgLog.w("gsync", "browser sign-in started");
            stage("AUTH_PROVIDER_SELECTED", "path=browser_pkce redirect_scheme=" + REDIRECT.substring(0, REDIRECT.indexOf(':')));
            return true;
        } catch (Throwable e) { ZgLog.w("gsync", "browser sign-in failed to start", e); return false; }
    }

    void onRedirect(android.net.Uri u) {
        final String code = u.getQueryParameter("code"), st = u.getQueryParameter("state"), err = u.getQueryParameter("error");
        final String ver = prefs.getString("g_pkce", ""), want = prefs.getString("g_state", "");
        final long made = prefs.getLong("g_pkce_t", 0);
        prefs.edit().remove("g_pkce").remove("g_state").remove("g_pkce_t").apply();
        if (made == 0 || System.currentTimeMillis() - made > 10 * 60 * 1000L) { stage("AUTH_FAILED", "stage=redirect expired_or_unknown"); event("error", "bad_redirect", ""); return; }
        stage("AUTH_PROVIDER_RETURNED", "path=browser_pkce has_code=" + (code != null) + " error=" + (err == null ? "" : err) + " state_ok=" + want.equals(st));
        if (err != null) { event("error", "cancelled", ""); return; }
        if (code == null || ver.isEmpty() || !want.equals(st)) { event("error", "bad_redirect", ""); return; }
        pool.execute(() -> {
            JSONObject o = postForm("https://oauth2.googleapis.com/token", "client_id=" + enc(CLIENT_ID) + "&code=" + enc(code) + "&code_verifier=" + enc(ver) + "&redirect_uri=" + enc(REDIRECT) + "&grant_type=authorization_code");
            stage("AUTH_BACKEND_RESPONSE", "call=token_exchange ok=" + (o != null && !o.optString("access_token").isEmpty()));
            if (o == null || o.optString("access_token").isEmpty()) { stage("AUTH_FAILED", "stage=token_exchange"); event("error", "no_token", ""); return; }
            access = o.optString("access_token"); accessUntil = System.currentTimeMillis() + Math.max(60, o.optInt("expires_in", 3000) - 120) * 1000L;
            prefs.edit().putBoolean("g_in", true).apply(); saveRefreshToken(o.optString("refresh_token", ""));
            fetchProfile(access);
            stage("AUTH_COMPLETED", "path=browser_pkce"); event("signed_in", "", email());
            syncNow();
        });
    }

    private static JSONObject postForm(String url, String body) {
        try {
            HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
            h.setRequestMethod("POST"); h.setDoOutput(true); h.setConnectTimeout(8000); h.setReadTimeout(12000);
            h.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            h.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
            int c = h.getResponseCode();
            InputStream in = c < 400 ? h.getInputStream() : h.getErrorStream();
            JSONObject o = new JSONObject(new String(readAll(in), StandardCharsets.UTF_8)); h.disconnect();
            return c < 400 ? o : null;
        } catch (Exception e) { ZgLog.w("gsync", "token call failed", e); return null; }
    }

    private void event(String state, String msg, String email) {
        try { sink.emit("gsync", new JSONObject().put("state", state).put("msg", msg).put("email", email).put("last", prefs.getLong("g_last", 0)).toString()); } catch (Exception ignored) { }
    }
}
