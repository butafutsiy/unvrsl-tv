package com.altvos;

public final class DashboardPolicyTest {
    public static void main(String[] args) {
        assert DashboardPolicy.order("rates,rates,missing,notes").toString().equals("[rates, notes, weather, news, vpn, spotify, media]");
        assert DashboardPolicy.move("notes,weather,rates,news", "weather", -1).equals("weather,notes,rates,news,vpn,spotify,media");
        assert DashboardPolicy.move("notes,weather,rates,news", "notes", -1).equals("notes,weather,rates,news,vpn,spotify,media");
        assert DashboardPolicy.limit("A😀B", 2).equals("A😀");
        assert DashboardPolicy.stale(100_000, 0, 1000);
        assert DashboardPolicy.stale(100_000, 50_000, 1000);
        assert !DashboardPolicy.stale(100_000, 99_500, 1000);
        assert DashboardPolicy.allowedNewsLink("https://habr.com/ru/news/1234/");
        assert !DashboardPolicy.allowedNewsLink("https://habr.com.evil.example/ru/news/");
        assert !DashboardPolicy.allowedNewsLink("https://habr.com@evil.example/ru/news/");
        assert !DashboardPolicy.allowedNewsLink("http://habr.com/ru/news/");
        assert DashboardPolicy.weather(71).equals("Снег");
        assert DashboardPolicy.number(1234.56, 2).equals("1 234,56");
        assert DashboardPolicy.inlineWeather(true,true,true);
        assert !DashboardPolicy.inlineWeather(false,true,true);
        assert !DashboardPolicy.inlineWeather(true,false,true);
        assert !DashboardPolicy.inlineWeather(true,true,false);
        assert !DashboardPolicy.showCard("weather",true,true);
        assert DashboardPolicy.showCard("weather",true,false);
        assert !DashboardPolicy.showCard("weather",false,false);
        assert DashboardPolicy.showCard("notes",true,true);
        assert DashboardPolicy.weatherCaption("Иркутск",-31,"").equals("Иркутск -31°");
        assert DashboardPolicy.weatherCaption("Иркутск",-31,"Из кэша").equals("Иркутск -31° · Из кэша");
        assert DashboardPolicy.weatherCaption("Иркутск",null,"Нет данных").equals("Иркутск · Нет данных");
        assert DashboardPolicy.clockStyle(-1)==0;
        assert DashboardPolicy.clockStyle(3)==0;
        assert DashboardPolicy.nextClockStyle(0,0)==1;
        assert DashboardPolicy.nextClockStyle(1,1)==2;
        assert DashboardPolicy.nextClockStyle(2,1)==0;
        assert DashboardPolicy.nextClockStyle(0,-1)==2;
        assert DashboardPolicy.widgetInkMode(-1)==0 && DashboardPolicy.widgetInkMode(3)==0;
        assert DashboardPolicy.nextWidgetInkMode(0,1)==1 && DashboardPolicy.nextWidgetInkMode(1,1)==2 && DashboardPolicy.nextWidgetInkMode(2,1)==0;
        assert DashboardPolicy.vpnPlacement(-1)==0 && DashboardPolicy.vpnPlacement(3)==0;
        assert DashboardPolicy.nextVpnPlacement(0,1)==1 && DashboardPolicy.nextVpnPlacement(1,1)==2 && DashboardPolicy.nextVpnPlacement(2,1)==0;
        assert DashboardPolicy.nextVpnPlacement(0,-1)==2;
        assert DashboardPolicy.defaultEnabled("notes") && !DashboardPolicy.defaultEnabled("vpn") && !DashboardPolicy.defaultEnabled("spotify") && !DashboardPolicy.defaultEnabled("media");
        java.util.List<String> all=DashboardPolicy.IDS;
        assert DashboardPolicy.visible("notes,weather,rates,news,vpn,spotify,media",all,true).toString().equals("[notes, rates, news, vpn]");
        assert DashboardPolicy.visible("spotify,vpn,media,notes",all,true).toString().equals("[spotify, vpn, media, notes]");
        assert DashboardPolicy.visible("notes,weather,rates,news",java.util.Arrays.asList("notes","weather","rates","news"),true).toString().equals("[notes, rates, news]");
        System.out.println("Dashboard policy tests passed");
    }
}
