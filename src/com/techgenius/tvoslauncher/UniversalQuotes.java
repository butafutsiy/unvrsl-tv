package com.techgenius.tvoslauncher;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Rect;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Xml;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

/** Read-only public reference rates. The only persisted user choice is the widget's visible symbols. */
final class UniversalQuotes {
    private static final String[] FIAT={"USD","EUR","CNY","GBP"};
    private static final String[] CRYPTO={"BTC","USDT","SOL","ETH"};
    private static final String[] SUPPORTED={"USD","EUR","CNY","GBP","BTC","USDT","SOL","ETH"};
    private static final String DEFAULT="USD,EUR,BTC,USDT,SOL";
    private static final int MAX_SELECTION=6;
    private static final String DIRECT="https://www.cbr.ru/scripts/XML_daily.asp", MIRROR="https://www.cbr-xml-daily.ru/daily_utf8.xml";
    private static final String MARKET="https://api.kraken.com/0/public/Ticker?pair=XBTUSD,USDTUSD,SOLUSD,ETHUSD&assetVersion=1";
    private static final long FIAT_TTL=6*60*60*1000L, CRYPTO_TTL=15*60*1000L, RETRY=60000L;
    private static final ExecutorService IO=Ui.newIdlePool(1,15L,"universal-public-quotes");
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static boolean fetching;private static long lastFiat,lastCrypto;
    private static final List<Runnable> waiting=new ArrayList<>();
    private UniversalQuotes(){}
    private static String s(Context c,String en,String ru){return UnvrslUtilities.s(c,en,ru);}
    private static SharedPreferences cache(Context c){return c.getSharedPreferences("universal_public_quotes_v2",Context.MODE_PRIVATE);}
    private static SharedPreferences selectionPrefs(Context c){return Profiles.homePrefs(c);}
    static List<String> selected(Context c){
        Set<String> out=new LinkedHashSet<>();
        for(String code:selectionPrefs(c).getString("universal_quote_symbols",DEFAULT).split(","))if(Arrays.asList(SUPPORTED).contains(code)&&out.size()<MAX_SELECTION)out.add(code);
        if(out.isEmpty())out.addAll(Arrays.asList(DEFAULT.split(",")));
        return new ArrayList<>(out);
    }
    private static void saveSelection(Context c,Set<String> selected){selectionPrefs(c).edit().putString("universal_quote_symbols",TextUtils.join(",",selected)).apply();}
    private static boolean valid(double n){return !Double.isNaN(n)&&!Double.isInfinite(n)&&n>0&&n<1e10;}
    private static boolean crypto(String code){return Arrays.asList(CRYPTO).contains(code);}
    private static final class Snapshot {
        String date="";boolean mirror;long fiatAt,marketAt;
        Map<String,Double> fiat=new LinkedHashMap<>(),market=new LinkedHashMap<>();
    }
    private static void decode(JSONObject j,String[] allowed,Map<String,Double> m){
        if(j==null)return;for(String code:allowed){double n=j.optDouble(code,0);if(valid(n))m.put(code,n);}
    }
    private static Snapshot read(Context c){
        Snapshot r=new Snapshot();SharedPreferences p=cache(c);
        try{
            JSONObject j=new JSONObject(p.getString("fiat","{}"));String d=j.optString("date","");
            if(d.matches("[0-9]{2}\\.[0-9]{2}\\.[0-9]{4}")){r.date=d;r.mirror=j.optBoolean("mirror");r.fiatAt=j.optLong("at");decode(j.optJSONObject("values"),FIAT,r.fiat);}
        }catch(Exception ignored){}
        try{JSONObject j=new JSONObject(p.getString("market","{}"));r.marketAt=j.optLong("at");decode(j.optJSONObject("usd"),CRYPTO,r.market);}catch(Exception ignored){}
        return r;
    }
    private static long age(long at){long n=System.currentTimeMillis();return at<=0||at>n+300000L?Long.MAX_VALUE:Math.max(0,n-at);}
    private static byte[] readHttp(String source,String host,String alias,String accept)throws Exception{
        URL u=new URL(source);
        long deadline=SystemClock.elapsedRealtime()+12000L;
        for(int i=0;i<3;i++){
            if(!"https".equals(u.getProtocol())||(!host.equals(u.getHost())&&!alias.equals(u.getHost()))||u.getUserInfo()!=null||(u.getPort()!=-1&&u.getPort()!=443))throw new java.io.IOException("Unexpected source");
            HttpURLConnection conn=(HttpURLConnection)u.openConnection();
            try{
                conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(5000);conn.setReadTimeout(6000);conn.setRequestProperty("Accept",accept);
                conn.setRequestProperty("User-Agent","Universal-TV-Public-Quotes/1.0");
                int status=conn.getResponseCode();
                if(status>=300&&status<400){String location=conn.getHeaderField("Location");if(location==null)throw new java.io.IOException("Invalid redirect");u=new URL(u,location);continue;}
                if(status!=200)throw new java.io.IOException("Provider unavailable");
                try(InputStream in=conn.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                    byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>131072||SystemClock.elapsedRealtime()>deadline)throw new java.io.IOException("Provider reply limit");out.write(buf,0,n);}return out.toByteArray();
                }
            }finally{conn.disconnect();}
        }
        throw new java.io.IOException("Too many redirects");
    }
    private static JSONObject parseFiat(byte[] data,boolean mirrored)throws Exception {
        XmlPullParser x=Xml.newPullParser();x.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false);x.setInput(new ByteArrayInputStream(data),null);
        String date="",code="";double nominal=0,value=0;JSONObject values=new JSONObject();
        for(int type=x.getEventType();type!=XmlPullParser.END_DOCUMENT;type=x.next()){
            if(type==XmlPullParser.START_TAG){String tag=x.getName();
                if("ValCurs".equals(tag))date=x.getAttributeValue(null,"Date");
                else if("Valute".equals(tag)){code="";nominal=0;value=0;}
                else if("CharCode".equals(tag))code=x.nextText().trim();
                else if("Nominal".equals(tag))nominal=Double.parseDouble(x.nextText().trim());
                else if("Value".equals(tag))value=Double.parseDouble(x.nextText().trim().replace(',','.'));
            }else if(type==XmlPullParser.END_TAG&&"Valute".equals(x.getName())&&valid(nominal)&&valid(value)&&Arrays.asList(FIAT).contains(code)&&valid(value/nominal)){
                values.put(code,value/nominal);
            }
        }
        if(date==null||!date.matches("[0-9]{2}\\.[0-9]{2}\\.[0-9]{4}")||!values.has("USD")||!values.has("EUR"))throw new java.io.IOException("Invalid CBR rates");
        return new JSONObject().put("date",date).put("mirror",mirrored).put("at",System.currentTimeMillis()).put("values",values);
    }
    private static JSONObject fetchFiat()throws Exception{
        try{return parseFiat(readHttp(DIRECT,"www.cbr.ru","cbr.ru","application/xml, text/xml"),false);}
        catch(Exception unavailable){return parseFiat(readHttp(MIRROR,"www.cbr-xml-daily.ru","cbr-xml-daily.ru","application/xml, text/xml"),true);}
    }
    private static JSONObject fetchCrypto()throws Exception{
        JSONObject root=new JSONObject(new String(readHttp(MARKET,"api.kraken.com","api.kraken.com","application/json"),"UTF-8"));
        JSONArray errors=root.optJSONArray("error");if(errors==null||errors.length()!=0)throw new java.io.IOException("Kraken response error");
        JSONObject result=root.getJSONObject("result"),values=new JSONObject();
        String[][] keys={{"BTC/USD","XXBTZUSD","XBTUSD"},{"USDT/USD","USDTZUSD","USDTUSD"},{"SOL/USD","SOLUSD"},{"ETH/USD","XETHZUSD","ETHUSD"}};
        for(int i=0;i<CRYPTO.length;i++){
            JSONObject pair=null;for(String key:keys[i]){pair=result.optJSONObject(key);if(pair!=null)break;}if(pair==null)continue;
            JSONArray close=pair.optJSONArray("c");if(close==null||close.length()<1)continue;double quote=close.optDouble(0,0);
            if(valid(quote))values.put(CRYPTO[i],quote);
        }
        if(values.length()==0)throw new java.io.IOException("Missing Kraken prices");
        return new JSONObject().put("at",System.currentTimeMillis()).put("usd",values);
    }

    /** Runs only when the launcher widget/details are visible. At most one public query per source/interval. */
    private static boolean connected(Context c){
        try{ConnectivityManager cm=(ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE);return cm!=null&&cm.getActiveNetwork()!=null;}catch(Exception e){return false;}
    }
    private static void refresh(Context context,boolean force,Runnable done){
        Context c=context.getApplicationContext();Snapshot snap=read(c);long now=SystemClock.elapsedRealtime();
        if(fetching){if(done!=null&&waiting.size()<8)waiting.add(done);return;}
        boolean gotNetwork=connected(c);
        boolean fiat=gotNetwork&&(force||age(snap.fiatAt)>=FIAT_TTL)&&(lastFiat==0||now-lastFiat>=RETRY);
        boolean market=gotNetwork&&(force||age(snap.marketAt)>=CRYPTO_TTL)&&(lastCrypto==0||now-lastCrypto>=RETRY);
        if(!fiat&&!market){if(done!=null)done.run();return;}
        fetching=true;if(fiat)lastFiat=now;if(market)lastCrypto=now;
        if(done!=null)waiting.add(done);
        IO.execute(()->{
            SharedPreferences p=cache(c);
            if(fiat)try{JSONObject n=fetchFiat(),previous=new JSONObject(p.getString("fiat","{}"));
                String old=previous.optString("date",""),latest=n.getString("date");
                if(old.length()!=10||dateKey(latest).compareTo(dateKey(old))>=0)p.edit().putString("fiat",n.toString()).apply();
            }catch(Exception ignored){}
            if(market)try{p.edit().putString("market",fetchCrypto().toString()).apply();}catch(Exception ignored){}
            MAIN.post(()->{fetching=false;List<Runnable> callbacks=new ArrayList<>(waiting);waiting.clear();for(Runnable r:callbacks)r.run();});
        });
    }
    private static String dateKey(String d){return d.substring(6,10)+d.substring(3,5)+d.substring(0,2);}
    private static Locale locale(Context c){return I18n.getLang(c).startsWith("ru")?new Locale("ru","RU"):Locale.US;}
    private static String num(Context c,double n,int places){NumberFormat f=NumberFormat.getNumberInstance(locale(c));f.setMaximumFractionDigits(places);f.setMinimumFractionDigits(places);return f.format(n);}
    private static Double rub(Snapshot r,String code){
        if(!crypto(code))return r.fiat.get(code);
        Double p=r.market.get(code),u=r.fiat.get("USD");return p!=null&&u!=null&&valid(p*u)?p*u:null;
    }
    private static String value(Context c,Snapshot r,String code,boolean shortForm){
        Double p=rub(r,code);
        if(p==null)return "—";
        String pre=crypto(code)?"≈":"";
        if(shortForm&&p>=1000000)return pre+num(c,p/1000000,1)+s(c,"M ₽"," млн ₽");
        if(shortForm&&p>=10000)return pre+num(c,p/1000,1)+s(c,"K ₽"," тыс ₽");
        return pre+num(c,p,p>=1000?0:2)+" ₽";
    }
    private static String dateTime(Context c,long time){return time>0&&age(time)!=Long.MAX_VALUE?new SimpleDateFormat("dd.MM HH:mm",locale(c)).format(new Date(time)):"—";}
    private static String status(Context c,Snapshot r,List<String> items){
        boolean hasCrypto=false;for(String code:items)hasCrypto|=crypto(code);
        if(r.fiat.isEmpty()&&r.market.isEmpty())return fetching?s(c,"Updating…","Обновление…"):s(c,"No data","Нет данных");
        boolean stale=r.fiat.isEmpty()||age(r.fiatAt)>FIAT_TTL||(hasCrypto&&(r.market.isEmpty()||age(r.marketAt)>CRYPTO_TTL));
        String state=!connected(c)?s(c,"Offline · saved · ","Офлайн · кэш · "):stale?s(c,"Cached · ","Кэш · "):"";
        return state+s(c,"CBR","ЦБ")+(hasCrypto?" + Kraken":"")+" · "+(hasCrypto?dateTime(c,r.marketAt):r.date);
    }
    private static TextView txt(MainActivity h,String text,float sp,int color){TextView v=new TextView(h);v.setText(text);v.setTextColor(color);v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,sp);v.setTypeface(Ui.font(h,"regular"));v.setSingleLine(true);v.setEllipsize(TextUtils.TruncateAt.END);return v;}
    private static String glanceState(Context c,Snapshot r,List<String> items) {
        boolean hasCrypto=false;for(String code:items)hasCrypto|=crypto(code);
        if(r.fiat.isEmpty()&&r.market.isEmpty())return fetching?s(c,"Updating","Обновление"):s(c,"No data","Нет данных");
        if(!connected(c))return s(c,"Offline","Офлайн");
        boolean stale=r.fiat.isEmpty()||age(r.fiatAt)>FIAT_TTL||(hasCrypto&&(r.market.isEmpty()||age(r.marketAt)>CRYPTO_TTL));
        return stale?s(c,"Cached","Кэш"):"";
    }
    static View card(MainActivity h){
        FrameLayout card=HomeDashboard.createBaseGlassCard(h,0xFF60A5FA);
        LinearLayout col=new LinearLayout(h);col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head=new LinearLayout(h);head.setOrientation(LinearLayout.HORIZONTAL);head.setGravity(Gravity.CENTER_VERTICAL);
        float density=h.getResources().getDisplayMetrics().density;
        int size=Math.round(17*density);
        android.widget.ImageView glyph=new android.widget.ImageView(h);
        glyph.setImageBitmap(Glyphs.get("rates",size,0xE6FFFFFF));glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams glp=new LinearLayout.LayoutParams(size,size);glp.setMarginEnd(Math.round(7*density));head.addView(glyph,glp);
        TextView header=txt(h,"",14f,Color.WHITE);
        HomeDashboard.styleUnifiedWidgetHeader(h,null,header,s(h,"Exchange rates","Курсы"));
        head.addView(header,new LinearLayout.LayoutParams(0,-2,1));
        TextView freshness=txt(h,"",11.5f,0xE6FFFFFF);freshness.setIncludeFontPadding(false);head.addView(freshness,new LinearLayout.LayoutParams(-2,-2));
        col.addView(head,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout values=new LinearLayout(h);values.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams vlp=new LinearLayout.LayoutParams(-1,0,1);vlp.topMargin=Math.round(4*density);
        col.addView(values,vlp);card.addView(col,new FrameLayout.LayoutParams(-1,-1));
        Runnable bind=()->{
            Snapshot r=read(h);List<String> selection=selected(h);values.removeAllViews();
            int primary=Math.min(3,selection.size());
            LinearLayout top=new LinearLayout(h);top.setOrientation(LinearLayout.HORIZONTAL);top.setGravity(Gravity.CENTER_VERTICAL);
            for(int i=0;i<primary;i++){
                String code=selection.get(i),price=value(h,r,code,true);
                LinearLayout cell=new LinearLayout(h);cell.setOrientation(LinearLayout.VERTICAL);cell.setGravity(Gravity.CENTER_VERTICAL);
                TextView symbol=txt(h,code,12.5f,0xDCE7EDF7);symbol.setIncludeFontPadding(false);
                TextView metric=txt(h,price,19f,Color.WHITE);metric.setTypeface(Ui.font(h,"semibold"));metric.setIncludeFontPadding(false);
                metric.setContentDescription(code+" "+price);
                cell.addView(symbol,new LinearLayout.LayoutParams(-1,-2));cell.addView(metric,new LinearLayout.LayoutParams(-1,-2));
                LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-1,1);
                if(i+1<primary)p.setMarginEnd(Math.round(6*density));top.addView(cell,p);
            }
            values.addView(top,new LinearLayout.LayoutParams(-1,0,1));
            if(selection.size()>primary){
                LinearLayout secondary=new LinearLayout(h);secondary.setOrientation(LinearLayout.HORIZONTAL);secondary.setGravity(Gravity.CENTER_VERTICAL);
                for(int i=primary;i<selection.size();i++){
                    String code=selection.get(i);
                    TextView t=txt(h,code+"  "+value(h,r,code,true),12f,0xDCE7EDF7);t.setIncludeFontPadding(false);
                    LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);
                    if(i+1<selection.size())p.setMarginEnd(Math.round(6*density));secondary.addView(t,p);
                }
                values.addView(secondary,new LinearLayout.LayoutParams(-1,-2));
            }
            freshness.setText(glanceState(h,r,selection));freshness.setVisibility(freshness.length()==0?View.GONE:View.VISIBLE);
            // Keep every selected value and provenance available to assistive navigation.
            StringBuilder desc=new StringBuilder(s(h,"Exchange rates","Курсы валют")).append(", ").append(status(h,r,selection));
            for(String code:selection)desc.append(", ").append(code).append(" ").append(value(h,r,code,false));
            card.setContentDescription(desc.toString());
        };
        Runnable check=new Runnable(){@Override public void run(){if(!card.isAttachedToWindow())return;
            if(h.resumed&&card.isShown()&&card.getGlobalVisibleRect(new Rect()))refresh(h,false,()->{if(card.isAttachedToWindow())bind.run();});
            card.postDelayed(this,30000L);}};
        card.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){public void onViewAttachedToWindow(View v){card.removeCallbacks(check);card.post(check);}public void onViewDetachedFromWindow(View v){card.removeCallbacks(check);}});
        card.setOnClickListener(v->show(h));bind.run();return card;
    }
    private static TextView pill(MainActivity h,LinearLayout col,String text,Runnable run){
        TextView v=HomeDashboard.createActionPill(h,text);v.setGravity(Gravity.CENTER);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=Math.round(6*h.unit);col.addView(v,lp);v.setOnClickListener(x->run.run());return v;
    }
    static void show(MainActivity h){
        Dialog d=HomeDashboard.createNativeGlassDialog(h);LinearLayout panel=HomeDashboard.createModalContainer(h,Math.round(590*h.unit));
        TextView head=txt(h,s(h,"Exchange rates","Курсы валют"),20,Color.WHITE);panel.addView(head);
        TextView source=txt(h,"",10,0xD5FFFFFF);source.setSingleLine(false);source.setMaxLines(3);panel.addView(source);
        LinearLayout rows=new LinearLayout(h);rows.setOrientation(LinearLayout.VERTICAL);panel.addView(rows,new LinearLayout.LayoutParams(-1,-2));
        final TextView[] credit={null};
        Runnable bind=()->{
            Snapshot r=read(h);rows.removeAllViews();
            for(int i=0;i<SUPPORTED.length;i+=2){LinearLayout row=new LinearLayout(h);row.setOrientation(LinearLayout.HORIZONTAL);row.setGravity(Gravity.CENTER_VERTICAL);
                for(int k=i;k<i+2;k++){String code=SUPPORTED[k];TextView t=txt(h,code+"   "+value(h,r,code,false),15,Color.WHITE);
                    t.setPadding(0,Math.round(5*h.unit),0,Math.round(5*h.unit));row.addView(t,new LinearLayout.LayoutParams(0,-2,1));}
                rows.addView(row);
            }
            String fiat=r.fiat.isEmpty()?s(h,"CBR: unavailable","ЦБ: нет данных"):r.date+s(h," · CBR"," · ЦБ РФ")+(r.mirror?s(h," (public mirror)"," (зеркало)"):"");
            String market=r.market.isEmpty()?s(h,"Kraken: unavailable","Kraken: нет данных"):s(h,"Kraken USD received ","Kraken USD получено ")+dateTime(h,r.marketAt);
            source.setText(fiat+"  |  "+market+"\n"+s(h,"Crypto in RUB is indicative (USD quote × CBR).","Крипто в ₽ ориентировочно: курс USD × ЦБ.")+"  "+status(h,r,Arrays.asList(SUPPORTED)));
            if(credit[0]!=null)credit[0].setVisibility(r.mirror?View.VISIBLE:View.GONE);
        };
        TextView first=pill(h,panel,s(h,"Choose widget symbols","Выбрать валюты виджета"),()->{d.dismiss();choose(h);});
        pill(h,panel,s(h,"Refresh","Обновить"),()->{refresh(h,true,()->{if(d.isShowing())bind.run();});bind.run();});
        credit[0]=pill(h,panel,s(h,"Rates API · cbr-xml-daily.ru","Курсы валют, API · cbr-xml-daily.ru"),()->{d.dismiss();try{h.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://www.cbr-xml-daily.ru/")));}catch(Exception ignored){}});
        credit[0].setVisibility(View.GONE);
        pill(h,panel,s(h,"Close","Закрыть"),d::dismiss);
        HomeDashboard.presentNativeGlassDialog(h,d,panel);first.requestFocus();bind.run();refresh(h,false,()->{if(d.isShowing())bind.run();});bind.run();
    }
    private static void choose(MainActivity h){
        Dialog d=HomeDashboard.createNativeGlassDialog(h);LinearLayout panel=HomeDashboard.createModalContainer(h,Math.round(480*h.unit));
        panel.addView(txt(h,s(h,"Widget currencies","Валюты виджета"),20,Color.WHITE));
        TextView count=txt(h,"",11,0xCFFFFFFF);panel.addView(count);
        Set<String> selection=new LinkedHashSet<>(selected(h));ArrayList<TextView> cells=new ArrayList<>();
        Runnable bind=()->{count.setText(selection.size()+"/"+MAX_SELECTION+" · "+s(h,"Select 1–6 symbols","Выберите от 1 до 6 валют"));for(int i=0;i<cells.size();i++){String code=SUPPORTED[i];cells.get(i).setText((selection.contains(code)?"✓  ":"○  ")+code);}};
        for(int i=0;i<SUPPORTED.length;i+=2){LinearLayout row=new LinearLayout(h);row.setOrientation(LinearLayout.HORIZONTAL);
            for(int k=i;k<i+2;k++){String code=SUPPORTED[k];TextView tile=HomeDashboard.createActionPill(h,code);tile.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(Math.round(4*h.unit),Math.round(5*h.unit),Math.round(4*h.unit),0);row.addView(tile,lp);cells.add(tile);
                tile.setOnClickListener(v->{if(selection.contains(code)){if(selection.size()>1)selection.remove(code);}else if(selection.size()<MAX_SELECTION)selection.add(code);else{count.setText(s(h,"Maximum 6 symbols","Не более 6 валют"));return;}bind.run();});
            }panel.addView(row);
        }
        TextView done=pill(h,panel,s(h,"Save selection","Сохранить выбор"),()->{saveSelection(h,selection);d.dismiss();HomeDashboard.refreshHostDashboardAndFocus(h,HomeDashboard.WIDGET_RATES);show(h);});
        pill(h,panel,s(h,"Cancel","Отмена"),()->{d.dismiss();show(h);});
        HomeDashboard.presentNativeGlassDialog(h,d,panel);bind.run();cells.get(0).requestFocus();
    }
}
