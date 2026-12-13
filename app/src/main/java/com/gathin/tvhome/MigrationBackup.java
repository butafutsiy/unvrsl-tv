package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.zip.*;

/** Explicit portable backup. ZIP input is staged and validated before any preference is changed. */
final class MigrationBackup {
    static final int MAX_IMAGE=10*1024*1024,MAX_META=256*1024,MAX_FILES=100;
    static final long MAX_TOTAL=128L*1024*1024;
    private MigrationBackup(){}
    private static SharedPreferences settings(Context c){return c.getSharedPreferences(Config.SETTINGS_NAME,Context.MODE_PRIVATE);}
    private static File dir(Context c){return new File(c.getFilesDir(),"unvrsl-wallpapers");}
    static boolean imageName(String s){return s!=null&&s.length()<=160&&s.matches("[A-Za-z0-9_-][A-Za-z0-9_.-]*\\.(?i:jpg|jpeg|png|webp)")&&!s.contains("..");}
    private static JSONArray packages(Set<String> values){return new JSONArray(new TreeSet<>(values));}
    private static Set<String> readPackages(JSONArray a,int limit)throws Exception{
        if(a.length()>limit)throw new IOException("Too many apps");
        Set<String> out=new HashSet<>();
        for(int i=0;i<a.length();i++){Object v=a.get(i);if(!(v instanceof String)||!LibraryApps.validPackage((String)v)||!out.add((String)v))throw new IOException("Invalid package");}
        return out;
    }
    private static String text(JSONObject o,String key,int max)throws Exception{
        Object v=o.get(key);if(!(v instanceof String)||((String)v).length()>max)throw new IOException(key);return (String)v;
    }
    static void export(Context c,OutputStream output)throws Exception{
        List<File> images=WallpaperRotation.images(dir(c));
        long total=0;JSONArray names=new JSONArray();JSONObject masks=new JSONObject();
        SharedPreferences maskPrefs=c.getSharedPreferences("unvrsl_depth_masks",Context.MODE_PRIVATE);
        for(File f:images){
            if(!imageName(f.getName()))throw new IOException("Invalid local image name");
            total+=f.length();if(total>MAX_TOTAL)throw new IOException("Too many wallpaper bytes");
            names.put(f.getName());String mask=maskPrefs.getString(DepthMaskEditor.key(f),null);
            if(DepthMaskPolicy.parse(mask)!=null)masks.put(f.getName(),mask);
        }
        HubData hub=new HubData(c);JSONArray profiles=new JSONArray();
        for(int i=0;i<3;i++)profiles.put(new JSONObject().put("notes",hub.get(i,"notes")).put("todo",TodoLists.load(hub,i)).put("city",hub.get(i,"city")).put("fx",!hub.get(i,"fx_optin").isEmpty()));
        JSONObject meta=new JSONObject().put("schema",1).put("appearance",new JSONObject(UnvrslBackup.export(c)))
            .put("profiles",profiles).put("defaults",packages(FavoriteApps.defaults(c))).put("added",packages(LibraryApps.load(c))).put("removed",packages(LibraryApps.loadRemoved(c)))
            .put("performance",PerformanceMode.mode(c)).put("images",names).put("masks",masks);
        String chosen=settings(c).getString(Config.WALLPAPER_CHOICE_KEY,"");
        meta.put("wallpaper",chosen==null?"":chosen);
        Order order=Order.load(Order.file(c));meta.put("order",order==null?new JSONArray():new JSONArray(order.keys));
        JSONObject looks=new JSONObject();SharedPreferences personal=c.getSharedPreferences("unvrsl_personal_looks",Context.MODE_PRIVATE);
        for(int i=0;i<3;i++){String key="slot"+i;String value=personal.getString(key,null);if(value!=null&&value.length()<=32768)looks.put(key,value);}
        meta.put("looks",looks);
        byte[] manifest=meta.toString().getBytes(StandardCharsets.UTF_8);if(manifest.length>MAX_META)throw new IOException("Manifest too large");
        try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(output))){
            zip.putNextEntry(new ZipEntry("unvrsl.json"));zip.write(manifest);zip.closeEntry();
            for(File f:images){zip.putNextEntry(new ZipEntry("wallpapers/"+f.getName()));try(InputStream in=new FileInputStream(f)){copy(in,zip,MAX_IMAGE);}zip.closeEntry();}
        }
    }
    private static long copy(InputStream in,OutputStream out,long limit)throws IOException{
        byte[] b=new byte[32768];long total=0;int n;while((n=in.read(b))!=-1){total+=n;if(total>limit)throw new IOException("Backup limit");out.write(b,0,n);}return total;
    }
    private static byte[] bytes(JSONObject o){return o.toString().getBytes(StandardCharsets.UTF_8);}
    static void restore(Context c,InputStream input)throws Exception{
        File staging=Files.createTempDirectory(c.getCacheDir().toPath(),"migration-").toFile();
        Map<String,File> images=new LinkedHashMap<>();JSONObject meta=null;long total=0;
        try{
            try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(input))){
                ZipEntry entry;int count=0;
                while((entry=zip.getNextEntry())!=null){
                    if(++count>MAX_FILES+1||entry.isDirectory())throw new IOException("Unexpected entry");
                    String name=entry.getName();
                    if("unvrsl.json".equals(name)&&meta==null){
                        ByteArrayOutputStream out=new ByteArrayOutputStream();copy(zip,out,MAX_META);
                        meta=new JSONObject(out.toString("UTF-8"));
                    }else if(name.startsWith("wallpapers/")){
                        String file=name.substring(11);
                        if(!imageName(file)||images.containsKey(file)||images.size()>=MAX_FILES)throw new IOException("Invalid image entry");
                        File target=new File(staging,file);
                        try(OutputStream out=new FileOutputStream(target)){total+=copy(zip,out,Math.min(MAX_IMAGE,MAX_TOTAL-total));}
                        BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;BitmapFactory.decodeFile(target.getPath(),opts);
                        if(opts.outWidth<=0||opts.outHeight<=0||opts.outWidth>20000||opts.outHeight>20000)throw new IOException("Invalid image");
                        images.put(file,target);
                    }else throw new IOException("Unknown entry");
                    zip.closeEntry();
                }
            }
            if(meta==null||meta.getInt("schema")!=1)throw new IOException("Schema");
            JSONObject appearance=meta.getJSONObject("appearance");UnvrslBackup.validate(c,new ByteArrayInputStream(bytes(appearance)));
            Set<String> defaults=readPackages(meta.getJSONArray("defaults"),150),added=readPackages(meta.getJSONArray("added"),LibraryApps.MAX_ADDED),removed=readPackages(meta.getJSONArray("removed"),LibraryApps.MAX_ADDED);
            JSONArray list=meta.getJSONArray("images");Set<String> declared=new HashSet<>();
            for(int i=0;i<list.length();i++){String name=list.getString(i);if(!imageName(name)||!declared.add(name))throw new IOException("Images");}
            if(!declared.equals(images.keySet()))throw new IOException("Missing image");
            JSONObject masks=meta.getJSONObject("masks");for(Iterator<String> it=masks.keys();it.hasNext();){String key=it.next();if(!declared.contains(key)||DepthMaskPolicy.parse(text(masks,key,30))==null)throw new IOException("Mask");}
            JSONArray profiles=meta.getJSONArray("profiles");if(profiles.length()!=3)throw new IOException("Profiles");
            for(int i=0;i<3;i++){JSONObject p=profiles.getJSONObject(i);text(p,"notes",500);if(p.has("todo"))TodoLists.validate(p.getJSONArray("todo"));text(p,"city",100);if(!(p.get("fx") instanceof Boolean))throw new IOException("FX");}
            String performance=text(meta,"performance",12);if(!Arrays.asList("normal","auto","light").contains(performance))throw new IOException("Performance");
            String choice=text(meta,"wallpaper",512);
            JSONArray keys=meta.getJSONArray("order");if(keys.length()>256)throw new IOException("Order");
            List<String> order=new ArrayList<>();Set<String> seen=new HashSet<>();
            for(int i=0;i<keys.length();i++){String key=keys.getString(i);android.content.ComponentName part=android.content.ComponentName.unflattenFromString(key);
                if(key.length()>512||part==null||!LibraryApps.validPackage(part.getPackageName())||!seen.add(key))throw new IOException("Order");order.add(key);}
            JSONObject looks=meta.getJSONObject("looks");for(Iterator<String> it=looks.keys();it.hasNext();){
                String k=it.next();if(!Arrays.asList("slot0","slot1","slot2").contains(k))throw new IOException("Look");
                UnvrslBackup.validate(c,new ByteArrayInputStream(text(looks,k,32768).getBytes(StandardCharsets.UTF_8)));
            }
            File destination=dir(c);if(!destination.exists()&&!destination.mkdirs())throw new IOException("Storage");
            if(destination.getUsableSpace()<total+16*1024*1024L)throw new IOException("Not enough storage");
            Map<String,File> imported=new HashMap<>();
            for(Map.Entry<String,File> e:images.entrySet()){
                File f=new File(destination,e.getKey());
                if(f.exists()){String original=e.getKey();f=new File(destination,"restored-"+UUID.randomUUID()+original.substring(original.lastIndexOf('.')));}
                Files.move(e.getValue().toPath(),f.toPath());imported.put(e.getKey(),f);
            }
            UnvrslBackup.restore(c,new ByteArrayInputStream(bytes(appearance)));
            if(!LibraryApps.replaceChoices(c,added,removed)||!FavoriteApps.restoreDefaults(c,defaults))throw new IOException("Favorites save");
            if(!Order.save(Order.file(c),new Order(Order.dockKey(Config.load(c).dockApps),order)))throw new IOException("Order save");
            HubData hub=new HubData(c);
            for(int i=0;i<3;i++){JSONObject p=profiles.getJSONObject(i);hub.put(i,"notes",p.getString("notes"));if(p.has("todo"))TodoLists.save(hub,i,p.getJSONArray("todo"));hub.city(i,p.getString("city"));hub.put(i,"fx_optin",p.getBoolean("fx")?"1":"");}
            SharedPreferences.Editor maskEditor=c.getSharedPreferences("unvrsl_depth_masks",Context.MODE_PRIVATE).edit();
            for(Iterator<String> it=masks.keys();it.hasNext();){String name=it.next();maskEditor.putString(DepthMaskEditor.key(imported.get(name)),masks.getString(name));}
            if(!maskEditor.commit())throw new IOException("Mask save");
            SharedPreferences.Editor personal=c.getSharedPreferences("unvrsl_personal_looks",Context.MODE_PRIVATE).edit().clear();
            for(Iterator<String> it=looks.keys();it.hasNext();){String key=it.next();personal.putString(key,looks.getString(key));}
            if(!personal.commit())throw new IOException("Looks save");
            SharedPreferences p=settings(c);SharedPreferences.Editor editor=p.edit().putString(PerformanceMode.KEY,performance);
            if(imported.containsKey(choice))editor.putString(Config.WALLPAPER_CHOICE_KEY,imported.get(choice).getName());
            else if("none".equals(choice))editor.putString(Config.WALLPAPER_CHOICE_KEY,"none");else editor.remove(Config.WALLPAPER_CHOICE_KEY);
            if(!editor.putLong(Config.SETTINGS_REVISION_KEY,p.getLong(Config.SETTINGS_REVISION_KEY,0)+1).commit())throw new IOException("Save");
        }finally{File[] files=staging.listFiles();if(files!=null)for(File f:files)f.delete();staging.delete();}
    }
}