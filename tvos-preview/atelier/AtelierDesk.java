package com.unvrsl.tv.tvos;

import android.app.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.text.*;

/** The four glanceable utilities. Never query precise device location or invent numeric placeholders. */
final class AtelierDesk {
    final AtelierActivity a;
    int which; String status=""; boolean ratesBusy;
    AtelierDesk(AtelierActivity a){this.a=a;}
    String s(String en,String ru){return a.s(en,ru);}
    String[] titles(){return new String[]{s("Notes","Заметки"),s("Weather","Погода"),s("Rates","Курсы"),"VPN"};}
    String weatherLine(){Weather.Data d=Weather.cached(a);return !Weather.enabled(a)?s("Off","Выключена"):d!=null?Weather.formatTemp(a,d.temp)+" · "+d.place+(Weather.stale(a)?s(" · saved"," · сохранено"):""):Weather.manual(a)?Weather.place(a):s("Choose city","Выбрать город");}
    String note(){return NotesCalendarWidgets.getNotesFreeText(a);}
    String rateGlance(){String usd=a.prefs().getString("rateUSD","");return usd.isEmpty()?s("Bank of Russia","Банк России"):"USD "+usd+" ₽";}
    String rateDate(){return a.prefs().getString("rateDate","");}
    void strip(LinearLayout page){a.space(page,11);LinearLayout row=a.row();page.addView(row,a.lp(-1,62));String[] names=titles();
        String[] subs={note().trim().isEmpty()?s("Write a note","Создать запись"):note().trim().replace('\n',' '),weatherLine(),rateGlance(),VpnQuick.status(a)};
        for(int i=0;i<4;i++){final int k=i;LinearLayout b=a.col();b.setGravity(Gravity.CENTER_VERTICAL);b.setPadding(a.u(13),0,a.u(9),0);TextView title=a.txt(names[i],17,0xfff3f5f4,true);
            TextView subtitle=a.txt(subs[i],13,0xffc7d0d6,false);subtitle.setSingleLine();subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);b.addView(title);a.space(b,3);b.addView(subtitle);
            a.control(b,"tool"+i,title,false,()->{which=k;status="";a.route(AtelierState.Screen.DESK,"deskMain");if(k==2 && rateDate().isEmpty())rates();if(k==1&&Weather.manual(a)&&Weather.stale(a))weather();});
            b.setOnFocusChangeListener((v,on)->{a.focusStyle(b,title,on,false);subtitle.setTextColor(on?0xff273441:0xffc7d0d6);});
            if(k==3)VpnQuick.bind(a,b,subtitle);if(i>0)a.space(row,9);row.addView(b,new LinearLayout.LayoutParams(0,a.u(61),1));}
    }
    boolean visible(int kind){return !a.isFinishing()&&!a.isDestroyed()&&a.state().screen==AtelierState.Screen.DESK&&which==kind;}
    void update(int kind){if(visible(kind)){a.rememberFocus();a.render();}}
    void screen(LinearLayout page){a.space(page,22);a.heading(page,titles()[which],35);a.space(page,14);LinearLayout body=a.col();body.setPadding(a.u(20),a.u(15),a.u(20),a.u(16));body.setBackground(a.bg(0xd91b2630,17,0x65a0aeb9));page.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        if(which==0){
            String memo=note();TextView t=a.txt(memo.trim().isEmpty()?s("A place for your notes.","Здесь можно оставить заметку."):memo,22,0xfff3f5f4,false);t.setMaxLines(5);t.setEllipsize(android.text.TextUtils.TruncateAt.END);body.addView(t);
            java.util.List<NotesCalendarWidgets.NoteItem> items=NotesCalendarWidgets.getNoteItems(a);
            if(!items.isEmpty()){a.space(body,6);body.addView(a.txt(s("Checklist","Список")+": "+items.size(),15,0xffc7d0d6,false));}
            a.space(body,14);a.button(body,"deskMain",s("Edit note","Редактировать"),180,40,false,()->edit());}
        if(which==1){
            Weather.Data d=Weather.cached(a);body.addView(a.txt(weatherLine(),30,0xfff3f5f4,true));
            if(d!=null){a.space(body,7);body.addView(a.txt(Weather.describe(a,d.code,d.day)+" · "+Weather.sourceName(d.source),17,0xffc7d0d6,false));
                body.addView(a.txt(s("Saved: ","Сохранено: ")+new SimpleDateFormat("dd MMM, HH:mm",Locale.getDefault()).format(new Date(d.fetchedAt)),14,0xffc7d0d6,false));}
            else if(Weather.manual(a)) body.addView(a.txt(s("No saved forecast","Нет сохранённого прогноза"),16,0xffc7d0d6,false));
            a.space(body,13);LinearLayout controls=a.row();body.addView(controls);a.button(controls,"deskMain",s("Choose city","Выбрать город"),169,42,false,()->city());
            if(Weather.manual(a)){a.space(controls,8);a.button(controls,"refreshWeather",s("Refresh","Обновить"),128,42,false,()->weather());}}
        if(which==2){
            String date=rateDate();body.addView(a.txt(date.isEmpty()?s("No saved rates","Нет сохранённых курсов"):s("Official rates for ","Официальный курс на ")+date,23,0xfff3f5f4,true));a.space(body,9);
            if(!date.isEmpty())for(String c:AtelierRates.CODES){body.addView(a.txt("1 "+c+"    "+a.prefs().getString("rate"+c,"")+" ₽",22,0xfff3f5f4,false));a.space(body,3);}
            body.addView(a.txt(s("Source: Bank of Russia","Источник: Банк России"),15,0xffc7d0d6,false));a.space(body,15);
            a.button(body,"deskMain",s("Refresh rates","Обновить курсы"),187,42,false,()->rates());}
        if(which==3){
            body.addView(a.txt(VpnQuick.status(a),28,0xfff3f5f4,true));a.space(body,6);body.addView(a.txt(s("Use your installed VPN app or Android VPN settings.","Откроется установленный VPN-клиент или настройки VPN телевизора."),16,0xffc7d0d6,false));a.space(body,15);
            a.button(body,"deskMain",s("Open VPN","Открыть VPN"),168,42,true,()->VpnQuick.openClient(a));}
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
    void edit(){EditText input=field();input.setMinLines(2);input.setMaxLines(6);input.setText(note());input.setSelection(input.length());
        present(dialog().setTitle(s("Note","Заметка")).setView(input).setPositiveButton(s("Save","Сохранить"),(d,w)->{NotesCalendarWidgets.setNotesFreeText(a,input.getText().toString());update(0);}).setNegativeButton(android.R.string.cancel,null),input);}
    void city(){EditText input=field();input.setSingleLine();input.setHint(s("City name","Название города"));present(dialog().setTitle(s("Forecast location","Город для прогноза")).setView(input).setPositiveButton(s("Find","Найти"),(d,w)->{
        final String q=input.getText().toString().trim();if(q.isEmpty())return;status=s("Searching…","Ищем город…");update(1);
        a.background(()->{try{List<Weather.Place> p=Weather.search(q);a.runOnUiThread(()->{if(!visible(1))return;if(p.isEmpty()){status=s("City not found","Город не найден");update(1);return;}
            String[] labels=new String[p.size()];for(int i=0;i<p.size();i++)labels[i]=p.get(i).name+" · "+p.get(i).detail;
            present(dialog().setTitle(s("Choose city","Выберите город")).setItems(labels,(dlg,k)->{Weather.Place pl=p.get(k);Weather.prefs(a).edit().putBoolean(Weather.K_ENABLED,true).putBoolean(Weather.K_MANUAL,true).putString(Weather.K_PLACE,pl.name).putFloat(Weather.K_LAT,(float)pl.lat).putFloat(Weather.K_LON,(float)pl.lon).apply();Weather.changed(a);weather();}).setOnCancelListener(dlg->{status="";update(1);}),null);});}
        catch(Exception ex){a.runOnUiThread(()->{if(visible(1)){status=s("City search unavailable. Check your connection.","Поиск городов недоступен. Проверьте сеть.");update(1);}});}});}).setNegativeButton(android.R.string.cancel,null),input);}
    void weather(){if(!Weather.manual(a)||!Weather.enabled(a))return;long before=Weather.prefs(a).getLong(Weather.K_CACHE_AT,0);status=s("Updating…","Обновляем…");update(1);
        Weather.refresh(a,true,()->{if(visible(1)){status=Weather.prefs(a).getLong(Weather.K_CACHE_AT,0)>before?"":s("Update failed. Saved data is unchanged.","Обновить не удалось. Сохранённые данные не изменились.");update(1);}});}
    void rates(){if(ratesBusy)return;ratesBusy=true;status=s("Updating…","Обновляем…");update(2);a.background(()->{
        try{AtelierRates.Snapshot r=AtelierRates.fetch();SharedPreferences.Editor ed=a.prefs().edit().putString("rateDate",r.date);
            for(String code:AtelierRates.CODES)ed.putString("rate"+code,String.format(Locale.getDefault(),"%.2f",r.values.get(code)));ed.apply();
            a.runOnUiThread(()->{ratesBusy=false;if(visible(2)){status="";update(2);}});}
        catch(Exception e){a.runOnUiThread(()->{ratesBusy=false;if(visible(2)){status=s("Cannot reach the source. Saved rates are unchanged.","Источник недоступен. Сохранённые курсы не изменились.");update(2);}});}
    });}
}
