package com.altvos;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

final class DashboardNewsDataTest {
    private static XmlPullParser parser()throws Exception{
        XmlPullParser p=XmlPullParserFactory.newInstance().newPullParser();
        if(p.getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL))p.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false);
        return p;
    }
    private static JSONArray parse(String xml,int source)throws Exception{
        XmlPullParser p=parser();p.setInput(new StringReader("<rss><channel>"+xml+"</channel></rss>"));
        return DashboardNewsData.parse(p,source).getJSONArray("items");
    }
    private static String item(String link,String body){
        return "<item><title>Test headline</title><link>"+link+"</link><pubDate>Mon, 28 Dec 2026 10:30:06 +0300</pubDate>"+body+"</item>";
    }
    public static void main(String[] args)throws Exception{
        String asset="https://leonardo.osnova.io/7bca1950-ffda-567f-b8db-638a50408943/";
        String resized=asset+"-/resize/400/";
        String dtf="https://dtf.ru/cinema/1234-test?from=rss";
        JSONArray descriptions=parse(item(dtf,"<description><![CDATA[<img src='"+asset+"-/resize/1300/'>]]></description>"),2);
        assert descriptions.length()==1&&descriptions.getJSONObject(0).getString("image").equals(resized);
        JSONArray direct=parse(item(dtf,"<description><p><img src='"+asset+"'/></p></description>"),2);
        assert direct.getJSONObject(0).getString("image").equals(resized);
        String vc="https://vc.ru/hr/1234-test?from=rss";
        JSONArray enclosure=parse(item(vc,"<description>No image.</description><enclosure url='"+asset+"' type='image/jpeg' length='1'/>"),3);
        assert enclosure.getJSONObject(0).getString("image").equals(resized);
        JSONArray fallback=parse(item(vc,"<enclosure url='https://untrusted.invalid/track.jpg' type='image/jpeg'/>"),3);
        assert fallback.length()==1&&!fallback.getJSONObject(0).has("image");
        String habr="https://habr.com/ru/news/1234/";
        JSONArray old=parse(item(habr,"<description>&lt;img src='https://habrastorage.org/a.jpg'/&gt;</description>"),0);
        assert old.getJSONObject(0).getString("image").equals("https://habrastorage.org/a.jpg");
        StringBuilder many=new StringBuilder(item("https://untrusted.invalid/hr/1234-test",""));
        for(int i=1;i<10;i++)many.append(item("https://vc.ru/hr/"+i+"-test",""));
        assert parse(many.toString(),3).length()==6;
        assert parse(item(vc,"")+item(vc,""),3).length()==1;
        try{parse(item(vc,""),2);throw new AssertionError("Wrong source accepted");}catch(java.io.IOException expected){}
        // Optional real feed inputs captured from the publishers without committing
        // their article text. Validate exact production parser against all four.
        for(int i=0;i<args.length;i++){
            XmlPullParser p=parser();byte[] raw=Files.readAllBytes(Path.of(args[i]));
            assert raw.length<=512*1024;
            p.setInput(new ByteArrayInputStream(raw),null);
            JSONObject out=DashboardNewsData.parse(p,i);JSONArray rows=out.getJSONArray("items");
            assert rows.length()>0&&rows.length()<=6;
            int images=0;
            for(int j=0;j<rows.length();j++)if(rows.getJSONObject(j).has("image"))images++;
            System.out.printf("%s: %d headlines, %d authentic preview URLs%n",DashboardPolicy.NEWS_SOURCES[i],rows.length(),images);
        }
        System.out.println("Dashboard news feed parser tests passed");
    }
}
