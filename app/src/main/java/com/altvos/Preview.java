package com.altvos;

import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Surface;

// The GL thread owns SurfaceTexture. All MediaPlayer operations run on one looper.
final class Preview {
    private final LauncherActivity host;
    private final HandlerThread thread = new HandlerThread("altvos-preview");
    private Handler handler;
    private Session current;
    private boolean paused;
    private final class Session {
        final String url;
        final SurfaceTexture texture;
        final Surface surface;
        final long started = SystemClock.elapsedRealtime();
        final float[] matrix = new float[16];
        volatile boolean hold, audible, closed, available, failed, finished;
        boolean visible, ready;
        MediaPlayer player;

        Session(int id, String path) {
            url = path;
            texture = new SurfaceTexture(id);
            texture.setOnFrameAvailableListener(t -> available = true, handler);
            surface = new Surface(texture);
            handler.postDelayed(this::prepare, 320);
        }

        void prepare() {
            if (closed) return;
            try {
                MediaPlayer p = player = new MediaPlayer();
                p.setSurface(surface);
                p.setVolume(0,0);
                p.setOnErrorListener((mp,what,extra) -> { failed = true; return true; });
                p.setOnCompletionListener(mp -> finished = true);
                p.setOnPreparedListener(mp -> {
                    if (closed) return;
                    try { ready=true; update(); }
                    catch (RuntimeException error) { failed = true; }
                });
                Uri uri = Uri.parse(url);
                if ("https".equals(uri.getScheme())) p.setDataSource(url);
                else { failed = true; return; }
                if (!closed) p.prepareAsync();
            } catch (Exception error) { failed = true; }
        }

        void update() {
            if (player == null || !ready || closed || failed || finished) return;
            float gain = audible ? 1f : 0f;
            try {
                player.setVolume(gain,gain);
                if (hold && player.isPlaying()) player.pause();
                if (!hold && !player.isPlaying()) player.start();
            } catch (RuntimeException error) { failed=true; }
        }

        void close() {
            closed = true;
            handler.post(() -> {
                if (player!=null) player.release();
                surface.release();
                texture.release();
            });
        }
    }

    Preview(LauncherActivity host) { this.host = host; }

    synchronized void stop() {
        if (current!=null) current.close();
        current = null;
    }

    synchronized void pause(boolean value) {
        paused = value;
        if (paused) stop();
    }

    synchronized void destroy() {
        pause(true);
        if (handler!=null) thread.quitSafely();
    }

    // Return 0 while preparing, 1 for a usable texture, 2 at end, -1 for fallback.
    synchronized int frame(int id,String url,boolean sound,boolean hold,float[] transform) {
        if (paused || url.isEmpty()) { stop(); return 0; }
        if (handler==null) { thread.start(); handler = new Handler(thread.getLooper()); }
        if (current==null || !current.url.equals(url)) {
            stop();
            current = new Session(id,url);
        }
        Session s = current;
        if (s.failed || (!s.visible && SystemClock.elapsedRealtime()-s.started>10000)) {
            stop(); return -1;
        }
        if (s.finished) { stop(); return 2; }
        if (s.audible!=sound || hold!=s.hold) {
            s.audible=sound;s.hold=hold;
            handler.post(s::update);
        }
        if (s.available) {
            s.available=false;
            s.texture.updateTexImage();
            s.texture.getTransformMatrix(s.matrix);
            s.visible=true;
        }
        if (s.visible) System.arraycopy(s.matrix,0,transform,0,16);
        return s.visible ? 1 : 0;
    }
}
