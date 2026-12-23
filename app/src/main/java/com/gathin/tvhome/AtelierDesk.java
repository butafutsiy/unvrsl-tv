package com.gathin.tvhome;

import android.app.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.text.*;

/** The four glanceable utilities. Never query precise device location or invent numeric placeholders. */
final class AtelierDesk {
    final AtelierActivity a;
    final HubData hub; final HubNetwork net;
    int which; String status=""; boolean ratesBusy;
    AtelierDesk(AtelierActivity a){this.a=a;hub=new HubData(a);net=new HubNetwork(a);}
    String s(String en,String ru){return a.s(en,ru);}
    String[] titles(){return new String[]{s("Notes","Заметки"),s("Weather","Погода"),s("Rates","Курсы"),s("Network & VPN","Сеть и VPN")};}
    String weatherLine(){int p=hub.profile();if(hub.enabled(p,"weather")&&hub.get(p,"city").isEmpty())return s("Choose a city","Выбрать город");return hub.enabled(p,"weather")?hub.summary(p,"weather"):"Выключена";}
    String note(){return hub.get(hub.profile(),"notes");}
    String rateGlance(){int p=hub.profile();if(hub.get(p,"fx_fiat").isEmpty()&&hub.get(p,"fx_crypto").isEmpty())return s("No saved rates","Нет сохранённых курсов");return RateOptions.display(hub,hub.profile(),false,true).split("\n")[0];}
    String networkGlance(){HubNetwork.State n=net.read();if(!n.known)return s("Status unavailable","Статус недоступен");if(!n.online)return s("No internet","Без интернета");return n.ethernet?"Ethernet":n.wifi?"Wi-Fi":s("Online","В сети");}
    void strip(LinearLayout page){LinearLayout row=a.row();row.setBackground(a.bg(0xd21a2732,17,0));row.setPadding(a.u(5),a.u(4),a.u(5),a.u(4));page.addView(row,a.lp(-1,69));String[] names=titles();
        String[] subs={note().trim().isEmpty()?s("Write a note","Создать запись"):note().trim().replace('\n',' '),weatherLine(),rateGlance(),networkGlance()};
        for(int i=0;i<4;i++){final int k=i;LinearLayout b=a.col();b.setGravity(Gravity.CENTER_VERTICAL);b.setPadding(a.u(13),0,a.u(9),0);TextView title=a.txt(names[i],17,0xfff3f5f4,true);
            TextView subtitle=a.txt(subs[i],13,0xffc7d0d6,false);subtitle.setSingleLine();subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);LinearLayout top=a.row();AtelierGlyph glyph=new AtelierGlyph(a,k);top.addView(glyph,a.lp(19,19));a.space(top,8);top.addView(title);b.addView(top);a.space(b,4);b.addView(subtitle);
            a.control(b,"tool"+i,title,false,()->{which=k;status="";a.route(AtelierState.Screen.DESK,"deskMain");});
            b.setOnFocusChangeListener((v,on)->{a.focusStyle(b,title,on,false);subtitle.setTextColor(on?0xff273441:0xffc7d0d6);glyph.tint(on?0xff273441:0xffd7e3e7);});
            if(i>0){View line=new View(a);line.setBackgroundColor(0x577d91a0);row.addView(line,a.lp(1,30));}row.addView(b,new LinearLayout.LayoutParams(0,a.u(61),1));}
    }
    boolean visible(int kind){return !a.isFinishing()&&!a.isDestroyed()&&a.state().screen==AtelierState.Screen.DESK&&which==kind;}
    void update(int kind){if(visible(kind)){a.rememberFocus();a.render();}}
    void screen(LinearLayout page){a.space(page,22);a.heading(page,titles()[which],35);a.space(page,14);LinearLayout body=a.col();body.setPadding(a.u(20),a.u(15),a.u(20),a.u(16));body.setBackground(a.bg(0xcc1e2c38,18,0));page.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        if(which==0){
            String memo=note();TextView t=a.txt(memo.trim().isEmpty()?s("A place for your notes.","Здесь можно оставить заметку."):memo,22,0xfff3f5f4,false);t.setMaxLines(5);t.setEllipsize(android.text.TextUtils.TruncateAt.END);body.addView(t);
            a.space(body,14);LinearLayout controls=a.row();body.addView(controls);a.button(controls,"deskMain",s("Edit note","Редактировать"),180,40,false,this::edit);a.space(controls,10);
            a.button(controls,"lists",s("Lists","Списки"),150,40,false,()->TodoLists.open(a,hub,hub.profile(),()->update(0)));}
        if(which==1){
            int p=hub.profile();String city=hub.get(p,"city");body.addView(a.txt(weatherLine(),25,0xfff3f5f4,true));a.space(body,8);
            long at=hub.cachedAt(p,"weather");body.addView(a.txt(at==0?s("No saved forecast","Нет сохранённого прогноза"):"Open-Meteo · "+new SimpleDateFormat("dd MMM, HH:mm",Locale.getDefault()).format(new Date(at)),16,0xffc7d0d6,false));
            a.space(body,14);LinearLayout controls=a.row();body.addView(controls);a.button(controls,"deskMain",s("Choose city","Выбрать город"),169,42,false,this::city);
            if(!city.isEmpty()&&hub.enabled(p,"weather")){a.space(controls,8);a.button(controls,"refreshWeather",s("Refresh","Обновить"),128,42,false,()->weather(city,false));}}
        if(which==2){
            int p=hub.profile();TextView t=a.txt(RateOptions.display(hub,p,true),18,0xfff3f5f4,true);
            ScrollView scroll=new ScrollView(a);scroll.addView(t);body.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));a.space(body,8);
            LinearLayout controls=a.row();body.addView(controls);a.button(controls,"deskMain",s("Refresh rates","Обновить курсы"),187,40,false,this::rates);a.space(controls,8);
            a.button(controls,"symbols",s("Currencies","Выбрать валюты"),176,40,false,()->RateOptions.choose(a,hub,p,()->update(2)));}
        if(which==3){
            body.addView(a.txt(net.read().vpnText(),28,0xfff3f5f4,true));a.space(body,8);
            body.addView(a.txt(net.clientName()+" · "+net.read().internet(),16,0xffc7d0d6,false));a.space(body,15);
            LinearLayout controls=a.row();body.addView(controls);a.button(controls,"deskMain",s("VPN options","Настройки VPN"),192,42,true,()->net.open(()->{},()->update(3)));
            if(!net.selected().isEmpty()){a.space(controls,8);a.button(controls,"vpnQuick",s("Toggle VPN","Переключить VPN"),201,42,false,()->net.toggle(()->{},()->update(3)));}}
        if(!status.isEmpty()){a.space(body,12);body.addView(a.txt(status,16,0xffc7d0d6,false));}
    }
    AlertDialog.Builder dialog(){return new AlertDialog.Builder(a,android.R.style.Theme_Material_Dialog_Alert);}
    EditText field(){EditText f=new EditText(a);f.setTextColor(0xfff3f5f4);f.setHintTextColor(0xffb0bec9);f.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,a.u(19));f.setPadding(a.u(18),a.u(10),a.u(18),a.u(10));return f;}
    void present(AlertDialog.Builder b,EditText input){
        final String origin=a.focused();AlertDialog d=b.create();
        d.setOnDismissListener(x->a.refocus(origin));
        d.show();android.view.Window w=d.getWindow();if(w!=null){w.setBackgroundDrawable(a.bg(0xff202d3a,18,0x77bdcbd6));w.setLayout(a.u(520),-2);}
        for(int which:new int[]{AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE}){Button v=d.getButton(which);if(v==null)continue;v.setAllCaps(false);v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,a.u(16));v.setTextColor(0xfff3f5f4);v.setOnFocusChangeListener((btn,on)->{btn.setBackground(a.bg(on?0xfff3f5f4:0x00182028,8,0));v.setTextColor(on?0xff141e28:0xfff3f5f4);});}
        if(input!=null)input.requestFocus();
    }
    void edit(){final int p=hub.profile();final String original=hub.get(p,"notes");EditText input=field();input.setMinLines(2);input.setMaxLines(6);input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(500)});input.setText(original);input.setSelection(input.length());
        present(dialog().setTitle(s("Note","Заметка")).setView(input).setPositiveButton(s("Save","Сохранить"),(dd,w)->{
            if(hub.profile()!=p||!original.equals(hub.get(p,"notes")))status=s("Note changed. Reopen to edit.","Заметка изменилась. Откройте её заново.");else hub.put(p,"notes",input.getText().toString());update(0);}).setNegativeButton(android.R.string.cancel,null),input);}
    void city(){EditText input=field();input.setSingleLine();input.setHint(s("City name","Название города"));input.setText(hub.get(hub.profile(),"city"));
        present(dialog().setTitle(s("Forecast location","Город для прогноза")).setView(input).setPositiveButton(s("Find","Найти"),(dd,w)->{String q=input.getText().toString().trim();if(!q.isEmpty()&&q.length()<=100)weather(q,true);}).setNegativeButton(android.R.string.cancel,null),input);}
    int seq;
    void weather(String city,boolean change){final int p=hub.profile();final int generation=++seq;final String before=hub.get(p,"city");
        status=s("Updating…","Обновляем…");update(1);a.background(()->{try{HubData.Forecast f=HubData.weather(city);
            a.runOnUiThread(()->{if(generation!=seq||hub.profile()!=p||!before.equals(hub.get(p,"city")))return;if(change){hub.city(p,city);hub.enabled(p,"weather",true);}hub.cacheWeather(p,f);if(visible(1)){status="";update(1);}});}
            catch(Exception e){a.runOnUiThread(()->{if(generation==seq&&visible(1)&&hub.profile()==p){status=s("Cannot update. Saved forecast is unchanged.","Обновить не удалось. Сохранённый прогноз не изменился.");update(1);}});}});}
    void rates(){final int p=hub.profile();if(ratesBusy||!hub.enabled(p,"fx")||hub.get(p,"fx_optin").isEmpty()){status=s("Check the widget settings.","Проверьте настройки виджета.");update(2);return;}
        ratesBusy=true;status=s("Updating…","Обновляем…");update(2);a.background(()->{boolean failed=false;try{if(RateOptions.wants(hub,p,false))hub.cache(p,"fx_fiat",HubData.fiatRates());}catch(Exception e){failed=true;}
            try{if(RateOptions.wants(hub,p,true))hub.cache(p,"fx_crypto",HubData.cryptoRates());}catch(Exception e){failed=true;}
            final boolean err=failed;a.runOnUiThread(()->{ratesBusy=false;if(visible(2)&&hub.profile()==p){status=err?s("Some rates unavailable. Saved quotes retained.","Часть курсов недоступна. Последние значения сохранены."):"";update(2);}});});}
}
