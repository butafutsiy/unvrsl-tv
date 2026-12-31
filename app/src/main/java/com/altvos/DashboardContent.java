package com.altvos;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/** Pure, bounded presentation policy for provider data and opt-in notes. */
final class DashboardContent {
    static final List<String> FIAT=Collections.unmodifiableList(Arrays.asList("USD","EUR","CNY","THB","TRY"));
    static final List<String> CRYPTO=Collections.unmodifiableList(Arrays.asList("BTC","ETH","SOL","USDT"));
    static final List<String> SYMBOLS=Collections.unmodifiableList(Arrays.asList("USD","EUR","CNY","THB","TRY","BTC","ETH","SOL","USDT"));
    static final String DEFAULT_RATES="USD,EUR,CNY";
    static final int WEATHER_AUTO=4;
    static final int RATES_AUTO=3;
    static final int NEWS_AUTO=4;
    static final String[] WEATHER_FORMATS={"Сейчас","Почасовой · 24 ч","Прогноз · 3 дня","Прогноз · 7 дней","По размеру"};
    static final String[] RATES_FORMATS={"Компактный","Таблица","График · 7 дней","По размеру"};
    static final String[] NEWS_FORMATS={"Один заголовок","3 новости","5 новостей","Крупная карточка","По размеру"};
    static final String[] NOTE_SIZES={"Обычный","Мелкий","Крупный"};
    static final String[] NOTE_ALIGNMENTS={"Слева","По центру","Справа"};
    static final List<String> VISUAL_KEYS=Arrays.asList("weather_format","rates_format","rates_selection","news_format","note_size","note_align");
    static int formatCount(String key){return "weather_format".equals(key)?WEATHER_FORMATS.length:"rates_format".equals(key)?RATES_FORMATS.length:"news_format".equals(key)?NEWS_FORMATS.length:3;}
    // Existing explicit preferences keep their numeric meaning. Only unset ones
    // use adaptive presentation; the user can return to it at any time.
    static int defaultFormat(String key){return "weather_format".equals(key)?WEATHER_AUTO:"rates_format".equals(key)?RATES_AUTO:"news_format".equals(key)?NEWS_AUTO:0;}
    static String forecastCell(String label,double first,double second,boolean daily){
        String day=DashboardPolicy.limit(label,12).trim();
        if(day.isEmpty()||"—".equals(day))return "";
        if(daily){
            if(!Double.isFinite(first)&&!Double.isFinite(second))return "";
            return day+"\n"+signTemp(first)+" / "+signTemp(second);
        }
        if(!Double.isFinite(first))return "";
        return day+"\n"+signTemp(first);
    }
    /** Visual row uses only provider values. The delimiter cannot occur in
     * validated time/day labels or numeric temperatures. Keep the old textual
     * formatter for existing manual formats and source tests. */
    static String forecastVisual(String label,double first,double second,boolean daily,int mark){
        if(forecastCell(label,first,second,daily).isEmpty()||!label.matches("[0-9:.]{4,5}"))return "";
        if(!Double.isFinite(first)||Math.abs(first)>150)return "";
        if(daily&&(!Double.isFinite(second)||Math.abs(second)>150||first>second))return "";
        return label+"~"+signTemp(first)+"~"+(daily?signTemp(second):"")+"~"+Math.max(0,Math.min(5,mark))+"~"+first+"~"+(daily?second:first);
    }
    static int choice(int raw,int count){return raw>=0&&raw<count?raw:0;}
    static int next(int raw,int direction,int count){return Math.floorMod(choice(raw,count)+(direction<0?-1:1),count);}
    static boolean actionAllowed(String action){
        if(Arrays.asList("widget:weatherFormat","widget:ratesFormat","widget:newsFormat","widget:noteSize","widget:noteAlign").contains(action))return true;
        return action.startsWith("widget:rate:")&&SYMBOLS.contains(action.substring(12));
    }
    static List<String> selection(String raw){
        List<String> result=new ArrayList<>();
        if(raw!=null)for(String symbol:raw.split(","))if(SYMBOLS.contains(symbol)&&!result.contains(symbol))result.add(symbol);
        if(result.isEmpty())result.add("USD");
        return result;
    }
    /** OK toggles membership; Left/Right moves an enabled item by one place. Keep at least one. */
    static String editSelection(String raw,String symbol,int direction){
        List<String> out=selection(raw);
        if(!SYMBOLS.contains(symbol))return String.join(",",out);
        int from=out.indexOf(symbol);
        if(direction==0){if(from<0)out.add(symbol);else if(out.size()>1)out.remove(from);}
        else if(from>=0){int to=from+Integer.signum(direction);if(to>=0&&to<out.size())Collections.swap(out,from,to);}
        return String.join(",",out);
    }
    static String price(String symbol,double value){
        if(!Double.isFinite(value)||value<=0||value>1e10)return symbol+"  —";
        // THB, TRY and USDT can legitimately be fractional; retain useful precision.
        int digits=CRYPTO.contains(symbol)&&value<1?4:2;
        return symbol+"  "+DashboardPolicy.number(value,digits)+(CRYPTO.contains(symbol)?" $":" ₽");
    }
    static String noteText(String raw,boolean multiline){
        String s=DashboardPolicy.limit(raw,1000).replace("\r\n","\n").replace('\r','\n');
        if(!multiline)return DashboardPolicy.limit(s.replaceAll("\\s+"," ").trim(),80);
        String[] parts=s.split("\n",-1);List<String> out=new ArrayList<>();
        for(String line:parts){if(out.size()==7)break;out.add(DashboardPolicy.limit(line,100));}
        return DashboardPolicy.limit(String.join("\n",out).trim(),500);
    }
    static String date(String raw){
        if(raw==null)return "";
        try{
            if(raw.matches("\\d{2}\\.\\d{2}\\.\\d{4}"))return LocalDate.parse(raw,DateTimeFormatter.ofPattern("dd.MM.uuuu",Locale.ROOT).withResolverStyle(java.time.format.ResolverStyle.STRICT)).toString();
            if(raw.length()>=10 && raw.substring(0,10).matches("\\d{4}-\\d{2}-\\d{2}"))return LocalDate.parse(raw.substring(0,10)).toString();
        }catch(DateTimeParseException ignored){}
        return "";
    }
    static String shortDate(String raw){String day=date(raw);return day.isEmpty()?"—":day.substring(8,10)+"."+day.substring(5,7);}
    static String signTemp(double v){return !Double.isFinite(v)||Math.abs(v)>150?"—":(v>0?"+":"")+Math.round(v)+"°";}
    /** Fixed-size plot coordinates. Missing dates break the line. */
    static String ratePlot(double[] values){
        if(values==null||values.length<2||values.length>7)return "";
        double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
        boolean adjacent=false,previous=false;
        for(double value:values){
            boolean valid=Double.isFinite(value)&&value>0;
            if(valid){
                min=Math.min(min,value);
                max=Math.max(max,value);
                adjacent|=previous;
            }
            previous=valid;
        }
        if(!adjacent)return "";
        StringBuilder plot=new StringBuilder();
        previous=false;
        for(int i=0;i<values.length;i++){
            double value=values[i];
            boolean valid=Double.isFinite(value)&&value>0;
            if(valid){
                int x=5+i*230/(values.length-1);
                int y=max==min?30:54-(int)Math.round(48*(value-min)/(max-min));
                plot.append(previous?'L':'M').append(x).append(' ').append(y).append(' ');
            }
            previous=valid;
        }
        return plot.toString();
    }
    /** Graph retains gaps rather than treating missing days as 0 or inventing samples. */
    static String sparkline(double[] values){
        if(values==null||values.length<2||values.length>7)return "Мало данных";
        int count=0;double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY;
        for(double v:values)if(Double.isFinite(v)&&v>0){lo=Math.min(lo,v);hi=Math.max(hi,v);count++;}
        if(count<2)return "Мало данных";
        String bars="▁▂▃▄▅▆▇█";StringBuilder out=new StringBuilder();
        for(double v:values){if(!Double.isFinite(v)||v<=0)out.append('·');else out.append(bars.charAt(hi==lo?3:Math.max(0,Math.min(7,(int)Math.round(7*(v-lo)/(hi-lo))))));}
        return out.toString();
    }
}
