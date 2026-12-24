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

    private UnvrslUtilities() {}
    static String s(Context c,String en,String ru){return I18n.getLang(c).startsWith("ru")?ru:en;}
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

    static View createVpnWidget(MainActivity host){
        android.widget.FrameLayout card=HomeDashboard.createBaseGlassCard(host,0xFF30D158);
        LinearLayout col=new LinearLayout(host);col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head=new LinearLayout(host);head.setOrientation(LinearLayout.HORIZONTAL);head.setGravity(Gravity.CENTER_VERTICAL);
        float density=host.getResources().getDisplayMetrics().density;
        int size=Math.round(17*density);
        android.widget.ImageView shield=new android.widget.ImageView(host);shield.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams glp=new LinearLayout.LayoutParams(size,size);glp.setMarginEnd(Math.round(7*density));head.addView(shield,glp);
        TextView header=new TextView(host);HomeDashboard.styleUnifiedWidgetHeader(host,null,header,"VPN");
        head.addView(header,new LinearLayout.LayoutParams(0,-2,1));col.addView(head,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout body=new LinearLayout(host);body.setOrientation(LinearLayout.HORIZONTAL);body.setGravity(Gravity.CENTER_VERTICAL);
        final View indicator=new View(host);
        LinearLayout.LayoutParams ilp=new LinearLayout.LayoutParams(Math.round(7*density),Math.round(7*density));
        ilp.setMarginEnd(Math.round(7*density));body.addView(indicator,ilp);
        TextView state=new TextView(host);state.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,22f);
        state.setTypeface(Ui.font(host,"semibold"));state.setIncludeFontPadding(false);state.setMaxLines(1);state.setEllipsize(android.text.TextUtils.TruncateAt.END);state.setGravity(Gravity.CENTER_VERTICAL);
        body.addView(state,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams slp=new LinearLayout.LayoutParams(-1,0,1);slp.topMargin=Math.round(4*density);col.addView(body,slp);
        TextView detail=new TextView(host);detail.setTextColor(0xDCE7EDF7);detail.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,12.5f);
        detail.setIncludeFontPadding(false);detail.setSingleLine(true);detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(detail,new LinearLayout.LayoutParams(-1,-2));
        card.addView(col,new android.widget.FrameLayout.LayoutParams(-1,-1));
        Runnable bind=()->{
            int now=vpnState(host);
            state.setText(now==1?s(host,"On","Вкл."):now==0?s(host,"Off","Выкл."):s(host,"Unknown","Нет данных"));
            state.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,now<0?17f:22f);
            state.setTextColor(Color.WHITE);
            int color=now==1?0xFFA3EBC6:now==0?0x99D4DCE9:0xFFE7BD7A;
            android.graphics.drawable.GradientDrawable dot=new android.graphics.drawable.GradientDrawable();
            dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);dot.setColor(color);indicator.setBackground(dot);
            shield.setImageBitmap(Glyphs.get("shield",size,0xE6FFFFFF));
            detail.setText(now==1?s(host,"Connected","Подключён"):now==0?s(host,"Not detected","Не обнаружен"):s(host,"Unavailable","Недоступно"));
            card.setContentDescription("VPN, "+state.getText()+", "+detail.getText());
        };
        Runnable tick=new Runnable(){@Override public void run(){if(!card.isAttachedToWindow())return;if(host.resumed&&card.isShown())bind.run();card.postDelayed(this,2500);}};
        card.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){public void onViewAttachedToWindow(View v){card.removeCallbacks(tick);card.post(tick);}public void onViewDetachedFromWindow(View v){card.removeCallbacks(tick);}});
        card.setOnClickListener(v->open(host,VPN));bind.run();return card;
    }
    private static void showRates(MainActivity h){UniversalQuotes.show(h);}
}
