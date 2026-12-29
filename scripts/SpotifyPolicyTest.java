package com.altvos;

import android.media.session.PlaybackState;
import static com.altvos.SpotifyPolicy.Command.*;

public final class SpotifyPolicyTest {
    private static void check(boolean value, String name) {
        if (!value) throw new AssertionError(name);
    }
    public static void main(String[] args) {
        check(SpotifyPolicy.accepts("com.spotify.tv.android"), "TV package");
        check(SpotifyPolicy.accepts("com.spotify.music"), "mobile package");
        check(!SpotifyPolicy.accepts("com.spotify.tv.android.fake") && !SpotifyPolicy.accepts(null)
                && !SpotifyPolicy.accepts("com.other.music"), "exact allowlist");
        int playing = PlaybackState.STATE_PLAYING, paused = PlaybackState.STATE_PAUSED;
        check(SpotifyPolicy.progress(59000,181000,playing,1,1000,3000).equals("1:01 / 3:01"),"elapsed");
        check(SpotifyPolicy.progress(59000,181000,paused,1,1000,3000).equals("0:59 / 3:01"),"paused");
        check(SpotifyPolicy.progress(59000,60000,playing,2,1000,3000).equals("1:00 / 1:00"),"bounded");
        check(SpotifyPolicy.progress(-1,60000,playing,1,0,0).isEmpty(),"unknown position");
        check(SpotifyPolicy.progress(1,0,playing,1,0,0).isEmpty(),"live");
        long play = PlaybackState.ACTION_PLAY, pause = PlaybackState.ACTION_PAUSE;
        long toggle = PlaybackState.ACTION_PLAY_PAUSE;
        check(SpotifyPolicy.command("toggle", playing, play|pause|toggle) == PAUSE, "pause actual playing");
        check(SpotifyPolicy.command("toggle", paused, play|pause|toggle) == PLAY, "play actual paused");
        check(SpotifyPolicy.command("toggle", playing, play) == UNSUPPORTED, "wrong direction not allowed");
        check(SpotifyPolicy.command("toggle", paused, pause) == UNSUPPORTED, "wrong direction paused");
        check(SpotifyPolicy.command("toggle", paused, toggle) == TOGGLE, "native toggle capability");
        check(SpotifyPolicy.command("toggle", PlaybackState.STATE_NONE, toggle) == UNSUPPORTED, "unknown no toggle");
        check(SpotifyPolicy.command("next", playing, PlaybackState.ACTION_SKIP_TO_NEXT) == NEXT, "next advertised");
        check(SpotifyPolicy.command("previous", playing, PlaybackState.ACTION_SKIP_TO_PREVIOUS) == PREVIOUS, "previous advertised");
        check(SpotifyPolicy.command("next", playing, pause) == UNSUPPORTED, "unadvertised next");
        check(SpotifyPolicy.command("bogus", playing, -1) == UNSUPPORTED, "unknown action");
        check(SpotifyPolicy.rank(playing) > SpotifyPolicy.rank(paused), "active preferred");
        check(SpotifyPolicy.state(PlaybackState.STATE_BUFFERING).equals("buffering"), "truthful buffering");
        check(SpotifyPolicy.bounded(" A\nB\u202eC ").equals("A B C"), "control normalization");
        String longTitle = SpotifyPolicy.bounded("💿".repeat(200));
        check(longTitle.codePointCount(0, longTitle.length()) == 160, "unicode title bound");
        System.out.println("Spotify policy: all assertions passed");
    }
}
