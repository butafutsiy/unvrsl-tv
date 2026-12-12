package com.unvrsl.tv;
import java.net.URI;
import java.util.*;
final class SmartPolicy {
    static final String[] SCENES={"Обычный","Cinema","Morning","Night","Gaming"};
    static final Set<String> COMMANDS=new HashSet<>(Arrays.asList("up","down","left","right","ok","back","home","volup","voldown","mute","control","vpn","text","clipboard"));
    static int scene(int chosen,boolean auto,int hour){chosen=Math.max(0,Math.min(4,chosen));return auto?(hour>=22||hour<6?3:hour<10?2:hour>=19?1:hour>=16?4:chosen):chosen;}
    static boolean minimal(int scene){return scene==1||scene==3||scene==4;}
    static boolean command(String key,String text){return COMMANDS.contains(key)&&text.length()<=2000&&((key.equals("text")||key.equals("clipboard"))||text.isEmpty());}
    static boolean pin(String expected,String actual){return actual!=null&&java.security.MessageDigest.isEqual(expected.getBytes(java.nio.charset.StandardCharsets.US_ASCII),actual.getBytes(java.nio.charset.StandardCharsets.US_ASCII));}
    static boolean feed(String url){try{URI u=URI.create(url);return url.length()<=500&&"https".equalsIgnoreCase(u.getScheme())&&u.getHost()!=null&&u.getHost().contains(".")&&u.getUserInfo()==null&&u.getFragment()==null&&(u.getPort()==-1||u.getPort()==443);}catch(Exception e){return false;}}
    static boolean zipHeader(byte[] b){return b.length>=4&&b[0]==80&&b[1]==75&&b[2]==3&&b[3]==4;}
}
