package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Color;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.util.ArrayList;
import java.util.List;

/** Offline curated wallpaper packs. Keep the legacy pack available for existing selections. */
final class BuiltinWallpapers {
    private static final String OLD_ASSETS="depth_wallpapers", OLD_DIR="unvrsl-depth-v2";
    private static final String NEW_ASSETS="depth_wallpapers_v2", NEW_DIR="unvrsl-depth-art-v2";
    private static final String[] IDS={"01-alpine","02-dunes","03-forest","04-ocean","05-city","06-japan","07-canyon","08-space","09-arctic","10-glass"};
    private static final String[] NAMES={"Альпийские вершины","Песчаные дюны","Туманный лес","Океан","Ночной мегаполис","Япония","Каньон","Космос","Арктика","Liquid Glass"};
    private static final String[] COLORS={"#173A56","#59301E","#F1F6F6","#12485B","#F1F0FF","#202E3C","#60351F","#E5F0FF","#235775","#F1F7FF"};
    private BuiltinWallpapers(){}
    static synchronized List<File> files(Context context){
        ArrayList<File> result=modernFiles(context);
        result.addAll(extract(context,OLD_ASSETS,OLD_DIR,false));
        return result;
    }
    static synchronized boolean modernAvailable(Context context){return modernFiles(context).size()==IDS.length;}
    static synchronized List<File> gallery(Context context){
        ArrayList<File> modern=modernFiles(context);
        return modern.size()==IDS.length?modern:extract(context,OLD_ASSETS,OLD_DIR,false);
    }
    private static ArrayList<File> modernFiles(Context context){
        if(DepthPackImport.installed(context)){
            ArrayList<File> result=new ArrayList<>();File dir=new File(context.getFilesDir(),DepthPackImport.DIRECTORY);
            for(String id:IDS)result.add(new File(dir,id+".webp"));return result;
        }
        return extract(context,NEW_ASSETS,NEW_DIR,true);
    }
    private static ArrayList<File> extract(Context context,String assetsPath,String dirName,boolean modern){
        ArrayList<File> result=new ArrayList<>();
        File dir=new File(context.getFilesDir(),dirName);
        if(!dir.isDirectory()&&!dir.mkdirs())return result;
        try{
            String[] assets=context.getAssets().list(assetsPath);
            if(assets==null)return result;
            java.util.Arrays.sort(assets);
            for(String name:assets){
                if(modern?index(name)<0:!name.matches("[0-9]{2}-[a-z-]+\\.png"))continue;
                File target=new File(dir,name);
                if(!target.isFile()||target.length()==0){
                    File temp=new File(dir,name+".tmp");
                    try(InputStream in=context.getAssets().open(assetsPath+"/"+name);FileOutputStream out=new FileOutputStream(temp)){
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
    private static int index(String name){
        for(int i=0;i<IDS.length;i++)if((IDS[i]+".webp").equals(name))return i;
        return -1;
    }
    private static boolean modern(Context c,File f){
        return f!=null&&(new File(c.getFilesDir(),NEW_DIR).equals(f.getParentFile())||new File(c.getFilesDir(),DepthPackImport.DIRECTORY).equals(f.getParentFile()))&&index(f.getName())>=0;
    }
    static boolean contains(Context c,File f){
        return modern(c,f)||(f!=null&&new File(c.getFilesDir(),OLD_DIR).equals(f.getParentFile()));
    }
    static void enableDepth(Context c,File f){
        if(!contains(c,f))return;
        android.content.SharedPreferences prefs=c.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE);
        android.content.SharedPreferences.Editor edit=prefs.edit().putBoolean("scene_depth",true);
        String layout=new SceneSettings(c).baseLayout();
        if(!"cinema".equals(layout)&&!"horizon".equals(layout))edit.putString("scene_layout","horizon");
        if(modern(c,f))edit.putString("scene_position","center");
        edit.apply();
    }
    static float[] line(Context c,File f){
        if(!contains(c,f))return null;
        String pack=modern(c,f)?NEW_ASSETS:OLD_ASSETS;
        try(InputStream input=new File(c.getFilesDir(),DepthPackImport.DIRECTORY).equals(f.getParentFile())?new FileInputStream(new File(f.getParentFile(),f.getName()+".line")):c.getAssets().open(pack+"/"+f.getName()+".line");BufferedReader r=new BufferedReader(new InputStreamReader(input,java.nio.charset.StandardCharsets.UTF_8))){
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
    static Integer clockColor(Context c,Object identity){
        if(!(identity instanceof String))return null;
        String path=((String)identity).split("\\|",2)[0];
        File f=new File(path);
        if(!modern(c,f))return null;
        return Color.parseColor(COLORS[index(f.getName())]);
    }
    static String label(Context c,File f){
        if(modern(c,f))return NAMES[index(f.getName())]+" · Depth";
        if(!contains(c,f))return f==null?"Без обоев":f.getName();
        String[] names={"Nordic Mist","Arctic Blue","Jade Valley","Sandstone","Lavender Dusk","Rose Horizon","Alpine Dawn","Desert Night","Emerald Night","Graphite"};
        try{int i=Integer.parseInt(f.getName().substring(0,2))-1;if(i>=0&&i<names.length)return names[i]+" · Depth";}catch(RuntimeException ignored){}
        return f.getName();
    }
}
