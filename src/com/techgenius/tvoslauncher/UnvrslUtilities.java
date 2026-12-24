package com.techgenius.tvoslauncher;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.VpnService;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Xml;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import org.xmlpull.v1.XmlPullParser;

/** Original tvOS native dialogs and profile notes, plus opt-in CBR rates and VPN client controls. */
final class UnvrslUtilities {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService IO = Ui.newIdlePool(1,15L,"unvrsl-utilities");
    private static int pending; private static long pendingAt;
    static final int NOTES=1, RATES=2, VPN=3, VPN_SETUP=4;
    private static final String CBR="https://www.cbr.ru/scripts/XML_daily.asp";
    private static final String MIRROR="https://www.cbr-xml-daily.ru/daily_utf8.xml";
    private static long lastRatesAttempt;
    private UnvrslUtilities() {}
    static String s(Context c,String en,String ru){return I18n.getLang(c).startsWith("ru")?ru:en;}
    private static SharedPreferences ratePrefs(Context c){return c.getSharedPreferences("unvrsl_public_rates",Context.MODE_PRIVATE);}
    private static SharedPreferences vpnPrefs(Context c){return Profiles.homePrefs(c);}
    static String noteLabel(Context c){return s(c,"Notes","Заметки");}
    static String rateLabel(Context c){return s(c,"Rates","Курсы");}

    static void open(Context c,int item){
        pending=item;pendingAt=SystemClock.elapsedRealtime();
        MainActivity host=MainActivity.activeInstance;
        if(host!=null&&host.resumed&&!host.isFinishing()){deliver(host);return;}
        try { c.startActivity(new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP)); }
        catch(Exception e){pending=0;Toast.makeText(c,s(c,"Open the launcher first.","Сначала откройте лаунчер."),Toast.LENGTH_SHORT).show();}
    }
    static void deliver(MainActivity host){
        if(pending==0)return;
        MAIN.post(()->{
            if(pending==0||!host.resumed||host.isFinishing()||host.isDestroyed())return;
            int item=pending;long age=SystemClock.elapsedRealtime()-pendingAt;pending=0;
            // Do not display profile notes across the existing lock screen.
            if(age>10000||PinLock.needsBootUnlock(host)||PinLock.isShowing()||host.bootLockActive)return;
            if(item==NOTES)NotesCalendarWidgets.showNotesModal(host);
            else if(item==RATES)showRates(host);
            else if(item==VPN_SETUP)showVpn(host,true);
            else if(item==VPN){
                showVpn(host,false);
            }
        });
    }

    /** Android-visible networks only; split tunneling may hide a VPN from this launcher. */
    static int vpnState(Context c){
        try {
            ConnectivityManager cm=(ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE);
            if(cm==null)return -1;
            Network active=cm.getActiveNetwork();NetworkCapabilities ac=active==null?null:cm.getNetworkCapabilities(active);
            if(ac!=null&&ac.hasTransport(NetworkCapabilities.TRANSPORT_VPN))return 1;
            boolean visible=ac!=null;
            for(Network n:cm.getAllNetworks()){NetworkCapabilities nc=cm.getNetworkCapabilities(n);if(nc!=null){visible=true;if(nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN))return 1;}}
            return visible?0:-1;
        }catch(Exception e){return -1;}
    }
    static String vpnShort(Context c){int state=vpnState(c);return state==1?s(c,"On","Вкл."):state==0?s(c,"Off","Выкл."):s(c,"Unknown","Нет данных");}
    private static Intent launch(Context c,String pkg){if(pkg==null||pkg.isEmpty()||pkg.equals(c.getPackageName()))return null;PackageManager pm=c.getPackageManager();
        try{Intent i=pm.getLeanbackLaunchIntentForPackage(pkg);return i==null?pm.getLaunchIntentForPackage(pkg):i;}catch(Exception e){return null;}}
    private static String clientName(Context c,String pkg){try{PackageManager pm=c.getPackageManager();return pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).toString();}catch(Exception e){return pkg;}}
    private static void start(MainActivity host,Intent i){try{host.startActivity(i);}catch(Exception e){Toast.makeText(host,s(host,"Not available on this TV.","Недоступно на этом ТВ."),Toast.LENGTH_LONG).show();}}
    private static TextView label(MainActivity h,LinearLayout col,String text,float size,int color){
        TextView t=new TextView(h);Ui.textSize(t,size);t.setTypeface(Ui.font(h,size>=20?"semibold":"regular"));t.setTextColor(color);t.setText(text);t.setPadding(0,(int)(6*h.unit),0,(int)(6*h.unit));col.addView(t,new LinearLayout.LayoutParams(-1,-2));return t;}
    private static TextView pill(MainActivity h,LinearLayout col,String title,Runnable run){TextView v=HomeDashboard.createActionPill(h,title);v.setGravity(Gravity.CENTER);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=Math.round(7*h.unit);col.addView(v,lp);v.setOnClickListener(x->run.run());return v;}
    private static LinearLayout panel(MainActivity h,Dialog d){return HomeDashboard.createModalContainer(h,Math.round(520*h.unit));}
    private static void showVpn(MainActivity h,boolean setup){
        Dialog d=HomeDashboard.createNativeGlassDialog(h);LinearLayout col=panel(h,d);
        label(h,col,"VPN",24,Color.WHITE);
        int state=vpnState(h);
        label(h,col,state==1?s(h,"Connected · Android detects a VPN","Подключено · Android видит VPN"):state==0?s(h,"No VPN visible to this launcher","VPN не обнаружен лаунчером"):s(h,"Connection status unavailable","Состояние подключения недоступно"),18,state==1?0xFF30D158:0xEDFFFFFF);
        label(h,col,s(h,"This status is not a guarantee of other apps’ traffic. Manage connections in your VPN app.","Статус не гарантирует маршрут других приложений. Подключение управляется VPN-клиентом."),13,0xCCFFFFFF);
        String pkg=vpnPrefs(h).getString("unvrsl_vpn_client","");
        Intent i=launch(h,pkg);
        TextView first;
        if(i!=null)first=pill(h,col,s(h,"Open ","Открыть ")+clientName(h,pkg),()->{d.dismiss();start(h,i);});
        else first=pill(h,col,s(h,"Choose VPN client","Выбрать VPN-клиент"),()->{d.dismiss();chooseVpn(h);});
        if(i!=null)pill(h,col,s(h,"Change VPN client","Сменить VPN-клиент"),()->{d.dismiss();chooseVpn(h);});
        pill(h,col,s(h,"Android VPN settings","Настройки VPN Android"),()->{d.dismiss();start(h,new Intent(Settings.ACTION_VPN_SETTINGS));});
        pill(h,col,s(h,"Close","Закрыть"),d::dismiss);
        HomeDashboard.presentNativeGlassDialog(h,d,col);first.requestFocus();
    }
    private static void chooseVpn(MainActivity h){
        Dialog d=HomeDashboard.createNativeGlassDialog(h);LinearLayout col=panel(h,d);
        label(h,col,s(h,"Choose VPN client","Выбрать VPN-клиент"),23,Color.WHITE);
        label(h,col,s(h,"Apps announcing Android’s VPN service. Configure or connect inside the selected client.","Приложения с VPN-сервисом Android. Настраивайте подключение в выбранном клиенте."),13,0xCCFFFFFF);
        Map<String,String> pkgs=new LinkedHashMap<>();
        PackageManager pm=h.getPackageManager();
        for(ResolveInfo info:pm.queryIntentServices(new Intent(VpnService.SERVICE_INTERFACE),0)){
            if(info.serviceInfo==null)continue;String pkg=info.serviceInfo.packageName;
            if(launch(h,pkg)!=null)pkgs.put(pkg,clientName(h,pkg));
        }
        LinearLayout rows=new LinearLayout(h);rows.setOrientation(LinearLayout.VERTICAL);
        ArrayList<Map.Entry<String,String>> clients=new ArrayList<>(pkgs.entrySet());
        java.util.Collections.sort(clients,(a,b)->a.getValue().compareToIgnoreCase(b.getValue()));
        TextView first=null;
        if(clients.isEmpty())label(h,col,s(h,"No compatible VPN client found. Install one separately or use Android VPN settings.","Совместимый VPN-клиент не найден. Установите его отдельно или откройте настройки VPN Android."),15,0xFFFFFFFF);
        else {
            for(Map.Entry<String,String> e:clients){TextView row=pill(h,rows,e.getValue(),()->{vpnPrefs(h).edit().putString("unvrsl_vpn_client",e.getKey()).apply();d.dismiss();showVpn(h,false);});if(first==null)first=row;}
            HomeDashboard.addModalScrollList(h,col,rows,Math.min(170,clients.size()*46),4);
        }
        TextView system=pill(h,col,s(h,"Android VPN settings","Настройки VPN Android"),()->{d.dismiss();start(h,new Intent(Settings.ACTION_VPN_SETTINGS));});
        if(!vpnPrefs(h).getString("unvrsl_vpn_client","").isEmpty())pill(h,col,s(h,"Clear selection","Сбросить выбор"),()->{vpnPrefs(h).edit().remove("unvrsl_vpn_client").apply();d.dismiss();showVpn(h,false);});
        pill(h,col,s(h,"Back","Назад"),()->{d.dismiss();showVpn(h,false);});
        HomeDashboard.presentNativeGlassDialog(h,d,col);(first==null?system:first).requestFocus();
    }

    private static final class Rates {String date;double usd,eur;boolean mirror;}
    private interface RateRender {void accept(Rates rates,String status);}
    private static boolean valid(double n){return !Double.isNaN(n)&&!Double.isInfinite(n)&&n>0&&n<1000000;}
    private static String fmt(Context c,double n){return String.format(I18n.getLang(c).startsWith("ru")?new Locale("ru","RU"):Locale.US,"%.2f ₽",n);}
    private static Rates cached(Context c){try{SharedPreferences p=ratePrefs(c);Rates r=new Rates();r.date=p.getString("date","");r.mirror=p.getBoolean("mirror",false);r.usd=Double.parseDouble(p.getString("usd",""));r.eur=Double.parseDouble(p.getString("eur",""));return r.date.matches("[0-9]{2}\\.[0-9]{2}\\.[0-9]{4}")&&valid(r.usd)&&valid(r.eur)?r:null;}catch(Exception e){return null;}}
    private static Rates parse(byte[] data)throws Exception {
        XmlPullParser x=Xml.newPullParser();x.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false);x.setInput(new ByteArrayInputStream(data),null);
        Rates r=new Rates();String code="";double nominal=0,value=0;
        for(int type=x.getEventType();type!=XmlPullParser.END_DOCUMENT;type=x.next()){
            if(type==XmlPullParser.START_TAG){String tag=x.getName();
                if("ValCurs".equals(tag))r.date=x.getAttributeValue(null,"Date");
                else if("Valute".equals(tag)){code="";nominal=0;value=0;}
                else if("CharCode".equals(tag))code=x.nextText().trim();
                else if("Nominal".equals(tag))nominal=Double.parseDouble(x.nextText().trim());
                else if("Value".equals(tag))value=Double.parseDouble(x.nextText().trim().replace(',','.'));
            }else if(type==XmlPullParser.END_TAG&&"Valute".equals(x.getName())&&valid(nominal)&&valid(value)){
                if("USD".equals(code))r.usd=value/nominal;if("EUR".equals(code))r.eur=value/nominal;
            }
        }
        if(r.date==null||!r.date.matches("[0-9]{2}\\.[0-9]{2}\\.[0-9]{4}")||!valid(r.usd)||!valid(r.eur))throw new java.io.IOException("Invalid CBR rates");
        return r;
    }
    private static Rates fetch()throws Exception{
        try{return fetchFrom(CBR,false);}catch(Exception unavailable){return fetchFrom(MIRROR,true);}
    }
    private static Rates fetchFrom(String source,boolean mirrored)throws Exception{
        URL u=new URL(source);
        for(int i=0;i<3;i++){
            boolean provider=mirrored?("www.cbr-xml-daily.ru".equals(u.getHost())||"cbr-xml-daily.ru".equals(u.getHost())):("www.cbr.ru".equals(u.getHost())||"cbr.ru".equals(u.getHost()));
            if(!"https".equals(u.getProtocol())||!provider||u.getUserInfo()!=null||(u.getPort()!=-1&&u.getPort()!=443))throw new java.io.IOException("Unexpected source");
            HttpURLConnection conn=(HttpURLConnection)u.openConnection();
            try{
                conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(5000);conn.setReadTimeout(6000);conn.setRequestProperty("Accept","application/xml, text/xml");conn.setRequestProperty("User-Agent","Universal-TV-CBR-Rates/1.0");
                int status=conn.getResponseCode();
                if(status>=300&&status<400){String location=conn.getHeaderField("Location");if(location==null)throw new java.io.IOException("Invalid redirect");u=new URL(u,location);continue;}
                if(status!=200)throw new java.io.IOException("CBR unavailable");
                try(InputStream in=conn.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                    byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>131072)throw new java.io.IOException("CBR reply too large");out.write(buf,0,n);}Rates parsed=parse(out.toByteArray());parsed.mirror=mirrored;return parsed;
                }
            }finally{conn.disconnect();}
        }
        throw new java.io.IOException("Too many redirects");
    }
    private static void showRates(MainActivity h){
        Dialog d=HomeDashboard.createNativeGlassDialog(h);LinearLayout col=panel(h,d);
        label(h,col,s(h,"Exchange rates","Курсы валют"),24,Color.WHITE);
        TextView usd=label(h,col,"USD     —",23,Color.WHITE),eur=label(h,col,"EUR     —",23,Color.WHITE);
        TextView info=label(h,col,s(h,"Bank of Russia · official reference rates in RUB per 1 unit","Банк России · официальный курс в ₽ за 1 единицу"),13,0xCCFFFFFF);
        TextView status=label(h,col,"",13,0xCCFFFFFF); final boolean[] working={false};
        final TextView[] credit={null};
        final RateRender render=(r,st)->{
            usd.setText(r==null?"USD     —":"USD     "+fmt(h,r.usd));
            eur.setText(r==null?"EUR     —":"EUR     "+fmt(h,r.eur));
            String source=r!=null&&r.mirror?s(h," · public mirror"," · публичное зеркало"):"";
            status.setText((r==null?"":r.date+" · ")+st+source);
            if(credit[0]!=null)credit[0].setVisibility(r!=null&&r.mirror?View.VISIBLE:View.GONE);
        };
        Runnable refresh=()->{
            if(working[0])return;
            long time=SystemClock.elapsedRealtime();
            if(lastRatesAttempt>0&&time-lastRatesAttempt<60000L){render.accept(cached(h),s(h,"Last check less than a minute ago","Последняя проверка менее минуты назад"));return;}
            lastRatesAttempt=time;working[0]=true;render.accept(cached(h),s(h,"Updating…","Обновление…"));
            IO.execute(()->{
                Rates r=null;try{r=fetch();ratePrefs(h.getApplicationContext()).edit().putString("date",r.date).putString("usd",Double.toString(r.usd)).putString("eur",Double.toString(r.eur)).putBoolean("mirror",r.mirror).apply();}catch(Exception ignored){}
                final Rates got=r;MAIN.post(()->{working[0]=false;if(!d.isShowing())return;
                    Rates stored=got==null?cached(h):got;
                    render.accept(stored,got!=null?s(h,"Official daily rate","Официальный курс на дату"):stored==null?s(h,"Unavailable · try again","Нет данных · повторите попытку"):s(h,"Saved data · update unavailable","Сохранённые данные · обновить не удалось"));});
            });
        };
        TextView first=pill(h,col,s(h,"Refresh","Обновить"),refresh);
        credit[0]=pill(h,col,s(h,"Rates API · cbr-xml-daily.ru","Курсы валют, API · cbr-xml-daily.ru"),()->{d.dismiss();start(h,new Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://www.cbr-xml-daily.ru/")));});
        credit[0].setVisibility(View.GONE);
        pill(h,col,s(h,"Close","Закрыть"),d::dismiss);
        HomeDashboard.presentNativeGlassDialog(h,d,col);first.requestFocus();refresh.run();
    }
}
