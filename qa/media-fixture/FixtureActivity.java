package com.vk.tv;
import android.app.Activity;
import android.os.Bundle;
import android.content.ContentValues;
import android.content.Intent;
import android.media.tv.TvContract;
import android.net.Uri;
import android.widget.TextView;

/** Test-only app, never packaged with UNVRSL TV. No network. */
public class FixtureActivity extends Activity {
    static boolean youtube(String pkg){return "com.google.android.youtube.tv".equals(pkg);}
    static String target(String pkg,int n){return youtube(pkg)?"https://www.youtube.com/watch?v="+(n==0?"QATest00001":n==1?"QATest00002":"QATest00003"):"https://vkvideo.ru/video-10_"+(20+n);}
    static String title(String pkg,int n){String prefix=youtube(pkg)?"QA YOUTUBE ":"QA VIDEO ";return n==0?prefix+"ONE":n==1?prefix+"TWO":n==2?"QA BLOCKED BAD TARGET":"QA BLOCKED HIDDEN";}
    static String art(String pkg,int n){return "android.resource://"+pkg+"/drawable/"+(n==0?"fixture_one":"fixture_two");}
    static String deepLink(String pkg,int n){return n==2?"https://example.invalid/video":target(pkg,n); }
    @Override public void onCreate(Bundle b){super.onCreate(b);TextView text=new TextView(this);text.setTextColor(-1);text.setTextSize(26);text.setPadding(35,35,35,35);setContentView(text);
        if(getIntent().getBooleanExtra("qaPublish",false)){
            try{publish();text.setText("QA FIXTURE PUBLISHED");}catch(Exception e){text.setText("QA FIXTURE FAILED "+e.getClass().getSimpleName()+" "+e.getMessage());}
        }else if(getIntent().hasExtra("id")){
            text.setText("QA LAMPA "+getIntent().getStringExtra("media")+"/"+getIntent().getStringExtra("id"));
        }else text.setText(getIntent().getData()==null?"QA APP OPEN":"QA DEEP LINK "+getIntent().getData());
    }
    void publish(){
        ContentValues channel=new ContentValues();channel.put("type","TYPE_PREVIEW");channel.put("display_name","QA CHANNEL");channel.put("searchable",1);channel.put("browsable",1);
        channel.put("app_link_intent_uri",new Intent(Intent.ACTION_MAIN).setPackage(getPackageName()).toUri(Intent.URI_INTENT_SCHEME));
        Uri inserted=getContentResolver().insert(TvContract.Channels.CONTENT_URI,channel);
        if(inserted==null)throw new IllegalStateException("No test channel");
        long id=Long.parseLong(inserted.getLastPathSegment());
        for(int i=0;i<4;i++){
            ContentValues row=new ContentValues();row.put("channel_id",id);row.put("type",0);row.put("title",title(getPackageName(),i));
            row.put("intent_uri",new Intent(Intent.ACTION_VIEW,Uri.parse(deepLink(getPackageName(),i))).setPackage(getPackageName()).toUri(Intent.URI_INTENT_SCHEME));
            row.put("thumbnail_uri",art(getPackageName(),i));row.put("poster_art_uri",art(getPackageName(),i));row.put("searchable",i==3?0:1);row.put("browsable",1);row.put("weight",100-i);
            if(getContentResolver().insert(TvContract.PreviewPrograms.CONTENT_URI,row)==null)throw new IllegalStateException("Missing row "+i);
        }
    }
}
