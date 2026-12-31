package com.altvos;

import java.util.Arrays;
public final class DashboardContentTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args){
        check(DashboardContent.selection("USD,USD,none,TRY,BTC").equals(Arrays.asList("USD","TRY","BTC")),"unique allowlist selection");
        check(DashboardContent.selection("").equals(Arrays.asList("USD")),"nonempty legacy fail-safe");
        check(DashboardContent.editSelection("USD,EUR","TRY",0).equals("USD,EUR,TRY"),"add symbol");
        check(DashboardContent.editSelection("USD,EUR","USD",0).equals("EUR"),"remove symbol");
        check(DashboardContent.editSelection("USD","USD",0).equals("USD"),"cannot remove final item");
        check(DashboardContent.editSelection("USD,EUR,BTC","BTC",-1).equals("USD,BTC,EUR"),"move selected left");
        check(DashboardContent.editSelection("USD,EUR","USD",-1).equals("USD,EUR"),"boundary stays");
        check(DashboardContent.editSelection("USD,EUR","TRY",1).equals("USD,EUR"),"hidden symbol not moved");
        check(DashboardContent.editSelection("USD,EUR","private",0).equals("USD,EUR"),"no unknown symbol");
        check(DashboardContent.price("THB",2.45).equals("THB  2,45 ₽"),"fiat per unit");
        check(DashboardContent.price("BTC",99999).equals("BTC  99 999,00 $"),"crypto USD value");
        check(DashboardContent.price("BTC",Double.NaN).equals("BTC  —"),"missing quote remains missing");
        check(DashboardContent.sparkline(new double[]{Double.NaN,100,Double.NaN,120,Double.NaN,Double.NaN,110}).equals("·▁·█··▅"),"missing days retained");
        check(DashboardContent.sparkline(new double[]{Double.NaN,1,Double.NaN}).equals("Мало данных"),"one observation not graph");
        check(DashboardContent.sparkline(new double[]{10,10}).equals("▄▄"),"flat graph actual observations");
        check(DashboardContent.ratePlot(new double[]{10,12,Double.NaN,11,14}).equals("M5 54 L62 30 M177 42 L235 6 "),"line breaks at missing dates");
        check(DashboardContent.ratePlot(new double[]{10,Double.NaN,12}).isEmpty(),"no invented connection");
        check(DashboardContent.ratePlot(new double[]{10,10}).equals("M5 30 L235 30 "),"flat line stays centered");
        check(DashboardContent.date("25.12.2026").equals("2026-12-25"),"CBR date normalization");
        check(DashboardContent.date("2026-12-25T01:00:00+03:00").equals("2026-12-25"),"source local date retained");
        check(DashboardContent.date("garbage").isEmpty(),"no fake date");
        check(DashboardContent.noteText("one\ntwo\nthree",false).equals("one two three"),"legacy compact note");
        check(DashboardContent.noteText("one\ntwo\nthree",true).equals("one\ntwo\nthree"),"large note retains lines");
        check(DashboardContent.choice(-1,4)==0&&DashboardContent.next(0,-1,4)==3,"valid weather format cycle");
        check(DashboardContent.defaultFormat("weather_format")==4&&DashboardContent.defaultFormat("rates_format")==3&&DashboardContent.defaultFormat("news_format")==4,"unset format adapts");
        check(DashboardContent.formatCount("weather_format")==5&&DashboardContent.formatCount("rates_format")==4,"auto choice appended, existing IDs unchanged");
        check(DashboardContent.next(DashboardContent.WEATHER_AUTO,1,DashboardContent.WEATHER_FORMATS.length)==0&&DashboardContent.next(0,-1,DashboardContent.RATES_FORMATS.length)==DashboardContent.RATES_AUTO,"auto participates in cycle");
        check(DashboardContent.forecastCell("04:00",-24,Double.NaN,false).equals("04:00\n-24°"),"actual hourly sample");
        check(DashboardContent.forecastCell("31.12",-30,-22,true).equals("31.12\n-30° / -22°"),"actual low and high");
        check(DashboardContent.forecastCell("",-30,-22,true).isEmpty()&&DashboardContent.forecastCell("00:00",Double.NaN,Double.NaN,false).isEmpty(),"missing values not fabricated");
        check(DashboardContent.forecastVisual("04:00",-24,Double.NaN,false,5).startsWith("04:00~-24°~~5~-24.0"),"hour icon comes from source condition");
        check(DashboardContent.forecastVisual("31.12",-30,-22,true,1).equals("31.12~-30°~-22°~1~-30.0~-22.0"),"daily raw range remains measured");
        check(DashboardContent.forecastVisual("31.12",10,5,true,1).isEmpty()&&DashboardContent.forecastVisual("00:00",999,Double.NaN,false,1).isEmpty(),"invalid range not encoded");
        PreviewValues p=new PreviewValues();p.begin();
        check(p.put(true,"weather_format",3)&&p.put(true,"rates_selection","BTC,TRY")&&p.put(true,"note_align",2),"content choices staged");
        check(PreviewValues.actionAllowed("widget:rate:BTC")&&!PreviewValues.actionAllowed("widget:rate:unknown")&&!PreviewValues.actionAllowed("widget:note"),"visual not private-data actions");
        check(!p.put(true,"data_rates","fake")&&!p.put(true,"note","private"),"preview cannot mutate provider or note");
        p.cancel();check(p.get(true,"rates_selection",DashboardContent.DEFAULT_RATES).equals(DashboardContent.DEFAULT_RATES),"cancel leaves old selection");
        System.out.println("Dashboard content assertions passed");
    }
}
