package com.altvos;

public final class DashboardPolicyTest {
    public static void main(String[] args) {
        assert DashboardPolicy.order("rates,rates,missing,notes").toString().equals("[rates, notes, weather, news, vpn, spotify, media, calendar, youtube, lampa, vkvideo, rutube, worldclock]");
        assert DashboardPolicy.move("notes,weather,rates,news", "weather", -1).equals("weather,notes,rates,news,vpn,spotify,media,calendar,youtube,lampa,vkvideo,rutube,worldclock");
        assert DashboardPolicy.move("notes,weather,rates,news", "notes", -1).equals("notes,weather,rates,news,vpn,spotify,media,calendar,youtube,lampa,vkvideo,rutube,worldclock");
        assert !DashboardPolicy.defaultEnabled("worldclock");
        assert DashboardPolicy.calendarWeek(java.time.LocalDate.of(2026,12,31)).equals("28,29,30,31,1,2,3");
        assert DashboardPolicy.limit("A😀B", 2).equals("A😀");
        assert DashboardPolicy.stale(100_000, 0, 1000);
        assert DashboardPolicy.stale(100_000, 50_000, 1000);
        assert !DashboardPolicy.stale(100_000, 99_500, 1000);
        assert DashboardPolicy.allowedNewsLink("https://habr.com/ru/news/1234/");
        assert DashboardPolicy.allowedNewsLink("https://lenta.ru/news/2026/12/test/",1);
        assert !DashboardPolicy.allowedNewsLink("https://lenta.ru/news/2026/12/test/",0);
        assert !DashboardPolicy.allowedNewsLink("https://lenta.ru/news/../redirect",1);
        assert !DashboardPolicy.allowedNewsLink("https://lenta.ru.example/news/x",1);
        assert !DashboardPolicy.allowedNewsLink("https://habr.com.evil.example/ru/news/");
        assert !DashboardPolicy.allowedNewsLink("https://habr.com@evil.example/ru/news/");
        assert !DashboardPolicy.allowedNewsLink("http://habr.com/ru/news/");
        // Provider source order and validated, publisher-owned RSS links/images.
        assert DashboardPolicy.NEWS_FEEDS.length==4;
        assert DashboardPolicy.nextNewsSource(3,1)==0;
        assert DashboardPolicy.nextNewsSource(0,-1)==3;
        assert DashboardPolicy.nextNewsSource(1,1)==2;
        assert DashboardPolicy.newsSource(99)==0;
        assert DashboardPolicy.allowedNewsLink("https://dtf.ru/cinema/5501224-bajopik-basta-nachalo-igry?from=rss",2);
        assert DashboardPolicy.allowedNewsLink("https://vc.ru/hr/3358899-v-yaponii-slovo-goda-gyurareru?from=rss",3);
        assert !DashboardPolicy.allowedNewsLink("https://vc.ru/hr/3358899-test",2);
        assert !DashboardPolicy.allowedNewsLink("https://dtf.ru/cinema/%2e%2e/5501224-test",2);
        assert !DashboardPolicy.allowedNewsLink("https://dtf.ru:444/cinema/5501224-test",2);
        assert !DashboardPolicy.allowedNewsLink("https://dtf.ru.evil.invalid/cinema/5501224-test",2);
        String dtfOriginal="https://leonardo.osnova.io/7bca1950-ffda-567f-b8db-638a50408943/";
        String resized=dtfOriginal+"-/resize/400/";
        assert DashboardPolicy.newsImage(dtfOriginal,2).equals(resized);
        assert DashboardPolicy.newsImage(dtfOriginal+"-/resize/1300/",3).equals(resized);
        assert DashboardPolicy.newsImage(resized,3).equals(resized);
        assert DashboardPolicy.newsImage(dtfOriginal,0).isEmpty();
        assert DashboardPolicy.newsImage("https://leonardo.osnova.io/redirect/",2).isEmpty();
        assert DashboardPolicy.newsImage("https://leonardo.osnova.io.evil.invalid/7bca1950-ffda-567f-b8db-638a50408943/",2).isEmpty();
        assert DashboardPolicy.newsImage("http://leonardo.osnova.io/7bca1950-ffda-567f-b8db-638a50408943/",2).isEmpty();
        String habr="https://habrastorage.org/extt/c4/82/dc/c482dc74ef5dbc1b449c8b488355a3de.jpg";
        assert DashboardPolicy.newsImage(habr,0).equals(habr);
        assert DashboardPolicy.newsDescriptionImage("<p>Test<img src=\""+habr+"\" /></p>",0).equals(habr);
        assert DashboardPolicy.newsDescriptionImage("<img data-src=\""+habr+"\" />",0).isEmpty();
        assert DashboardPolicy.newsDescriptionImage("<img src='http://untrusted.invalid/track'><img src='"+habr+"'>",0).equals(habr);
        assert DashboardPolicy.newsDescriptionImage("<img src='"+habr+"'>",1).isEmpty();
        assert DashboardPolicy.newsImage("https://icdn.lenta.ru/images/2026/12/28/a.jpg",1).endsWith("a.jpg");
        assert DashboardPolicy.newsImage("https://icdn.lenta.ru/images/../a.jpg",1).isEmpty();
        assert DashboardPolicy.newsImage("https://habrastorage.org/a.jpg?tracking=foo",0).isEmpty();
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
        for(int style=0;style<10;style++)assert DashboardPolicy.clockStyle(style)==style;
        assert DashboardPolicy.clockStyle(10)==0 && DashboardPolicy.clockStyle(Integer.MAX_VALUE)==0;
        assert DashboardPolicy.nextClockStyle(0,0)==1;
        assert DashboardPolicy.nextClockStyle(1,1)==2;
        assert DashboardPolicy.nextClockStyle(2,1)==3 && DashboardPolicy.nextClockStyle(5,1)==6;
        assert DashboardPolicy.nextClockStyle(6,1)==7 && DashboardPolicy.nextClockStyle(7,1)==8 && DashboardPolicy.nextClockStyle(8,1)==9 && DashboardPolicy.nextClockStyle(9,1)==0;
        assert DashboardPolicy.nextClockStyle(0,-1)==9;
        assert DashboardPolicy.clockPosition(true,true,-1)==0 && DashboardPolicy.clockPosition(true,false,-1)==1;
        for(int p:DashboardPolicy.CLOCK_POSITIONS){
            if(p==2)continue;
            assert DashboardPolicy.clockPosition(true,DashboardPolicy.largeClock(p),p)==p;
            assert DashboardPolicy.clockPosition(false,DashboardPolicy.largeClock(p),p)==2;
        }
        java.util.Set<Integer> visited=new java.util.HashSet<>();int pos=0;
        for(int i=0;i<DashboardPolicy.CLOCK_POSITIONS.length;i++){assert visited.add(pos);pos=DashboardPolicy.nextClockPosition(pos!=2,DashboardPolicy.largeClock(pos),pos,1);}
        assert pos==0 && visited.size()==11;
        assert DashboardPolicy.largeClock(7);
        assert DashboardPolicy.clockPosition(true,false,7)==1;
        assert DashboardPolicy.clockPosition(true,true,8)==0;
        assert DashboardPolicy.clockPosition(true,false,8)==8;
        assert DashboardPolicy.clockPosition(true,true,9)==9;
        assert DashboardPolicy.clockPosition(true,true,10)==10;
        assert DashboardPolicy.nextClockPosition(true,false,1,1)==7;
        assert DashboardPolicy.nextClockPosition(true,true,7,1)==2;
        assert DashboardPolicy.nextClockPosition(false,false,2,-1)==7;
        assert DashboardPolicy.clockCaption(true,"Пятница","").equals("Пятница");
        assert DashboardPolicy.clockCaption(false,"Пятница","Иркутск -20°").equals("Иркутск -20°");
        assert DashboardPolicy.clockCaption(true,"Пятница","Иркутск -20°").equals("Пятница  ·  Иркутск -20°");
        assert DashboardPolicy.clockCaption(false,"Пятница","").isEmpty();
        assert DashboardPolicy.nextAlignment(1,1)==2 && DashboardPolicy.nextAlignment(0,-1)==2;
        assert DashboardPolicy.nextGlassStyle(2,1)==0 && DashboardPolicy.nextGlassStyle(0,-1)==2;
        assert DashboardPolicy.canWide("weather")&&DashboardPolicy.canWide("news")&&DashboardPolicy.canWide("media")&&!DashboardPolicy.canWide("notes");
        for(String id:DashboardPolicy.IDS)assert DashboardPolicy.canSize(id);
        assert !DashboardPolicy.canSize("unknown")&&DashboardPolicy.widgetSize(3)==0;
        assert DashboardPolicy.nextWidgetSize(0,1)==1&&DashboardPolicy.nextWidgetSize(1,1)==2&&DashboardPolicy.nextWidgetSize(2,1)==0;
        assert DashboardPolicy.nextWidgetSize(0,-1)==2&&DashboardPolicy.nextWidgetSize(2,-1)==1;
        assert DashboardPolicy.packedWidgetSize(2|(1<<2)|(3<<4),0)==2;
        assert DashboardPolicy.packedWidgetSize(2|(1<<2)|(3<<4),1)==1;
        assert DashboardPolicy.packedWidgetSize(2|(1<<2)|(3<<4),2)==0;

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
        // Preview commands move only enabled, separate cards; hidden slots
        // remain fixed. Overflow may be promoted without enabling anything else.
        String raw="notes,weather,rates,news,vpn,spotify,media";
        java.util.List<String> subset=java.util.Arrays.asList("notes","weather","rates","vpn","media");
        assert DashboardPolicy.active(raw,subset,true).toString().equals("[notes, rates, vpn, media]");
        assert DashboardPolicy.moveActive(raw,subset,true,"notes",1).equals("rates,weather,notes,news,vpn,spotify,media,calendar,youtube,lampa,vkvideo,rutube,worldclock");
        assert DashboardPolicy.moveActive(raw,subset,true,"weather",1)==null;
        assert DashboardPolicy.moveActive(raw,subset,true,"news",-1)==null;
        assert DashboardPolicy.moveActive(raw,subset,true,"notes",-1)==null;
        assert DashboardPolicy.moveActive(raw,subset,true,"media",1)==null;
        assert DashboardPolicy.moveActive(raw,subset,true,"notes",0)==null;
        String promoted=DashboardPolicy.moveActive(raw,all,false,"vpn",-1);
        assert DashboardPolicy.visible(promoted,all,false).contains("vpn");
        assert !DashboardPolicy.visible(promoted,all,false).contains("news");
        assert DashboardPolicy.previewVpnToggle(2)==0&&DashboardPolicy.previewVpnToggle(0)==2&&DashboardPolicy.previewVpnToggle(1)==2;
        assert !DashboardPolicy.previewWeatherToggle(true,false)&&!DashboardPolicy.previewWeatherToggle(false,true)
                &&!DashboardPolicy.previewWeatherToggle(true,true)&&DashboardPolicy.previewWeatherToggle(false,false);
        for(int mask=0;mask<(1<<all.size());mask++){
            java.util.List<String> enabled=new java.util.ArrayList<>();
            for(int i=0;i<all.size();i++)if((mask&(1<<i))!=0)enabled.add(all.get(i));
            for(boolean inline:new boolean[]{false,true}){
                java.util.List<String> before=DashboardPolicy.order(raw);
                java.util.List<String> active=DashboardPolicy.active(raw,enabled,inline);
                for(String id:all)for(int delta:new int[]{-1,1}){
                    String moved=DashboardPolicy.moveActive(raw,enabled,inline,id,delta);
                    int from=active.indexOf(id),to=from+delta;
                    if(from<0||to<0||to>=active.size()){assert moved==null;continue;}
                    java.util.List<String> after=DashboardPolicy.order(moved);
                    assert DashboardPolicy.active(moved,enabled,inline).indexOf(id)==to;
                    assert new java.util.HashSet<>(after).equals(new java.util.HashSet<>(before));
                    for(int i=0;i<before.size();i++)if(!active.contains(before.get(i)))
                        assert after.get(i).equals(before.get(i));
                }
            }
        }
        assert !DashboardPolicy.defaultEnabled("calendar");
        String[] leap=DashboardPolicy.calendarCells(java.time.LocalDate.of(2024,2,29)).split(",",-1);
        assert leap.length==42 && leap[3].equals("1") && leap[31].equals("29") && leap[32].isEmpty();
        String[] sunday=DashboardPolicy.calendarCells(java.time.LocalDate.of(2026,2,1)).split(",",-1);
        assert sunday[6].equals("1") && sunday[33].equals("28") && sunday[34].isEmpty();
        assert DashboardPolicy.calendarWeeks(java.time.LocalDate.of(2021,2,1))==4;
        assert DashboardPolicy.calendarWeeks(java.time.LocalDate.of(2024,2,29))==5;
        assert DashboardPolicy.calendarWeeks(java.time.LocalDate.of(2020,8,1))==6;
        java.util.List<String> services=java.util.Arrays.asList("youtube","lampa","vkvideo","rutube");
        for(String service:services)assert !DashboardPolicy.defaultEnabled(service)&&DashboardPolicy.canSize(service);
        assert DashboardPolicy.visible("",services,false).equals(services);
        assert DashboardGrid.resolve(services,"youtube=8,lampa=10,vkvideo=12,rutube=14").size()==4;
        System.out.println("Dashboard policy and independent widget checks passed");
    }
}
