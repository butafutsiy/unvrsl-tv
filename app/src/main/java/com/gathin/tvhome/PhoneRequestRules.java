package com.gathin.tvhome;
import java.util.Arrays;

/** Shared pure request rules for the local remote, tested without Android runtime. */
final class PhoneRequestRules {
    private PhoneRequestRules(){}
    static boolean postPath(String path){return Arrays.asList("/key","/state","/settings","/profile").contains(path);}
    static boolean length(String path,int n){return n>0&&n<=("/key".equals(path)?16:"/profile".equals(path)||"/state".equals(path)?128:8192);}
    static boolean origin(String host,String actual,String origin){return host!=null&&host.equals(actual)&&("http://"+host).equals(origin);}
    static boolean key(String key){return Arrays.asList("up","down","left","right","ok","back","home","hub").contains(key);}
}
