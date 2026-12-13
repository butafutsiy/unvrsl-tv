package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Xml;
import org.xmlpull.v1.XmlPullParser;
import org.json.*;
import javax.net.ssl.HttpsURLConnection;
import java.net.URL;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Private on-demand RSS reader. Only configured public HTTPS feeds; no HTML rendering or custom URL fetch. */
final class NewsFeed {
    private static final String[] IDS={"habr","bbc","kommersant"};
    private static final String[] NAMES={"Хабр · технологии","BBC World · English","Коммерсантъ · новости"};
    private static final String[] URLS={"https://habr.com/ru/rss/articles/","https://feeds.bbci.co.uk/news/world/rss.xml","https://www.kommersant.ru/RSS/news.xml"};
    private static final java.util.concurrent.ExecutorService IO=java.util.concurrent.Executors.newSingleThreadExecutor();
    private NewsFeed(){}
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("unvrsl_news",Context.MODE_PRIVATE);}
    static boolean valid(String id){return Arrays.asList(IDS).contains(id);}
    private static String selected(Context c){String id=prefs(c).getString("source","habr");return valid(id)?id:"habr";}
    private static boolean linkAllowed(String raw,String id){
        if(raw==null||raw.length()>2048)return false;
        try{
            java.net.URI u=new java.net.URI(raw);String h=u.getHost();if(h==null||u.getUserInfo()!=null||!"https".equals(u.getScheme())||(u.getPort()!=-1&&u.getPort()!=443))return false;
            h=h.toLowerCase(Locale.ROOT);
            if("habr".equals(id))return h.equals("habr.com")||h.endsWith(".habr.com");
            if("bbc".equals(id))return h.equals("bbc.com")||h.endsWith(".bbc.com")||h.equals("bbc.co.uk")||h.endsWith(".bbc.co.uk");
            return "kommersant".equals(id)&&(h.equals("kommersant.ru")||h.endsWith(".kommersant.ru"));
        }catch(Exception e){return false;}
    }
    static JSONObject state(Context c)throws Exception{
        JSONArray sources=new JSONArray();for(int i=0;i<IDS.length;i++)sources.put(new JSONObject().put("id",IDS[i]).put("label",NAMES[i]));
        return new JSONObject().put("selected",selected(c)).put("sources",sources);
    }
    static void select(Context c,String id){if(!valid(id))throw new IllegalArgumentException("Feed");prefs(c).edit().putString("source",id).apply();}
    static void open(Activity a){
        String id=selected(a);SharedPreferences p=prefs(a);long now=System.currentTimeMillis(),last=p.getLong(id+"_at",0);
        if(now>=last&&now-last<1800000&&p.contains(id+"_data")){
            showCache(a,id,false);return;
        }
        fetch(a,id);
    }
    private static void choose(Activity a){
        new AlertDialog.Builder(a).setTitle("Источник RSS").setSingleChoiceItems(NAMES,Arrays.asList(IDS).indexOf(selected(a)),(d,i)->{select(a,IDS[i]);d.dismiss();open(a);}).setNegativeButton("Отмена",null).show();
    }
    private static void fetch(Activity a,String id){
        AlertDialog loading=new AlertDialog.Builder(a).setTitle("Новости RSS").setMessage("Загрузка заголовков…").setNegativeButton("Отмена",null).create();loading.show();
        IO.execute(()->{
            boolean ok=false;
            try{
                JSONArray items=read(id);
                if(items.length()>0){prefs(a).edit().putString(id+"_data",items.toString()).putLong(id+"_at",System.currentTimeMillis()).apply();ok=true;}
            }catch(Exception ignored){}
            final boolean success=ok;a.runOnUiThread(()->{
                if(a.isFinishing()||a.isDestroyed()||!loading.isShowing())return;loading.dismiss();showCache(a,id,!success);
            });
        });
    }
    private static JSONArray read(String id)throws Exception{
        int index=Arrays.asList(IDS).indexOf(id);if(index<0)throw new IOException("Feed");
        HttpsURLConnection c=(HttpsURLConnection)new URL(URLS[index]).openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(6000);c.setReadTimeout(6000);c.setRequestProperty("User-Agent","UNVRSL-TV-RSS");
        byte[] raw;long deadline=android.os.SystemClock.elapsedRealtime()+15000;
        try{
            if(c.getResponseCode()!=200)throw new IOException("HTTP");
            ByteArrayOutputStream data=new ByteArrayOutputStream();
            try(InputStream in=c.getInputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(data.size()+n>1024*1024||android.os.SystemClock.elapsedRealtime()>deadline)throw new IOException("Limit");data.write(b,0,n);}}
            raw=data.toByteArray();
        }finally{c.disconnect();}
        String xml=new String(raw,StandardCharsets.UTF_8);
        String upper=xml.toUpperCase(Locale.ROOT);if(upper.contains("<!DOCTYPE")||upper.contains("<!ENTITY"))throw new IOException("DTD");
        XmlPullParser parser=Xml.newPullParser();parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false);parser.setInput(new StringReader(xml));
        JSONArray result=new JSONArray();Set<String> seen=new HashSet<>();int depth=-1;String title="",link="";
        for(int event=parser.getEventType();event!=XmlPullParser.END_DOCUMENT;event=parser.nextToken()){
            if(event==XmlPullParser.DOCDECL)throw new IOException("DTD");
            if(event==XmlPullParser.START_TAG){
                String tag=parser.getName();
                if(depth<0&&("item".equals(tag)||"entry".equals(tag))){depth=parser.getDepth();title="";link="";}
                else if(depth>=0&&parser.getDepth()==depth+1&&"title".equals(tag))title=parser.nextText().trim();
                else if(depth>=0&&parser.getDepth()==depth+1&&"link".equals(tag)){
                    String href=parser.getAttributeValue(null,"href"),rel=parser.getAttributeValue(null,"rel");
                    if(href!=null){if(rel==null||"alternate".equals(rel))link=href;}else link=parser.nextText().trim();
                }
            }else if(event==XmlPullParser.END_TAG&&depth==parser.getDepth()){
                if(!title.isEmpty()&&linkAllowed(link,id)&&seen.add(link)){
                    result.put(new JSONObject().put("title",title.substring(0,Math.min(title.length(),240))).put("url",link));
                    if(result.length()>=12)break;
                }depth=-1;
            }
        }
        return result;
    }
    private static void showCache(Activity a,String id,boolean stale){
        JSONArray items;try{items=new JSONArray(prefs(a).getString(id+"_data","[]"));}catch(Exception e){items=new JSONArray();}
        final JSONArray feed=items;String[] labels=new String[feed.length()];
        for(int i=0;i<labels.length;i++)labels[i]=feed.optJSONObject(i).optString("title");
        AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle(NAMES[Arrays.asList(IDS).indexOf(id)]+(stale?" · кэш":""));
        if(labels.length==0)b.setMessage("Источник пока недоступен. Выберите другой или повторите загрузку.");
        else b.setItems(labels,(d,i)->{
            String url=feed.optJSONObject(i).optString("url");if(!linkAllowed(url,id))return;
            new AlertDialog.Builder(a).setTitle(labels[i]).setMessage(url)
                .setPositiveButton("Открыть источник",(dd,n)->{try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(Exception e){android.widget.Toast.makeText(a,"Браузер недоступен",android.widget.Toast.LENGTH_SHORT).show();}})
                .setNegativeButton("Назад",(dd,n)->showCache(a,id,stale)).show();
        });
        b.setNeutralButton("Источник",(d,n)->choose(a)).setPositiveButton("Обновить",(d,n)->fetch(a,id)).setNegativeButton("Закрыть",null).show();
    }
}