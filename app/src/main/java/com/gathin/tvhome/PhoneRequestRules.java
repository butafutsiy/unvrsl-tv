package com.gathin.tvhome;
import java.util.Arrays;

/** Shared pure request rules for the local remote, tested without Android runtime. */
final class PhoneRequestRules {
    private PhoneRequestRules(){}
    static boolean postPath(String path){return Arrays.asList("/key","/state","/settings","/profile","/upload-wallpaper","/upload-apk","/upload-depth","/depth-gallery","/depth-apply","/apps","/launch","/vpn-status","/vpn-toggle","/status","/preview","/restart","/order","/screen","/favorite","/text","/clipboard","/network-health","/news","/todo").contains(path);}
    static boolean upload(String path){return "/upload-wallpaper".equals(path)||"/upload-apk".equals(path)||"/upload-depth".equals(path);}
    static boolean length(String path,int n){return n>0&&n<=("/upload-wallpaper".equals(path)?32*1024*1024:"/upload-apk".equals(path)?128*1024*1024:"/upload-depth".equals(path)?8*1024*1024:"/key".equals(path)?16:"/order".equals(path)||"/todo".equals(path)?65536:"/text".equals(path)||"/clipboard".equals(path)?8192:"/network-health".equals(path)||"/news".equals(path)||"/depth-gallery".equals(path)||"/depth-apply".equals(path)?128:"/launch".equals(path)?255:"/profile".equals(path)||"/state".equals(path)||"/apps".equals(path)||"/vpn-status".equals(path)||"/vpn-toggle".equals(path)||"/status".equals(path)||"/preview".equals(path)||"/restart".equals(path)||"/screen".equals(path)?128:8192);}
    static boolean origin(String host,String actual,String origin){return host!=null&&host.equals(actual)&&("http://"+host).equals(origin);}
    static boolean volume(String key){return Arrays.asList("volume_up","volume_down","mute").contains(key);}
    static boolean key(String key){return Arrays.asList("up","down","left","right","ok","back","home","hub","quick","forecast","volume_up","volume_down","mute").contains(key);}
}
