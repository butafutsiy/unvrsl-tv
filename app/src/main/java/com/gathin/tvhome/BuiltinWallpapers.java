package com.gathin.tvhome;

import android.content.Context;
import java.io.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Packaged original landscapes. Extract compressed assets only; no decoding or network at startup. */
final class BuiltinWallpapers {
    private static final String ASSETS="depth_wallpapers";
    private static final String DIR="unvrsl-depth-v2";
    private BuiltinWallpapers(){}
    static synchronized List<File> files(Context context){
        ArrayList<File> result=new ArrayList<>();
        File dir=new File(context.getFilesDir(),DIR);
        if(!dir.isDirectory()&&!dir.mkdirs())return result;
        try{
            String[] assets=context.getAssets().list(ASSETS);
            if(assets==null)return result;
            java.util.Arrays.sort(assets);
            for(String name:assets){
                if(!name.matches("[0-9]{2}-[a-z-]+\\.png"))continue;
                File target=new File(dir,name);
                if(!target.isFile()||target.length()==0){
                    File temp=new File(dir,name+".tmp");
                    try(InputStream in=context.getAssets().open(ASSETS+"/"+name);FileOutputStream out=new FileOutputStream(temp)){
                        byte[] buffer=new byte[8192];int count;
                        while((count=in.read(buffer))!=-1)out.write(buffer,0,count);
                    }catch(IOException e){temp.delete();continue;}
                    if(!temp.renameTo(target)){temp.delete();continue;}
                }
                result.add(target);
            }
        }catch(IOException ignored){}
        return result;
    }
    static boolean contains(Context c,File f){
        return f!=null&&new File(c.getFilesDir(),DIR).equals(f.getParentFile());
    }
    static void enableDepth(Context c,File f){
        if(!contains(c,f))return;
        android.content.SharedPreferences prefs=c.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE);
        android.content.SharedPreferences.Editor edit=prefs.edit().putBoolean("scene_depth",true);
        String layout=new SceneSettings(c).baseLayout();
        if(!"cinema".equals(layout)&&!"horizon".equals(layout))edit.putString("scene_layout","horizon");
        edit.apply();
    }
    static float[] line(Context c,File f){
        if(!contains(c,f))return null;
        try(BufferedReader r=new BufferedReader(new InputStreamReader(c.getAssets().open(ASSETS+"/"+f.getName()+".line"),java.nio.charset.StandardCharsets.UTF_8))){
            String value=r.readLine();
            if(value==null||value.length()>4096)return null;
            String[] items=value.split(",");
            if(items.length!=193)return null;
            float[] line=new float[items.length];
            for(int i=0;i<items.length;i++){
                line[i]=Float.parseFloat(items[i]);
                if(!Float.isFinite(line[i])||line[i]<0||line[i]>1)return null;
            }
            return line;
        }catch(IOException|NumberFormatException ignored){return null;}
    }
    static String label(Context c,File f){
        if(!contains(c,f))return f==null?"Без обоев":f.getName();
        String[] names={"Nordic Mist","Arctic Blue","Jade Valley","Sandstone","Lavender Dusk","Rose Horizon","Alpine Dawn","Desert Night","Emerald Night","Graphite"};
        try{int i=Integer.parseInt(f.getName().substring(0,2))-1;if(i>=0&&i<names.length)return names[i]+" · Depth";}catch(RuntimeException ignored){}
        return f.getName();
    }
}
