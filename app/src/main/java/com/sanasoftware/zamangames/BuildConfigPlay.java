package com.sanasoftware.zamangames;

/** One switch for "this is the Play build" so the core store can be unit tested without BuildConfig. */
final class BuildConfigPlay {
    private BuildConfigPlay() { }
    static boolean on() { return BuildConfig.PLAY; }
}
