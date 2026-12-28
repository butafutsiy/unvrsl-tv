package com.altvos;

import java.io.IOException;
import java.util.HashSet;
import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

/** RSS metadata only. The caller supplies a byte-bounded, declaration-free parser.
 * Images remain optional: one publisher-owned preview URL, never article HTML. */
final class DashboardNewsData {
    private static String descriptionImage(XmlPullParser p,int feed)throws Exception{
        String direct="";
        StringBuilder text=new StringBuilder();
        int depth=p.getDepth();
        for(int event=p.next();event!=XmlPullParser.END_DOCUMENT;event=p.next()){
            if(event==XmlPullParser.END_TAG&&p.getDepth()==depth)break;
            if(event==XmlPullParser.TEXT){
                String part=p.getText();
                if(part!=null&&text.length()+part.length()<=512*1024)text.append(part);
            }else if(event==XmlPullParser.START_TAG&&direct.isEmpty()&&"img".equalsIgnoreCase(p.getName())){
                direct=DashboardPolicy.newsImage(p.getAttributeValue(null,"src"),feed);
            }
        }
        // Real RSS feeds place HTML markup as escaped text or CDATA. Some
        // readers carry actual nested XHTML; neither can break headline parsing.
        return direct.isEmpty()?DashboardPolicy.newsDescriptionImage(text.toString(),feed):direct;
    }
    static JSONObject parse(XmlPullParser p,int feed)throws Exception{
        if(feed<0||feed>=DashboardPolicy.NEWS_FEEDS.length)throw new IOException("Unknown news provider");
        JSONArray items=new JSONArray();JSONObject item=null;
        HashSet<String> seen=new HashSet<>();
        for(int event=p.getEventType();event!=XmlPullParser.END_DOCUMENT&&items.length()<6;event=p.next()){
            if(event==XmlPullParser.START_TAG){
                String tag=p.getName();
                if("item".equals(tag))item=new JSONObject();
                else if(item!=null&&("title".equals(tag)||"link".equals(tag)||"pubDate".equals(tag)))
                    item.put(tag,DashboardPolicy.limit(p.nextText().trim(),tag.equals("link")?700:160));
                else if(item!=null&&"description".equals(tag)){
                    String img=descriptionImage(p,feed);
                    if(!img.isEmpty()&&!item.has("image"))item.put("image",img);
                }else if(item!=null&&("enclosure".equals(tag)||"thumbnail".equals(tag)||"content".equals(tag))){
                    String type=p.getAttributeValue(null,"type"),url=p.getAttributeValue(null,"url");
                    if(type==null||type.startsWith("image/")){
                        String img=DashboardPolicy.newsImage(url,feed);
                        if(!img.isEmpty()&&!item.has("image"))item.put("image",img);
                    }
                }
            }
            if(event==XmlPullParser.END_TAG&&"item".equals(p.getName())&&item!=null){
                String link=item.optString("link");
                if(!item.optString("title").isEmpty()&&DashboardPolicy.allowedNewsLink(link,feed)&&seen.add(link))items.put(item);
                item=null;
            }
        }
        if(items.length()==0)throw new IOException("No headlines");
        return new JSONObject().put("items",items).put("source",DashboardPolicy.NEWS_SOURCES[feed]+" · RSS");
    }
}
