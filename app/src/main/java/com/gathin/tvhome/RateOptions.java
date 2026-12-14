package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;
import org.json.JSONObject;
import java.util.*;

final class RateOptions {
    static final String DEFAULT="USD,EUR,CNY,TON,BTC,SOL";
    static final String[] FIAT={"USD","EUR","CNY","GBP","JPY","CHF","HKD","AED","KZT","BYN","TRY","INR"};
    static final String[] CRYPTO={"TON","BTC","SOL","ETH","XRP"};
    static final String[] CODES={"USD","EUR","CNY","GBP","JPY","CHF","HKD","AED","KZT","BYN","TRY","INR","TON","BTC","SOL","ETH","XRP"};
    static final String[] LABELS={"USD · Доллар США","EUR · Евро","CNY · Юань","GBP · Фунт","JPY · Иена","CHF · Швейцарский франк","HKD · Гонконгский доллар","AED · Дирхам","KZT · Тенге","BYN · Белорусский рубль","TRY · Лира","INR · Рупия","TON · Toncoin","BTC · Bitcoin","SOL · Solana","ETH · Ethereum","XRP · XRP"};
    static final long FIAT_TTL=6*60*60_000L, CRYPTO_TTL=5*60_000L;
    static String normalize(String value){
        if(value==null||value.isEmpty())return DEFAULT;
        LinkedHashSet<String> selected=new LinkedHashSet<>();
        for(String c:value.split(","))if(Arrays.asList(CODES).contains(c))selected.add(c);
        return selected.isEmpty()?DEFAULT:String.join(",",selected);
    }
    static boolean valid(String value){return value!=null&&!value.isEmpty()&&value.equals(normalize(value));}
    static boolean crypto(String code){return Arrays.asList(CRYPTO).contains(code);}
    static String selected(HubData d,int p){return normalize(d.get(p,"fx_codes"));}
    static boolean wants(HubData d,int p,boolean crypto){
        for(String c:selected(d,p).split(","))if(crypto(c)==crypto)return true;
        return false;
    }
    static boolean stale(HubData d,int p){
        return wants(d,p,false)&&!d.fresh(p,"fx_fiat",FIAT_TTL)||wants(d,p,true)&&!d.fresh(p,"fx_crypto",CRYPTO_TTL);
    }
    static String display(HubData d,int p,boolean detail){return display(d,p,detail,false);}
    static String display(HubData d,int p,boolean detail,boolean compact){
        if(d.get(p,"fx_optin").isEmpty())return "Курсы выключены";
        JSONObject fiat=parse(d.get(p,"fx_fiat")),coins=parse(d.get(p,"fx_crypto"));
        StringBuilder text=new StringBuilder();int i=0;
        for(String code:selected(d,p).split(",")){
            boolean isCrypto=crypto(code);
            double value=(isCrypto?coins:fiat).optDouble(code,Double.NaN);
            String quote=Double.isFinite(value)&&value>0?String.format(Locale.ROOT,value<1?"%.3f":"%.2f",value)+(isCrypto?" $":" ₽"):"—";
            if(i>0)text.append(detail||i%2==0?"\n":"  ·  ");
            text.append(code).append(" ").append(quote);i++;
        }
        boolean stale=stale(d,p);
        if(!detail&&fiat.length()==0&&coins.length()==0)return "Нет данных";
        if(detail){
            if(wants(d,p,false))text.append("\n\nЦБ РФ · ").append(fiat.optString("date","нет данных"));
            if(wants(d,p,true))text.append("\nKraken · USD · ").append(coins.optString("date","нет данных"));
            if(stale)text.append("\nЕсть устаревшие или недоступные данные");
        }else if(stale&&!compact)text.append("\nКэш / нет данных");
        return text.toString();
    }
    static String withSymbols(String value){
        String[] symbols={"🇺🇸","🇪🇺","🇨🇳","🇬🇧","🇯🇵","🇨🇭","🇭🇰","🇦🇪","🇰🇿","🇧🇾","🇹🇷","🇮🇳","◈","₿","≋","Ξ","✕"};
        for(int i=0;i<CODES.length;i++)value=value.replaceAll("\\b"+CODES[i]+"(?= )",symbols[i]+" "+CODES[i]);
        return value;
    }
    private static JSONObject parse(String s){try{return new JSONObject(s);}catch(Exception e){return new JSONObject();}}
    static void choose(Activity a,HubData d,int p,Runnable changed){
        Set<String> selected=new LinkedHashSet<>(Arrays.asList(selected(d,p).split(",")));
        boolean[] checks=new boolean[CODES.length];for(int i=0;i<checks.length;i++)checks[i]=selected.contains(CODES[i]);
        new AlertDialog.Builder(a).setTitle("Какие курсы показывать")
            .setMultiChoiceItems(LABELS,checks,(dialog,i,on)->{if(on)selected.add(CODES[i]);else selected.remove(CODES[i]);})
            .setPositiveButton("Сохранить",(dialog,n)->{
                if(selected.isEmpty()){Toast.makeText(a,"Выберите хотя бы одну валюту или выключите виджет",Toast.LENGTH_LONG).show();return;}
                List<String> sorted=new ArrayList<>();for(String c:CODES)if(selected.contains(c))sorted.add(c);
                d.put(p,"fx_codes",String.join(",",sorted));d.put(p,"fx_optin","1");changed.run();
            }).setNeutralButton("По умолчанию",(dialog,n)->{d.put(p,"fx_codes",DEFAULT);d.put(p,"fx_optin","1");changed.run();})
            .setNegativeButton("Отмена",null).show();
    }
    static void open(Activity a,HubData d,int p,Runnable changed){
        new AlertDialog.Builder(a).setTitle("Курсы валют и криптовалют").setMessage(withSymbols(display(d,p,true)))
            .setPositiveButton("Выбрать валюты",(dialog,n)->choose(a,d,p,changed))
            .setNeutralButton("Обновить",(dialog,n)->{
                d.put(p,"fx_optin","1");d.invalidate(p,"fx_fiat");d.invalidate(p,"fx_crypto");changed.run();
            }).setNegativeButton(d.get(p,"fx_optin").isEmpty()?"Включить":"Выключить",(dialog,n)->{
                d.put(p,"fx_optin",d.get(p,"fx_optin").isEmpty()?"1":"");changed.run();
            }).show();
    }
}