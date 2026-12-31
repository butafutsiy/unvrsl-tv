package com.altvos;

import android.media.session.PlaybackState;

/** Pure decision policy; no session, account or notification access. */
final class SpotifyPolicy {
    static final String TV = "com.spotify.tv.android";
    static final String MOBILE = "com.spotify.music";
    enum Command { PLAY, PAUSE, TOGGLE, PREVIOUS, NEXT, UNSUPPORTED }
    static boolean accepts(String p) { return TV.equals(p) || MOBILE.equals(p); }
    static String state(int s) {
        switch (s) {
            case PlaybackState.STATE_PLAYING: return "playing";
            case PlaybackState.STATE_PAUSED: return "paused";
            case PlaybackState.STATE_BUFFERING:
            case PlaybackState.STATE_CONNECTING: return "buffering";
            case PlaybackState.STATE_STOPPED: return "stopped";
            default: return "unknown";
        }
    }
    static int rank(int s) {
        switch (state(s)) {
            case "playing": return 3;
            case "buffering": return 2;
            case "paused": return 1;
            default: return 0;
        }
    }
    static Command command(String request, int s, long a) {
        if ("previous".equals(request))
            return (a & PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0 ? Command.PREVIOUS : Command.UNSUPPORTED;
        if ("next".equals(request))
            return (a & PlaybackState.ACTION_SKIP_TO_NEXT) != 0 ? Command.NEXT : Command.UNSUPPORTED;
        if (!"toggle".equals(request)) return Command.UNSUPPORTED;
        String state = state(s);
        if ("unknown".equals(state)) return Command.UNSUPPORTED;
        if ("playing".equals(state) || "buffering".equals(state)) {
            if ((a & PlaybackState.ACTION_PAUSE) != 0) return Command.PAUSE;
        } else if ((a & PlaybackState.ACTION_PLAY) != 0) return Command.PLAY;
        return (a & PlaybackState.ACTION_PLAY_PAUSE) != 0 ? Command.TOGGLE : Command.UNSUPPORTED;
    }
    // PlaybackState timestamps and elapsedRealtime share the boot clock.
    static String progress(long position,long duration,int state,float speed,long updated,long now){
        long current=progressPosition(position,duration,state,speed,updated,now);
        return current<0?"":progressLabel(current,duration);
    }
    static long progressPosition(long position,long duration,int state,float speed,long updated,long now){
        if(position<0||duration<=0)return -1;
        if(state==PlaybackState.STATE_PLAYING&&updated>0&&updated<=now&&Float.isFinite(speed)&&speed>0)
            position=(long)(position+(now-updated)*(double)speed);
        return Math.min(position,duration);
    }
    static String progressLabel(long position,long duration){
        return elapsed(position)+" / "+elapsed(duration);
    }
    private static String elapsed(long ms){
        long seconds=ms/1000;
        return seconds/60+":"+(seconds%60<10?"0":"")+seconds%60;
    }
    static String bounded(CharSequence raw) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder();
        raw.toString().codePoints().limit(160).forEach(cp -> {
            if (Character.isISOControl(cp) || Character.getType(cp) == Character.FORMAT
                    || Character.isWhitespace(cp)) out.append(' ');
            else out.appendCodePoint(cp);
        });
        return out.toString().trim();
    }
}
