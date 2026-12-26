package com.altvos;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Deterministic parsing and bounded history. Network and Android state stay in DashboardWidgets. */
final class DashboardProviderData {
    static JSONObject weather(JSONObject response,String query,String place)throws Exception {
        JSONObject current=response.getJSONObject("current");
        double temp=current.getDouble("temperature_2m"),feel=current.getDouble("apparent_temperature");
        if(!validTemp(temp)||!validTemp(feel))throw new IOException("Temperature");
        String observed=current.optString("time","");
        JSONObject out=new JSONObject().put("query",query).put("place",place).put("temperature",(int)Math.round(temp)).put("feels",(int)Math.round(feel)).put("condition",DashboardPolicy.weather(current.getInt("weather_code"))).put("observed",observed);
        putMetric(out,"wind",current.optDouble("wind_speed_10m",Double.NaN),500);
        putMetric(out,"precip",current.optDouble("precipitation",Double.NaN),1000);
        JSONArray hourly=new JSONArray(),daily=new JSONArray();
        JSONObject h=response.optJSONObject("hourly"),d=response.optJSONObject("daily");
        // Use the source's local timezone and actual time labels. Never align
        // a future forecast to UTC or fabricate rows if an array is incomplete.
        if(h!=null){JSONArray times=h.optJSONArray("time");if(times!=null)for(int i=0;i<Math.min(168,times.length())&&hourly.length()<24;i++){
            String stamp=times.optString(i,"");double value=metricAt(h,"temperature_2m",i),code=metricAt(h,"weather_code",i);
            if(!stamp.matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}")||observed.isEmpty()||stamp.compareTo(observed)<0||!validTemp(value)||!validCode(code))continue;
            JSONObject row=new JSONObject().put("time",stamp).put("hour",stamp.substring(11)).put("temperature",value).put("code",(int)code);
            putMetric(row,"probability",metricAt(h,"precipitation_probability",i),100);
            putMetric(row,"precip",metricAt(h,"precipitation",i),1000);
            putMetric(row,"wind",metricAt(h,"wind_speed_10m",i),500);
            hourly.put(row);
        }}
        if(d!=null){JSONArray days=d.optJSONArray("time");if(days!=null)for(int i=0;i<Math.min(7,days.length());i++){
            String day=DashboardContent.date(days.optString(i));double lo=metricAt(d,"temperature_2m_min",i),hi=metricAt(d,"temperature_2m_max",i),code=metricAt(d,"weather_code",i);
            if(day.isEmpty()||(!observed.isEmpty()&&day.compareTo(DashboardContent.date(observed))<0)||!validTemp(lo)||!validTemp(hi)||lo>hi||!validCode(code))continue;
            JSONObject row=new JSONObject().put("day",day).put("min",lo).put("max",hi).put("code",(int)code);
            putMetric(row,"precip",metricAt(d,"precipitation_sum",i),3000);
            putMetric(row,"wind",metricAt(d,"wind_speed_10m_max",i),500);
            daily.put(row);
        }}
        return out.put("hourly",hourly).put("daily",daily);
    }
    private static boolean validCode(double code){return Double.isFinite(code)&&code>=0&&code<=99&&code==Math.rint(code);}
    private static boolean validTemp(double value){return Double.isFinite(value)&&Math.abs(value)<=150;}
    private static double metricAt(JSONObject object,String key,int pos){JSONArray values=object.optJSONArray(key);return values==null?Double.NaN:values.optDouble(pos,Double.NaN);}
    private static void putMetric(JSONObject object,String key,double value,double max)throws Exception{if(Double.isFinite(value)&&value>=0&&value<=max)object.put(key,value);}
    private static boolean validPrice(double value){return Double.isFinite(value)&&value>0&&value<=1e10;}
    private static String cryptoSymbol(String pair){
        // Kraken's canonical pair keys and simple ALT/USD spellings only.
        switch(pair){case "XXBTZUSD":case "XBTUSD":case "BTCUSD":return "BTC";
            case "XETHZUSD":case "ETHUSD":return "ETH";case "SOLUSD":return "SOL";case "USDTZUSD":case "USDTUSD":return "USDT";default:return "";}
    }
    static JSONObject rates(JSONObject fiat,JSONObject crypto,JSONObject previous,long now,LocalDate today)throws Exception {
        if(previous==null)previous=new JSONObject();
        JSONObject out=new JSONObject(),fiatSeen=new JSONObject(),cryptoSeen=new JSONObject();
        JSONObject priorFiat=previous.optJSONObject("fiat_seen"),priorCrypto=previous.optJSONObject("crypto_seen");
        List<String> freshFiat=new ArrayList<>(),freshCrypto=new ArrayList<>();
        String fiatDate=fiat==null?"":DashboardContent.date(fiat.optString("fiat_date"));
        if(fiat!=null){for(String symbol:DashboardContent.FIAT){double val=fiat.optDouble(symbol,Double.NaN);if(validPrice(val)){out.put(symbol,val);freshFiat.add(symbol);fiatSeen.put(symbol,now);}}}
        if(crypto!=null){JSONArray errors=crypto.optJSONArray("error");JSONObject result=crypto.optJSONObject("result");
            if((errors==null||errors.length()==0)&&result!=null)for(java.util.Iterator<String> it=result.keys();it.hasNext();){
                String key=it.next(),symbol=cryptoSymbol(key);JSONObject quote=result.optJSONObject(key);JSONArray close=quote==null?null:quote.optJSONArray("c");double val=close==null?Double.NaN:close.optDouble(0,Double.NaN);
                if(!symbol.isEmpty()&&validPrice(val)){out.put(symbol,val);freshCrypto.add(symbol);cryptoSeen.put(symbol,now);}
            }
        }
        // Keep prior quote and its actual observation time on a partial outage.
        // Never allow a successful unrelated symbol to mark copied data fresh.
        for(String symbol:DashboardContent.SYMBOLS){if(out.has(symbol))continue;double value=previous.optDouble(symbol,Double.NaN);if(!validPrice(value))continue;
            out.put(symbol,value);boolean isCrypto=DashboardContent.CRYPTO.contains(symbol);
            JSONObject seen=isCrypto?cryptoSeen:fiatSeen,prior=isCrypto?priorCrypto:priorFiat;
            seen.put(symbol,prior==null?previous.optLong(isCrypto?"crypto_received":"received",0):prior.optLong(symbol,0));
        }
        if(freshFiat.isEmpty()&&freshCrypto.isEmpty())throw new IOException("No fresh valid rates");
        out.put("fiat_seen",fiatSeen).put("crypto_seen",cryptoSeen);
        out.put("fiat_date",freshFiat.isEmpty()?previous.optString("fiat_date",""):fiat.optString("fiat_date",""))
            .put("fiat_source",freshFiat.isEmpty()?"Банк России · из кэша":fiat.optString("fiat_source","Банк России"));
        out.put("crypto_received",freshCrypto.isEmpty()?previous.optLong("crypto_received",0):now)
            .put("crypto_source",freshCrypto.size()==DashboardContent.CRYPTO.size()?"Kraken · USD":freshCrypto.isEmpty()?"Kraken · сохранённые данные":"Kraken · частично из кэша");
        JSONObject history=new JSONObject(),old=previous.optJSONObject("history");
        for(String symbol:DashboardContent.SYMBOLS){
            JSONObject series=new JSONObject(),prev=old==null?null:old.optJSONObject(symbol);
            for(int i=6;i>=0;i--){String day=today.minusDays(i).toString();double value=prev==null?Double.NaN:prev.optDouble(day,Double.NaN);if(validPrice(value))series.put(day,value);}
            // Store only date-attributed fresh observations. Never add cache
            // to a new date merely because a different quote was refreshed.
            String day=freshFiat.contains(symbol)?fiatDate:freshCrypto.contains(symbol)?today.toString():"";
            if(!day.isEmpty()&&day.compareTo(today.minusDays(6).toString())>=0&&day.compareTo(today.toString())<=0)series.put(day,out.getDouble(symbol));
            if(series.length()>0)history.put(symbol,series);
        }
        return out.put("history",history);
    }
}
