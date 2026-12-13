package com.gathin.tvhome;
final class WatchContinuePolicy {
    private WatchContinuePolicy(){}
    static int progress(long position,long duration){
        if(duration<=0||position<=0||position>=duration)return -1;
        return Math.max(0,Math.min(99,(int)(100.0*position/duration)));
    }
    static boolean scheme(String value){
        if(value==null||value.isEmpty())return false;
        String s=value.toLowerCase(java.util.Locale.ROOT);
        return !java.util.Arrays.asList("file","content","intent","javascript","data","android.resource").contains(s);
    }
}