package com.spotify.tv.android;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.widget.TextView;

/**
 * Disposable emulator-only package identity fixture. Not Spotify; no SDK/accounts,
 * sound, network, streaming, music assets, notification reads or real user data.
 */
public final class FixtureActivity extends Activity {
    private MediaSession session;
    private boolean playing;
    private int index;
    private long actions;
    private void update(String command) {
        String title = "Synthetic track " + (index + 1);
        Bitmap cover = Bitmap.createBitmap(640, 320, Bitmap.Config.ARGB_8888);
        cover.eraseColor(index % 2 == 0 ? Color.MAGENTA : Color.CYAN);
        session.setMetadata(new MediaMetadata.Builder()
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover)
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "QA fixture only").build());
        session.setPlaybackState(new PlaybackState.Builder().setActions(actions)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, 0,
                        playing ? 1f : 0f).build());
        getSharedPreferences("qa", MODE_PRIVATE).edit().putString("last", command)
                .putBoolean("playing", playing).putInt("track", index).apply();
    }
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        TextView view = new TextView(this);
        view.setText("Synthetic media-session fixture. No audio.");
        setContentView(view);
        actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                | PlaybackState.ACTION_SKIP_TO_PREVIOUS;
        if (getIntent().getBooleanExtra("restricted", false)) actions = PlaybackState.ACTION_PLAY;
        playing = !getIntent().getBooleanExtra("paused", false);
        session = new MediaSession(this, "UA-fixture");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { playing = true; update("play"); }
            @Override public void onPause() { playing = false; update("pause"); }
            @Override public void onSkipToNext() { index = (index + 1) % 5; update("next"); }
            @Override public void onSkipToPrevious() { index = (index + 4) % 5; update("previous"); }
        });
        update("initial");
        session.setActive(true);
    }
    @Override public void onDestroy() {
        if (session != null) { session.setActive(false); session.release(); }
        super.onDestroy();
    }
}
