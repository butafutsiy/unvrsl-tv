package com.altvos;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import java.util.List;

/**
 * Optional, local-only Spotify controls. Polling is caller-driven and throttled, strictly
 * while the launcher is foreground and the user has enabled its Spotify widget. There
 * are no notification reads, session callbacks, tokens persisted or artwork downloads.
 */
public final class SpotifySessions {
    public static final class Snapshot {
        public final String status, title, artist, state, progress;
        public final boolean canPlayPause, canPrevious, canNext;
        public final float fraction;
        public final String nextTrack;
        public final Bitmap artwork; // Optional in-memory, bounded software bitmap from the session only.
        Snapshot(String status, String title, String artist, String state, String progress,
                 boolean canToggle, boolean canPrevious, boolean canNext, Bitmap artwork, float fraction, String nextTrack) {
            this.status = status; this.title = title; this.artist = artist; this.state = state; this.progress = progress;
            this.canPlayPause = canToggle; this.canPrevious = canPrevious; this.canNext = canNext;
            this.artwork = artwork; this.fraction = fraction; this.nextTrack = nextTrack;
        }
    }
    private final Activity host;
    private final ComponentName listener;
    private boolean enabled, foreground;
    private long checkedAt = -1;
    private Snapshot cached = empty("disabled");

    public SpotifySessions(Activity host) {
        this.host = host;
        listener = new ComponentName(host, SpotifyAccessService.class);
    }
    public synchronized void enabled(boolean value) {
        if (enabled == value) return;
        enabled = value;
        invalidate();
    }
    public synchronized void foreground(boolean value) {
        if (foreground == value) return;
        foreground = value;
        invalidate();
    }
    private static Snapshot empty(String reason) {
        return new Snapshot(reason, "", "", "unknown", "", false, false, false, null, -1, "");
    }
    private void invalidate() {
        checkedAt = -1;
        cached = empty(enabled ? (foreground ? "unavailable" : "background") : "disabled");
    }

    private boolean installed(String pkg) {
        try {
            host.getPackageManager().getApplicationInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) { return false; }
    }
    private boolean granted() {
        try {
            if (Build.VERSION.SDK_INT >= 27) {
                NotificationManager nm = host.getSystemService(NotificationManager.class);
                return nm != null && nm.isNotificationListenerAccessGranted(listener);
            }
            // API 26 fallback: only exact component equality, never inspect notifications.
            String value = Settings.Secure.getString(host.getContentResolver(), "enabled_notification_listeners");
            if (value != null) for (String flat : value.split(":"))
                if (listener.equals(ComponentName.unflattenFromString(flat))) return true;
        } catch (RuntimeException ignored) {}
        return false;
    }
    private String blocked() {
        if (!enabled) return "disabled";
        if (!foreground || host.isFinishing() || host.isDestroyed()) return "background";
        if (!installed(SpotifyPolicy.TV) && !installed(SpotifyPolicy.MOBILE)) return "not_installed";
        if (!granted()) return "permission_required";
        return null;
    }
    private static final class Selected {
        final MediaController controller;
        final PlaybackState playback;
        Selected(MediaController controller, PlaybackState playback) {
            this.controller = controller; this.playback = playback;
        }
        int state() { return playback == null ? PlaybackState.STATE_NONE : playback.getState(); }
        long actions() { return playback == null ? 0 : playback.getActions(); }
    }
    private Selected selected() {
        MediaSessionManager manager = host.getSystemService(MediaSessionManager.class);
        if (manager == null) throw new IllegalStateException("Media sessions unavailable");
        List<MediaController> sessions = manager.getActiveSessions(listener);
        Selected best = null;
        if (sessions != null) for (MediaController c : sessions) {
            if (c == null || !SpotifyPolicy.accepts(c.getPackageName())) continue;
            // Do not inspect playback or metadata of any unrelated package.
            Selected candidate = new Selected(c, c.getPlaybackState());
            if (best == null || SpotifyPolicy.rank(candidate.state()) > SpotifyPolicy.rank(best.state()))
                best = candidate;
        }
        return best;
    }
    private static Bitmap artwork(MediaMetadata metadata) {
        if (metadata == null) return null;
        for (String key : new String[]{ MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_ALBUM_ART,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON }) {
            try {
                Bitmap source = metadata.getBitmap(key);
                if (source == null || source.isRecycled()) continue;
                int w = source.getWidth(), h = source.getHeight();
                if (w <= 0 || h <= 0 || w > 4096 || h > 4096 || (long) w * h > 16_777_216L) continue;
                float scale = Math.min(1f, 256f / Math.max(w, h));
                int sw = Math.max(1, Math.round(w * scale)), sh = Math.max(1, Math.round(h * scale));
                Bitmap small = Bitmap.createScaledBitmap(source, sw, sh, true);
                // JNI pixel reads require a non-hardware software bitmap. Never recycle caller data.
                if (small.getConfig() != Bitmap.Config.ARGB_8888) small = small.copy(Bitmap.Config.ARGB_8888, false);
                if (small != null) return small;
            } catch (RuntimeException | OutOfMemoryError ignored) {}
        }
        // Never consult ART_URI, ALBUM_ART_URI or any remote URL.
        return null;
    }
    private static String nextTrack(MediaController controller,PlaybackState playback){
        if(playback==null||playback.getActiveQueueItemId()==android.media.session.MediaSession.QueueItem.UNKNOWN_ID)return "";
        try{
            List<android.media.session.MediaSession.QueueItem> queue=controller.getQueue();
            if(queue==null)return "";
            for(int i=0;i+1<queue.size();i++){
                android.media.session.MediaSession.QueueItem current=queue.get(i),next=queue.get(i+1);
                if(current!=null&&next!=null&&current.getQueueId()==playback.getActiveQueueItemId())
                    return SpotifyPolicy.bounded(next.getDescription().getTitle());
            }
        }catch(RuntimeException ignored){
            // Spotify may withdraw the optional queue independently of playback.
        }
        return "";
    }
    private Snapshot current(Selected s) {
        if (s == null) return empty("no_session");
        MediaMetadata m = s.controller.getMetadata();
        String title = "", artist = "";
        if (m != null) {
            title = SpotifyPolicy.bounded(m.getText(MediaMetadata.METADATA_KEY_TITLE));
            if (title.isEmpty()) title = SpotifyPolicy.bounded(m.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE));
            artist = SpotifyPolicy.bounded(m.getText(MediaMetadata.METADATA_KEY_ARTIST));
            if (artist.isEmpty()) artist = SpotifyPolicy.bounded(m.getText(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE));
        }
        int state = s.state(); long actions = s.actions();
        Bitmap cover = (!title.isEmpty() && title.equals(cached.title) && artist.equals(cached.artist)
                && cached.artwork != null) ? cached.artwork : artwork(m);
        long duration=m==null?0:m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        long position=s.playback==null?-1:SpotifyPolicy.progressPosition(s.playback.getPosition(),duration,state,
                s.playback.getPlaybackSpeed(),s.playback.getLastPositionUpdateTime(),SystemClock.elapsedRealtime());
        String progress=position<0?"":SpotifyPolicy.progressLabel(position,duration);
        return new Snapshot("ready", title, artist, SpotifyPolicy.state(state), progress,
                SpotifyPolicy.command("toggle", state, actions) != SpotifyPolicy.Command.UNSUPPORTED,
                SpotifyPolicy.command("previous", state, actions) != SpotifyPolicy.Command.UNSUPPORTED,
                SpotifyPolicy.command("next", state, actions) != SpotifyPolicy.Command.UNSUPPORTED, cover,
                position<0?-1:position/(float)duration,nextTrack(s.controller,s.playback));
    }
    public synchronized Snapshot snapshot() {
        String blocked = blocked();
        if (blocked != null) {
            invalidate();
            return cached = empty(blocked);
        }
        long now = SystemClock.elapsedRealtime();
        if (checkedAt >= 0 && now - checkedAt < 1000) return cached;
        checkedAt = now;
        try { return cached = current(selected()); }
        catch (RuntimeException e) { return cached = empty(granted() ? "unavailable" : "permission_required"); }
    }
    private boolean start(Intent intent) {
        try { host.startActivity(intent); return true; }
        catch (RuntimeException e) { return false; }
    }
    private String permission() {
        // It is Android's own consent screen, never a programmatic permission grant.
        if (Build.VERSION.SDK_INT >= 30 && start(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listener.flattenToString())))
            return "sent";
        return start(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) ? "sent" : "unavailable";
    }
    private String open() {
        PackageManager pm = host.getPackageManager();
        for (String pkg : new String[]{SpotifyPolicy.TV, SpotifyPolicy.MOBILE}) {
            if (!installed(pkg)) continue;
            Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (i == null) i = pm.getLaunchIntentForPackage(pkg);
            if (i != null && start(i)) return "sent";
        }
        return "unavailable";
    }

    public synchronized String action(String request) {
        String blocked = blocked();
        if ("disabled".equals(blocked) || "background".equals(blocked) || "not_installed".equals(blocked))
            return blocked;
        if ("permission".equals(request)) return permission();
        if ("open".equals(request)) return open();
        if (blocked != null) return blocked;
        if (!"toggle".equals(request) && !"previous".equals(request) && !"next".equals(request))
            return "unsupported";
        try {
            Selected s = selected();
            if (s == null) return "no_session";
            MediaController.TransportControls controls = s.controller.getTransportControls();
            switch (SpotifyPolicy.command(request, s.state(), s.actions())) {
                case PLAY: controls.play(); break;
                case PAUSE: controls.pause(); break;
                case PREVIOUS: controls.skipToPrevious(); break;
                case NEXT: controls.skipToNext(); break;
                case TOGGLE:
                    long now = SystemClock.uptimeMillis();
                    boolean down = s.controller.dispatchMediaButtonEvent(new KeyEvent(now, now,
                            KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0));
                    boolean up = s.controller.dispatchMediaButtonEvent(new KeyEvent(now, SystemClock.uptimeMillis(),
                            KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0));
                    if (!down && !up) return "unavailable";
                    break;
                default: return "unsupported";
            }
            checkedAt = -1; // next snapshot waits for the real session state, never predicts success.
            return "sent";
        } catch (RuntimeException e) {
            invalidate();
            return granted() ? "unavailable" : "permission_required";
        }
    }
}
