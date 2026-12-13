package com.gathin.tvhome;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.media.tv.TvContract;
import android.net.Uri;
import android.widget.Toast;
import java.util.*;

/** Read-only Android TV Watch Next. No provider writes, screen scraping or account access. */
final class WatchContinue {
    private static final String PERMISSION="android.permission.READ_TV_LISTINGS";
    private static final java.util.concurrent.ExecutorService WORK=java.util.concurrent.Executors.newSingleThreadExecutor();
    private WatchContinue(){}
    private static final class Item {
        String pkg,title,uri;long duration,position,engaged;
    }
    static void show(Activity a,Runnable leave){
        if(a.checkSelfPermission(PERMISSION)!=PackageManager.PERMISSION_GRANTED){
            new AlertDialog.Builder(a).setTitle("Продолжить просмотр")
                .setMessage("Эта прошивка не предоставила доступ к списку Android TV Watch Next. Недавние приложения доступны отдельно.")
                .setPositiveButton("Понятно",null).show();return;
        }
        AlertDialog loading=new AlertDialog.Builder(a).setTitle("Продолжить просмотр").setMessage("Загрузка списка…").setNegativeButton("Отмена",null).create();
        loading.show();
        WORK.execute(()->{
            List<Item> rows=load(a);
            a.runOnUiThread(()->{
                if(a.isFinishing()||a.isDestroyed()||!loading.isShowing())return;
                loading.dismiss();
                if(rows.isEmpty()){
                    new AlertDialog.Builder(a).setTitle("Продолжить просмотр").setMessage("Нет доступных записей. Не все приложения публикуют прогресс, а некоторые прошивки ограничивают список.").setPositiveButton("Закрыть",null).show();return;
                }
                List<String> labels=new ArrayList<>();
                for(Item row:rows){
                    String app=row.pkg;try{app=a.getPackageManager().getApplicationLabel(a.getPackageManager().getApplicationInfo(row.pkg,0)).toString();}catch(Exception ignored){}
                    int progress=WatchContinuePolicy.progress(row.position,row.duration);
                    labels.add(row.title+" · "+app+(progress>=0?" · "+progress+"%":""));
                }
                new AlertDialog.Builder(a).setTitle("Продолжить просмотр").setItems(labels.toArray(new String[0]),(d,n)->open(a,rows.get(n),leave)).setNegativeButton("Назад",null).show();
            });
        });
    }
    private static List<Item> load(Activity a){
        List<Item> result=new ArrayList<>();
        String[] cols={"package_name","title","intent_uri","duration_millis","last_playback_position_millis","last_engagement_time_utc_millis","watch_next_type","browsable"};
        try(Cursor c=a.getContentResolver().query(TvContract.WatchNextPrograms.CONTENT_URI,cols,null,null,"last_engagement_time_utc_millis DESC")){
            if(c==null)return result;Map<String,Integer> counts=new HashMap<>();Set<String> seen=new HashSet<>();
            int scanned=0;
            while(c.moveToNext()&&scanned++<200&&result.size()<12){
                if(c.getInt(7)==0||c.getInt(6)==TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_WATCHLIST)continue;
                String pkg=c.getString(0),title=c.getString(1);
                if(pkg==null||title==null||title.trim().isEmpty()||pkg.equals(a.getPackageName())||!seen.add(pkg+"\n"+title)||counts.getOrDefault(pkg,0)>=2)continue;
                Item i=new Item();i.pkg=pkg;i.title=title;i.uri=c.getString(2);i.duration=c.getLong(3);i.position=c.getLong(4);i.engaged=c.getLong(5);
                result.add(i);counts.put(pkg,counts.getOrDefault(pkg,0)+1);
            }
        }catch(RuntimeException ignored){}
        return result;
    }
    private static void open(Activity a,Item row,Runnable leave){
        PackageManager pm=a.getPackageManager();Intent target=null;
        if(row.uri!=null&&row.uri.length()<=8192)try{
            Intent parsed=Intent.parseUri(row.uri,Intent.URI_INTENT_SCHEME);
            Uri uri=parsed.getData();
            if(Intent.ACTION_VIEW.equals(parsed.getAction())&&uri!=null&&WatchContinuePolicy.scheme(uri.getScheme())){
                Intent candidate=new Intent(Intent.ACTION_VIEW,uri).setPackage(row.pkg);
                if(parsed.getComponent()!=null&&row.pkg.equals(parsed.getComponent().getPackageName()))candidate.setComponent(parsed.getComponent());
                ResolveInfo resolved=pm.resolveActivity(candidate,0);
                if(resolved!=null&&resolved.activityInfo!=null&&resolved.activityInfo.exported&&row.pkg.equals(resolved.activityInfo.packageName))target=candidate;
            }
        }catch(Exception ignored){}
        boolean fallback=target==null;
        if(target==null)target=pm.getLeanbackLaunchIntentForPackage(row.pkg);
        if(target==null)target=pm.getLaunchIntentForPackage(row.pkg);
        if(target==null){Toast.makeText(a,"Приложение недоступно",Toast.LENGTH_SHORT).show();return;}
        final Intent chosen=target;
        SmartVpn.before(a,row.pkg,()->{
            try{if(fallback)Toast.makeText(a,"Открываю приложение: точное продолжение недоступно",Toast.LENGTH_SHORT).show();
                a.startActivity(chosen.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));RecentHistory.record(a,row.pkg);leave.run();
            }catch(Exception e){Toast.makeText(a,"Не удалось открыть приложение",Toast.LENGTH_SHORT).show();}
        });
    }
}