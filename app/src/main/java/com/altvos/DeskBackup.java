package com.altvos;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.util.Base64;
import android.widget.Toast;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import org.json.JSONObject;

/** Single-scene document. Never serialize complete preferences or persist URI permissions. */
final class DeskBackup {
    private static final int EXPORT=5110, PHOTO=5111, IMPORT=5112;
    private static final String[] SLOTS={"grid_slot_1","grid_slot_2","grid_slot_3","grid_custom","grid_legacy"};
    private final LauncherActivity host;
    DeskBackup(LauncherActivity host){this.host=host;}
    private void message(String text){
        host.runOnUiThread(()->Toast.makeText(host,text,Toast.LENGTH_LONG).show());
    }
    boolean pick(String op){
        int request=op.equals("import")?IMPORT:op.equals("photo")?PHOTO:EXPORT;
        Intent intent=new Intent(request==IMPORT?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/json");
        if(request!=IMPORT)intent.putExtra(Intent.EXTRA_TITLE,"UNVRSL-TV.json");
        host.runOnUiThread(()->{
            try{host.startActivityForResult(intent,request);}
            catch(RuntimeException e){message("На устройстве нет доступного выбора файлов");}
        });
        return true;
    }
    private static byte[] read(InputStream source,int limit)throws IOException{
        try(InputStream in=source;ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
            if(in==null)throw new IOException();
            byte[] buf=new byte[8192];
            for(int n;(n=in.read(buf))!=-1;){
                if(bytes.size()+n>limit)throw new IOException();
                bytes.write(buf,0,n);
            }
            return bytes.toByteArray();
        }
    }
    boolean result(int request,int result,Intent data){
        if(request<EXPORT||request>IMPORT)return false;
        if(result!=Activity.RESULT_OK||data==null||data.getData()==null)return true;
        Uri uri=data.getData();
        if(!"content".equals(uri.getScheme()))return true;
        int scene=host.desks.current();
        new Thread(()->{
            try{
                if(request==IMPORT){
                    byte[] bytes=read(host.getContentResolver().openInputStream(uri),4*1024*1024);
                    JSONObject doc=new JSONObject(new String(bytes,StandardCharsets.UTF_8));
                    validate(doc);
                    host.runOnUiThread(()->confirm(doc,scene));
                }else{
                    JSONObject doc=new JSONObject().put("version",1);
                    AppearancePreview stage=host.appearance();
                    synchronized(stage){
                        if(stage.active()||scene!=host.desks.current())throw new IOException();
                        doc.put("layout",new JSONObject(host.dashboard().layoutSnapshot()));
                        doc.put("favorites",host.favoritePackages());
                        doc.put("dim",stage.integer(false,"dim",0));
                        for(String key:SLOTS){
                            String raw=stage.string(true,key,"");
                            if(!raw.isEmpty())doc.put(key,new JSONObject(raw));
                        }
                    }
                    if(request==PHOTO){
                        byte[] image=read(new FileInputStream(host.walls.scenePhoto(scene)),2800000);
                        doc.put("photo",Base64.encodeToString(image,Base64.NO_WRAP));
                    }
                    validate(doc);
                    try(OutputStream out=host.getContentResolver().openOutputStream(uri,"wt")){
                        out.write(doc.toString().getBytes(StandardCharsets.UTF_8));
                    }
                    message("Сцена сохранена");
                }
            }catch(Exception e){message(request==IMPORT?"Файл повреждён или версия не поддерживается":"Не удалось записать копию");}
        },"scene-document").start();
        return true;
    }
    static void validate(JSONObject doc)throws Exception{
        if(!Integer.valueOf(1).equals(doc.get("version")))throw new IOException();
        validateLayout(doc.getJSONObject("layout"));
        for(String key:SLOTS)if(doc.has(key))validateLayout(doc.getJSONObject(key));
        String pins=doc.getString("favorites");
        if(pins.length()>2048||pins.split("\n",-1).length>CataloguePersistence.CAPACITY
                ||pins.indexOf('\r')>=0||pins.indexOf(0)>=0)throw new IOException();
        if(doc.has("photo")&&doc.getString("photo").length()>3800000)throw new IOException();
        if(doc.getInt("dim")<0||doc.getInt("dim")>5)throw new IOException();
    }
    private static void validateLayout(JSONObject obj)throws Exception{
        if(obj.toString().length()>2048||!(obj.get("clock") instanceof Boolean)
                ||!(obj.get("order") instanceof String)||obj.getInt("preset")!=DashboardGrid.preset(obj.getInt("preset")))
            throw new IOException();
    }
    private void confirm(JSONObject doc,int scene){
        if(host.isFinishing()||host.isDestroyed())return;
        String pins=doc.optString("favorites");
        int count=pins.isEmpty()||pins.equals("-")?0:pins.split("\n").length;
        int slots=0;
        for(int i=0;i<3;i++)if(doc.has(SLOTS[i]))slots++;
        JSONObject layout=doc.optJSONObject("layout");
        String[] names={"Классическая","Минимализм","Панель","Медиатека","Большие часы","Своя сетка"};
        new AlertDialog.Builder(host).setTitle("Заменить настройки · "+DeskScenes.NAMES[scene]+"?")
            .setMessage(names[layout.optInt("preset")]+" · избранное "+count+"\nСохранённые макеты "+slots+
                (doc.has("photo")?"\nФото заменит текущие обои":"\nОбои останутся прежними"))
            .setNegativeButton("Отмена",null).setPositiveButton("Заменить",(d,w)->{
                new Thread(()->restore(doc,scene),"restore-scene").start();
            }).show();
    }
    private void restore(JSONObject doc,int scene){
        File image=null;
        try{
            if(doc.has("photo"))image=PhoneImage.sanitize(Base64.decode(doc.getString("photo"),Base64.DEFAULT),
                    "image/jpeg",host.getFilesDir());
            AppearancePreview stage=host.appearance();
            // Wallpaper sampling also reads dim under the appearance lock.
            synchronized(host.walls){
                synchronized(stage){
                    if(stage.active()||scene!=host.desks.current()||host.isDestroyed())throw new IOException();
                    String pins=doc.getString("favorites");
                    HashSet<String> known=new HashSet<>(Arrays.asList(host.order().split("\n")));
                    known.addAll(Arrays.asList(host.favoritePackages().split("\n")));
                    if(!pins.isEmpty()&&!pins.equals("-"))for(String pin:pins.split("\n",-1))
                        if(pin.isEmpty()||pin.startsWith("!")||!known.contains(pin))throw new IOException();
                    stage.begin();
                    try{
                        if(!host.dashboard().restoreScene(doc.getJSONObject("layout")))throw new IOException();
                        for(String key:SLOTS)if(doc.has(key)){
                            // Normalize through the visual allowlist. Never persist arbitrary JSON fields.
                            if(!host.dashboard().restoreScene(doc.getJSONObject(key)))throw new IOException();
                            JSONObject slot=new JSONObject(host.dashboard().layoutSnapshot());
                            JSONObject source=doc.getJSONObject(key);
                            String label=DashboardGrid.copyName(source.optString("name",""));
                            if(!label.isEmpty())slot.put("name",label);
                            long saved=source.optLong("saved_at",0L);
                            if(saved>0)slot.put("saved_at",saved);
                            stage.put(true,key,slot.toString());
                        }
                        if(!host.dashboard().restoreScene(doc.getJSONObject("layout")))throw new IOException();
                        stage.put(false,"dim",doc.getInt("dim"));
                        if(image!=null&&!host.walls.phoneImport(image))throw new IOException();
                        stage.apply();
                        if(!pins.equals("-"))host.getSharedPreferences("unvrsl_altvos_v040",0).edit().putString("favorites",pins).apply();
                        host.desks.restored();
                    }finally{stage.cancel();}
                }
            }
            message("Сцена восстановлена");
        }catch(Exception e){message("Проверьте приложения и файл копии");}
        finally{if(image!=null)image.delete();}
    }
}
