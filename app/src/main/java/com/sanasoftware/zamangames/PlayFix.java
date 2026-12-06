package com.sanasoftware.zamangames;

/** Gives the Play! (PS2) core the JavaVM it expects. See native/playfix.c. */
final class PlayFix {
    private PlayFix() { }
    private static boolean loaded;

    /** 0 = done. Negative: -1 core not loadable, -2 symbol missing, -3/-4 JNI, -9 helper library missing. */
    static int apply(String corePath) {
        try {
            if (!loaded) { System.loadLibrary("zgplayfix"); loaded = true; }
            return setVm(corePath);
        } catch (Throwable t) { ZgLog.w("player", "playfix failed", t); return -9; }
    }

    /** Records native crashes (signal, fault address, registers, backtrace as library+offset) into a file; ZgLog.ingestNativeCrash moves it into the log on the next start. */
    static void recordCrashes(android.content.Context c) {
        try {
            if (!loaded) { System.loadLibrary("zgplayfix"); loaded = true; }
            int n = installCrashRecorder(new java.io.File(c.getFilesDir(), "native-crash.txt").getAbsolutePath());
            ZgLog.w("player", "crash recorder installed for " + n + " signals");
        } catch (Throwable t) { ZgLog.w("player", "crash recorder failed", t); }
    }

    /** Called when the player starts to close: native crashes are recorded from now on whatever library they are in, and the native destroy path writes breadcrumb lines to files/zg-crumbs.txt (ZG_CRUMB). */
    static void markDestroying(android.content.Context c) {
        try { if (loaded) setDestroying(); crumb(c, "activity.onDestroy"); } catch (Throwable t) { }
    }
    static void armCrumbs(android.content.Context c) {
        try { android.system.Os.setenv("ZG_CRUMB", new java.io.File(c.getFilesDir(), "zg-crumbs.txt").getAbsolutePath(), true); } catch (Throwable t) { }
    }
    static void crumb(android.content.Context c, String s) {
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(new java.io.File(c.getFilesDir(), "zg-crumbs.txt"), true)) { o.write((s + "\n").getBytes()); } catch (Throwable t) { }
    }

    private static native void setDestroying();
    private static native int setVm(String corePath);
    private static native int installCrashRecorder(String path);
}
