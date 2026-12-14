package com.gathin.tvhome;

import android.app.Activity;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.Locale;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

final class ForecastSheet extends FrameLayout {
    private final LinearLayout body,actions;
    private final Activity host;
    private final Runnable dismiss;
    private final float scale;
    final int profile;
    final String cityName;
    private final HubData data;
    private final TextView retry;
    private int dp(int x){return Math.round(x*scale);}
    ForecastSheet(Activity a,View root,int p,HubData source,Runnable close,Runnable city,Runnable reload){
        super(a);host=a;dismiss=close;profile=p;data=source;cityName=source.get(p,"city");
        scale=getResources().getDisplayMetrics().density*Math.min(1f,getResources().getConfiguration().screenHeightDp/510f);
        setBackgroundColor(0x28000000);setOnClickListener(v->close.run());
        LinearLayout glass=new LinearLayout(a);glass.setOrientation(LinearLayout.VERTICAL);
        glass.setClickable(true);
        glass.setBackground(TvGlass.panel(glass,root,26,72));
        LinearLayout panel=new LinearLayout(a);panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable shade=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x162a2a2e,0x78101012});
        shade.setCornerRadius(dp(26));panel.setBackground(shade);
        panel.setPadding(dp(18),dp(14),dp(18),dp(12));glass.setPadding(0,0,0,0);
        glass.addView(panel,new LinearLayout.LayoutParams(-1,-2));
        LayoutParams params=new LayoutParams(dp(420),-2,Gravity.START|Gravity.CENTER_VERTICAL);
        params.setMarginStart(dp(32));addView(glass,params);
        body=new LinearLayout(a);body.setOrientation(LinearLayout.VERTICAL);panel.addView(body);
        actions=new LinearLayout(a);panel.addView(actions);
        button("Город",()->{dismiss.run();city.run();});
        retry=button("Обновить",reload);button("Готово",close);
    }
    private TextView text(String value,int size,int color){
        TextView t=new TextView(host);t.setGravity(Gravity.CENTER);t.setTypeface(new Design(host).face);t.setTextColor(color==Color.WHITE?new Design(host).text:color);t.setText(value);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,dp(size));t.setIncludeFontPadding(false);
        t.setTypeface(new Design(host).face);t.setSingleLine();t.setEllipsize(android.text.TextUtils.TruncateAt.END);return t;
    }
    private TextView button(String title,Runnable run){
        TextView t=text(title,14,Color.WHITE);t.setTextColor(new Design(host).ink());
        t.setBackground(new Design(host).row(host,14));t.setFocusable(true);t.setClickable(true);t.setOnClickListener(v->run.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(42),1);lp.setMargins(dp(3),dp(2),dp(3),0);
        actions.addView(t,lp);return t;
    }
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();retry.requestFocus();}
    private void line(String s,int size,int height){
        body.addView(text(s,size,size<14?0xffdadade:Color.WHITE),new LinearLayout.LayoutParams(-1,dp(height)));
    }
    private static String value(JSONObject j,String key,String suffix){
        return j.isNull(key)?"–":Math.round(j.optDouble(key))+suffix;
    }
    private ImageView weatherIcon(int code){
        ImageView icon=new ImageView(host);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setImageResource(code<0?R.drawable.weather_unknown:code==0?R.drawable.weather_sun:code>=95?R.drawable.weather_storm:code>=71&&code<=77||code==85||code==86?R.drawable.weather_snow:code>=51?R.drawable.weather_rain:R.drawable.weather_cloud);
        icon.setContentDescription(HubData.condition(code));
        icon.setPadding(dp(3),dp(2),dp(3),dp(2));
        return icon;
    }
    private void section(String title){
        TextView heading=text(title,12,0xffc4c4cc);heading.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        body.addView(heading,new LinearLayout.LayoutParams(-1,dp(22)));
    }
    private void rule(){
        View rule=new View(host);rule.setBackgroundColor(0x24ffffff);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(1));p.topMargin=dp(3);p.bottomMargin=dp(3);body.addView(rule,p);
    }
    void render(boolean loading){
        body.removeAllViews();retry.setText(loading?"Обновление…":"Обновить");retry.setEnabled(!loading);
        line(data.get(profile,"city"),18,25);
        boolean fresh=data.fresh(profile,"weather",1800000L);
        try{
            JSONObject report=new JSONObject(data.get(profile,"report"));
            JSONObject now=report.getJSONObject("current"),hour=report.getJSONObject("hourly"),days=report.getJSONObject("daily");
            line(value(now,"temperature_2m","°"),52,60);
            line(HubData.condition(now.optInt("weather_code",-1)),15,20);
            line("Влажность "+value(now,"relative_humidity_2m","%")+"     Ветер "+value(now,"wind_speed_10m"," км/ч"),13,25);
            rule();section("ПО ЧАСАМ");
            LinearLayout hours=new LinearLayout(host);body.addView(hours,new LinearLayout.LayoutParams(-1,dp(68)));
            JSONArray times=hour.getJSONArray("time"),temps=hour.getJSONArray("temperature_2m"),codes=hour.getJSONArray("weather_code");
            int first=HubData.firstHour(times,now.optString("time",""));
            for(int i=first;i<Math.min(first+6,times.length());i++){
                LinearLayout col=new LinearLayout(host);col.setOrientation(LinearLayout.VERTICAL);
                hours.addView(col,new LinearLayout.LayoutParams(0,-1,1));
                String time=times.getString(i);
                col.addView(text(time.substring(time.indexOf('T')+1),12,0xffdedee2),new LinearLayout.LayoutParams(-1,dp(20)));
                col.addView(weatherIcon(codes.optInt(i,-1)),new LinearLayout.LayoutParams(-1,dp(25)));
                col.addView(text(temps.isNull(i)?"–":Math.round(temps.getDouble(i))+"°",15,Color.WHITE),new LinearLayout.LayoutParams(-1,dp(22)));
            }
            rule();section("ПРОГНОЗ НА 5 ДНЕЙ");
            JSONArray lows=days.getJSONArray("temperature_2m_min"),highs=days.getJSONArray("temperature_2m_max");
            JSONArray rain=days.optJSONArray("precipitation_probability_max"),sky=days.optJSONArray("weather_code");
            int count=Math.min(5,Math.min(lows.length(),highs.length()));float min=100,max=-100;
            for(int i=0;i<count;i++)if(!lows.isNull(i)&&!highs.isNull(i)){
                min=Math.min(min,(float)lows.getDouble(i));max=Math.max(max,(float)highs.getDouble(i));
            }
            for(int i=0;i<count;i++){
                if(lows.isNull(i)||highs.isNull(i))continue;
                int low=(int)Math.round(lows.getDouble(i)),high=(int)Math.round(highs.getDouble(i));
                LocalDate date=LocalDate.parse(days.getJSONArray("time").getString(i));
                String day=i==0?"Сегодня":date.format(DateTimeFormatter.ofPattern("EEE",new Locale("ru")));
                LinearLayout row=new LinearLayout(host);row.setGravity(Gravity.CENTER_VERTICAL);
                body.addView(row,new LinearLayout.LayoutParams(-1,dp(31)));
                TextView name=text(day,14,Color.WHITE);name.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                row.addView(name,new LinearLayout.LayoutParams(dp(69),-1));
                row.addView(weatherIcon(sky==null?-1:sky.optInt(i,-1)),new LinearLayout.LayoutParams(dp(26),dp(24)));
                row.addView(text(rain==null||rain.isNull(i)?"":rain.optInt(i)+"%",12,0xff93c5ff),new LinearLayout.LayoutParams(dp(43),-1));
                row.addView(text(low+"°",14,0xffbcbcc3),new LinearLayout.LayoutParams(dp(49),-1));
                float range=Math.max(1,Math.round(max)-Math.round(min));
                float start=(low-Math.round(min))/range,end=(high-Math.round(min))/range;
                View bar=new View(host){
                    final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
                    @Override protected void onDraw(Canvas c){
                        float h=getHeight(),w=getWidth()-h;pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeWidth(h);
                        pen.setColor(0x40ffffff);c.drawLine(h/2,h/2,w+h/2,h/2,pen);
                        pen.setColor(0xff93c5ff);c.drawLine(h/2+w*start,h/2,h/2+w*end,h/2,pen);
                    }
                };
                row.addView(bar,new LinearLayout.LayoutParams(0,dp(5),1));
                row.addView(text(high+"°",14,Color.WHITE),new LinearLayout.LayoutParams(dp(46),-1));
            }
            line("Open-Meteo  ·  "+(loading?"Обновление…":fresh?"Данные на "+now.optString("time","").replace('T',' '):"Сохранённые данные"),12,28);
        }catch(Exception invalid){
            body.removeAllViews();line(data.get(profile,"city"),20,40);
            line(loading?"Загружаем прогноз…":"Прогноз недоступен",17,56);
            if(!loading)line("Проверьте название города и подключение",13,36);
        }
    }
}
