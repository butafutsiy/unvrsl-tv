package com.altvos;

import java.time.LocalDate;
import org.json.JSONArray;
import org.json.JSONObject;

/** Test source-shaped payloads without network or Android runtime. */
public final class DashboardProviderDataTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception {
        JSONObject h=new JSONObject().put("time",new JSONArray().put("2026-12-26T08:00").put("2026-12-26T09:00").put("2026-12-26T10:00").put("2026-12-26T11:00"))
          .put("temperature_2m",new JSONArray().put(-20).put(-19).put(JSONObject.NULL).put(-17))
          .put("weather_code",new JSONArray().put(0).put(2).put(3).put(71)).put("precipitation_probability",new JSONArray().put(0).put(10).put(20).put(35));
        JSONObject d=new JSONObject().put("time",new JSONArray().put("2026-12-26").put("2026-12-27").put("2026-12-28").put("2026-12-29"))
          .put("temperature_2m_min",new JSONArray().put(-29).put(-25).put(-20).put(-10))
          .put("temperature_2m_max",new JSONArray().put(-16).put(-12).put(-9).put(-12))
          .put("weather_code",new JSONArray().put(3).put(71).put(1).put(0)).put("precipitation_sum",new JSONArray().put(0).put(1.2).put(0).put(3));
        JSONObject w=new JSONObject().put("current",new JSONObject().put("time","2026-12-26T08:45").put("temperature_2m",-20.2).put("apparent_temperature",-24.8).put("weather_code",2).put("wind_speed_10m",14.2).put("precipitation",0))
          .put("hourly",h).put("daily",d);
        JSONObject forecast=DashboardProviderData.weather(w,"Иркутск","Иркутск");
        check(forecast.getInt("temperature")==-20&&forecast.getInt("feels")==-25,"real current and apparent");
        check(forecast.getDouble("wind")==14.2&&forecast.getDouble("precip")==0,"zero precip remains zero, wind observed");
        check(forecast.getJSONArray("hourly").length()==2,"skip past and missing hourly rows");
        check(forecast.getJSONArray("hourly").getJSONObject(0).getString("hour").equals("09:00"),"preserve source local labels");
        check(forecast.getJSONArray("hourly").getJSONObject(1).getInt("probability")==35,"real probability");
        check(forecast.getJSONArray("daily").length()==3,"invalid min>max rejected");
        check(forecast.getJSONArray("daily").getJSONObject(1).getDouble("precip")==1.2,"actual daily sum");
        JSONObject fiat=new JSONObject().put("fiat_date","25.12.2026").put("USD",81.9).put("TRY",2.45).put("fiat_source","Банк России");
        JSONObject crypto=new JSONObject().put("error",new JSONArray()).put("result",new JSONObject().put("XXBTZUSD",new JSONObject().put("c",new JSONArray().put("99000.5"))).put("SOLUSD",new JSONObject().put("c",new JSONArray().put("NaN"))).put("ETHUSDT",new JSONObject().put("c",new JSONArray().put("123"))));
        LocalDate day=LocalDate.parse("2026-12-26");long now=1770000000000L;
        JSONObject prev=new JSONObject().put("SOL",120).put("crypto_received",now-6000000).put("ETH",3000).put("history",new JSONObject().put("USD",new JSONObject().put("2026-12-18",100).put("2026-12-24",82)).put("SOL",new JSONObject().put("2026-12-25",120)));
        JSONObject rates=DashboardProviderData.rates(fiat,crypto,prev,now,day);
        check(rates.getDouble("TRY")==2.45&&rates.getDouble("BTC")==99000.5,"valid provider values");
        check(rates.getDouble("SOL")==120&&rates.getDouble("ETH")==3000,"keep prior invalid/missing or wrong-quote pair instead of fabricating");
        check(rates.getJSONObject("crypto_seen").getLong("SOL")==now-6000000,"stale cache retains observation time");
        JSONObject history=rates.getJSONObject("history");
        check(history.getJSONObject("USD").has("2026-12-25")&&!history.getJSONObject("USD").has("2026-12-26")&&!history.getJSONObject("USD").has("2026-12-18"),"actual CBR date, bounded 7-day window");
        check(history.getJSONObject("BTC").has("2026-12-26")&&!history.getJSONObject("SOL").has("2026-12-26"),"new day not fabricated in stale currency");
        JSONObject onlyCrypto=DashboardProviderData.rates(null,crypto,rates,now+3600000,day);
        check(onlyCrypto.getDouble("USD")==81.9&&onlyCrypto.getJSONObject("fiat_seen").getLong("USD")==now,"fiat failure doesn't block crypto and does not refresh fiat time");
        boolean failed=false;try{DashboardProviderData.rates(null,null,rates,now,day);}catch(Exception e){failed=true;}
        check(failed,"all failed refresh is not success");
        if(args.length>0){JSONObject raw=new JSONObject(java.nio.file.Files.readString(java.nio.file.Path.of(args[0])));JSONObject live=DashboardProviderData.weather(raw,"Иркутск","Иркутск");check(live.getJSONArray("daily").length()==7&&live.getJSONArray("hourly").length()>20,"real Open-Meteo sample");System.out.println("Live provider sample parsed: "+live.getJSONArray("daily").length()+" days, "+live.getJSONArray("hourly").length()+" hours");}
        System.out.println("Dashboard provider assertions passed");
    }
}
