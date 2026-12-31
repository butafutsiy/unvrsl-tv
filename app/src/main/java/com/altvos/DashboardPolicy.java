package com.altvos;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.net.URI;

/** Pure local dashboard policy, no network/Android dependencies. */
final class DashboardPolicy {
    static final int MAX_VISIBLE = 4;
    static final List<String> IDS = Arrays.asList("notes", "weather", "rates", "news", "vpn", "spotify", "media", "calendar", "youtube","lampa","vkvideo","rutube","worldclock");
    static boolean defaultEnabled(String id) { return !Arrays.asList("vpn", "spotify", "media", "calendar", "youtube","lampa","vkvideo","rutube","worldclock").contains(id); }
    static int calendarWeeks(java.time.LocalDate date) {
        return (date.withDayOfMonth(1).getDayOfWeek().getValue()-1+date.lengthOfMonth()+6)/7;
    }
    /** Monday-first, 42 fixed cells. Local device date only; no events access. */
    static String calendarCells(java.time.LocalDate date) {
        java.time.LocalDate first=date.withDayOfMonth(1);
        int start=first.getDayOfWeek().getValue()-1;
        List<String> cells=new ArrayList<>(42);
        for(int i=0;i<42;i++){
            int day=i-start+1;
            cells.add(day<1||day>date.lengthOfMonth()?"":Integer.toString(day));
        }
        return String.join(",",cells);
    }
    static String calendarWeek(java.time.LocalDate date) {
        java.time.LocalDate monday=date.minusDays(date.getDayOfWeek().getValue()-1);
        List<String> cells=new ArrayList<>(7);
        for(int i=0;i<7;i++)cells.add(Integer.toString(monday.plusDays(i).getDayOfMonth()));
        return String.join(",",cells);
    }
    static int vpnPlacement(int raw) { return raw>=0 && raw<=2 ? raw : 0; }
    static int nextVpnPlacement(int raw,int direction) { return Math.floorMod(vpnPlacement(raw)+(direction<0?-1:1),3); }
    // All enabled separate-card slots, including the overflow beyond Home's
    // four-card limit. Hidden and inline-weather entries keep their raw slots.
    static List<String> active(String raw,List<String> enabled,boolean inlineWeather) {
        List<String> out=new ArrayList<>();
        for(String id:order(raw)) if(showCard(id,enabled.contains(id),inlineWeather)) out.add(id);
        return out;
    }
    static List<String> visible(String raw,List<String> enabled,boolean inlineWeather) {
        List<String> cards=active(raw,enabled,inlineWeather);
        return new ArrayList<>(cards.subList(0,Math.min(MAX_VISIBLE,cards.size())));
    }
    /** Swap only adjacent active cards in catalogue order. A null result
     * denotes an invalid/blocked move; hidden slots are never shifted. */
    static String moveActive(String raw,List<String> enabled,boolean inlineWeather,String id,int direction) {
        if(direction!=-1&&direction!=1)return null;
        List<String> out=order(raw);
        List<String> cards=active(raw,enabled,inlineWeather);
        int from=cards.indexOf(id);
        int to=from+direction;
        if(from<0||to<0||to>=cards.size())return null;
        java.util.Collections.swap(out,out.indexOf(id),out.indexOf(cards.get(to)));
        return String.join(",",out);
    }
    static int previewVpnToggle(int raw){return vpnPlacement(raw)==2?0:2;}
    static boolean previewWeatherToggle(boolean inline,boolean separate){return !inline&&!separate;}

    static List<String> order(String raw) {
        List<String> out = new ArrayList<>();
        if (raw != null) for (String id : raw.split(",")) if (IDS.contains(id) && !out.contains(id)) out.add(id);
        for (String id : IDS) if (!out.contains(id)) out.add(id);
        return out;
    }
    static String move(String raw, String id, int direction) {
        List<String> out = order(raw);
        int from = out.indexOf(id), to = from + Integer.signum(direction);
        if (from >= 0 && to >= 0 && to < out.size()) java.util.Collections.swap(out, from, to);
        return String.join(",", out);
    }
    static String limit(String value, int length) {
        if (value == null) return "";
        value = value.replace("\u0000", "");
        int count = value.codePointCount(0, value.length());
        return count > length ? value.substring(0, value.offsetByCodePoints(0, length)) : value;
    }
    static int widgetInkMode(int raw){return raw>=0&&raw<=2?raw:0;}
    static int nextWidgetInkMode(int raw,int direction){return Math.floorMod(widgetInkMode(raw)+(direction<0?-1:1),3);}
    static int clockPosition(boolean shown,boolean center){return !shown?2:center?0:1;}
    static int nextClockPosition(boolean shown,boolean center,int direction){return Math.floorMod(clockPosition(shown,center)+(direction<0?-1:1),3);}
    // Independent positional presets; retain the old clock/center flags so
    // updates from code26 reopen exactly where the user left the clock.
    static final int[] CLOCK_POSITIONS={0,6,3,9,4,10,5,8,1,7,2};
    static boolean largeClock(int position){return position==0||position==3||position==4||position==6||position==7||position==9||position==10;}
    static int clockPosition(boolean shown,boolean center,int raw){
        if(!shown)return 2;
        if(raw>=0&&raw<=10&&raw!=2&&largeClock(raw)==center)return raw;
        return clockPosition(shown,center);
    }
    static int nextClockPosition(boolean shown,boolean center,int raw,int direction){
        int current=clockPosition(shown,center,raw),index=0;
        for(int i=0;i<CLOCK_POSITIONS.length;i++)if(CLOCK_POSITIONS[i]==current)index=i;
        return CLOCK_POSITIONS[Math.floorMod(index+(direction<0?-1:1),CLOCK_POSITIONS.length)];
    }
    static int alignment(int raw){return raw>=0&&raw<3?raw:1;}
    static int nextAlignment(int raw,int direction){return Math.floorMod(alignment(raw)+(direction<0?-1:1),3);}
    static int glassStyle(int raw){return raw>=0&&raw<3?raw:0;}
    static int nextGlassStyle(int raw,int direction){return Math.floorMod(glassStyle(raw)+(direction<0?-1:1),3);}
    static boolean canWide(String id){return "weather".equals(id)||"news".equals(id)||"media".equals(id);}
    // Legacy wide_ booleans were only offered for weather/news/media.
    // New preferences are typed, with all widgets allowed and no migration write.
    static boolean canSize(String id){return IDS.contains(id);}
    static int widgetSize(int raw){return raw>=0&&raw<=2?raw:0;}
    static int nextWidgetSize(int raw,int direction){return Math.floorMod(widgetSize(raw)+(direction<0?-1:1),3);}
    static String widgetSizeLabel(int raw){return widgetSize(raw)==2?"Компактный":widgetSize(raw)==1?"Широкий":"Обычный";}
    static float widgetSizeWeight(int raw){return widgetSize(raw)==2?.75f:widgetSize(raw)==1?1.5f:1f;}
    static int packedWidgetSize(int code,int index){return index>=0&&index<4?widgetSize((code>>(2*index))&3):0;}

    static int clockSize(int raw){return Math.max(0,Math.min(4,raw));}
    static int nextClockSize(int raw,int direction){return clockSize(clockSize(raw)+(direction<0?-1:1));}
    static int clockStyle(int raw){return raw>=0&&raw<10?raw:0;}
    static int nextClockStyle(int raw,int direction){return Math.floorMod(clockStyle(raw)+(direction<0?-1:1),10);}
    /** Join only visible clock metadata without empty separators or duplicate spaces. */
    static String clockCaption(boolean dateEnabled,String date,String weather){
        String visibleDate=dateEnabled&&date!=null?date:"";
        String visibleWeather=weather==null?"":weather;
        if(visibleDate.isEmpty())return visibleWeather;
        return visibleWeather.isEmpty()?visibleDate:visibleDate+"  ·  "+visibleWeather;
    }
    static boolean inlineWeather(boolean clockEnabled,boolean centered,boolean inlineEnabled) {
        return clockEnabled && centered && inlineEnabled;
    }
    static boolean showCard(String id,boolean enabled,boolean inlineWeather) {
        return enabled && !(inlineWeather && "weather".equals(id));
    }
    static String weatherCaption(String city,Integer temperature,String status) {
        String place=limit(city,24).trim();
        if(place.isEmpty())place="Погода";
        if(temperature==null)return place+" · "+(status==null||status.isEmpty()?"нет данных":limit(status,16));
        String out=place+" "+temperature+"°";
        if(status!=null&&!status.isEmpty())out+=" · "+limit(status,16);
        return out;
    }
    static boolean stale(long now, long received, long maxAge) {
        return received <= 0 || received > now + 60_000 || now - received > maxAge;
    }
    static String number(double value, int digits) {
        if (!Double.isFinite(value) || value < 0) return "—";
        return String.format(Locale.ROOT, "%,." + digits + "f", value).replace(',', ' ').replace('.', ',');
    }
    static final String[] NEWS_FEEDS = {
        "https://habr.com/ru/rss/news/?fl=ru", "https://lenta.ru/rss/news",
        "https://dtf.ru/rss", "https://vc.ru/rss"
    };
    static final String[] NEWS_SOURCES = {"Хабр", "Лента.ру", "DTF", "vc.ru"};
    static int newsSource(int raw) { return raw>=0&&raw<NEWS_FEEDS.length?raw:0; }
    static int nextNewsSource(int raw,int direction) {
        return Math.floorMod(newsSource(raw)+(direction<0?-1:1),NEWS_FEEDS.length);
    }
    private static URI secureNewsUri(String raw) {
        if(raw==null||raw.length()>1024)return null;
        try {
            URI uri=URI.create(raw);
            String path=uri.getPath();
            if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null
                    ||(uri.getPort()!=-1&&uri.getPort()!=443)||path==null||path.isEmpty()
                    ||path.indexOf('\\')>=0||path.indexOf('\0')>=0||!path.equals(uri.normalize().getPath()))return null;
            // URI.normalize cannot remove percent-encoded traversal segments.
            for(String segment:path.split("/",-1)) if(".".equals(segment)||"..".equals(segment))return null;
            return uri;
        }catch(RuntimeException malformed){return null;}
    }
    static boolean allowedNewsLink(String raw) {return allowedNewsLink(raw,0);}
    static boolean allowedNewsLink(String raw,int source) {
        URI uri=secureNewsUri(raw);
        if(uri==null)return false;
        String host=uri.getHost(),path=uri.getPath();
        switch(source) {
            case 0:return "habr.com".equalsIgnoreCase(host)&&path.startsWith("/ru/");
            case 1:return "lenta.ru".equalsIgnoreCase(host)&&path.startsWith("/news/");
            case 2:case 3:return (source==2?"dtf.ru":"vc.ru").equalsIgnoreCase(host)
                &&path.matches("/(?:[A-Za-z0-9_-]+/){1,3}[0-9]+(?:-[^/]+)?/?");
            default:return false;
        }
    }
    /** Only image origins actually used by each publisher's public RSS feed.
     * Never follow arbitrary author URLs, third-party tracking hosts or redirects.
     * The Osnova feed identifies a publisher CDN asset; request its small variant. */
    static String newsImage(String raw,int source) {
        URI uri=secureNewsUri(raw);
        if(uri==null||uri.getRawQuery()!=null||uri.getRawFragment()!=null)return "";
        String host=uri.getHost(),path=uri.getPath();
        if(source==0&&"habrastorage.org".equalsIgnoreCase(host)&&!"/".equals(path))return uri.toASCIIString();
        if(source==1&&"icdn.lenta.ru".equalsIgnoreCase(host)&&path.startsWith("/images/"))return uri.toASCIIString();
        if((source==2||source==3)&&"leonardo.osnova.io".equalsIgnoreCase(host)
                &&path.matches("/[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}(?:/-/resize/[0-9]{1,4})?/?")) {
            return "https://leonardo.osnova.io/"+path.split("/")[1]+"/-/resize/400/";
        }
        return "";
    }
    private static final java.util.regex.Pattern NEWS_IMG=java.util.regex.Pattern.compile(
        "(?is)<img\\b[^>]{0,8192}?\\s+src\\s*=\\s*([\"'])([^<>]{1,1024}?)\\1");
    static String newsDescriptionImage(String html,int source) {
        if(html==null||html.length()>512*1024)return "";
        java.util.regex.Matcher m=NEWS_IMG.matcher(html);
        for(int i=0;i<8&&m.find();i++){
            String image=newsImage(m.group(2).replace("&amp;","&").trim(),source);
            if(!image.isEmpty())return image;
        }
        return "";
    }
    static int weatherMark(String condition) {
        switch (condition) {
            case "Ясно": return 1;
            case "Малооблачно":
            case "Облачно": return 2;
            case "Туман": return 3;
            case "Морось":
            case "Дождь":
            case "Гроза": return 4;
            case "Снег": return 5;
            default: return 0;
        }
    }

    static String weather(int code) {
        if (code == 0) return "Ясно";
        if (code == 1 || code == 2) return "Малооблачно";
        if (code == 3) return "Облачно";
        if (code == 45 || code == 48) return "Туман";
        if (code >= 51 && code <= 57) return "Морось";
        if (code >= 61 && code <= 67 || code >= 80 && code <= 82) return "Дождь";
        if (code >= 71 && code <= 77 || code == 85 || code == 86) return "Снег";
        if (code == 95 || code == 96 || code == 99) return "Гроза";
        return "Без описания";
    }
}
