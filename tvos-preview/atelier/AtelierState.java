package com.unvrsl.tv.tvos;

/** Small, platform-independent navigation model. Preview actions never alter system Home. */
final class AtelierState {
    enum Screen { WELCOME, HOME, APPS, SETTINGS, DESK }
    Screen screen;
    int group;
    boolean detail;
    AtelierState(boolean seen) { screen = seen ? Screen.HOME : Screen.WELCOME; }
    void open(Screen next) { screen = next; detail = false; }
    boolean back() {
        if (screen == Screen.SETTINGS && detail) { detail = false; return true; }
        if (screen == Screen.APPS || screen == Screen.SETTINGS || screen == Screen.DESK) { open(Screen.HOME); return true; }
        return false;
    }
    static int limit(int n, int lo, int hi) { return Math.min(Math.max(n, lo), hi); }
}
