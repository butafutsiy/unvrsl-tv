package com.unvrsl.tv.tvos;

import java.io.*;
import java.net.*;
import java.util.*;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

/** Daily official rate per ONE unit, not per nominal. Returns only a complete fresh response. */
final class AtelierRates {
    static final String[] CODES={"USD","EUR","CNY"};
    static final class Snapshot {
        String date=""; final Map<String,Double> values=new HashMap<>();
        boolean complete(){return date.matches("[0-9]{2}[.][0-9]{2}[.][0-9]{4}")&&values.size()==CODES.length;}
    }
    static Snapshot fetch() throws Exception {
        HttpURLConnection c=(HttpURLConnection)new URL("https://www.cbr.ru/scripts/XML_daily.asp").openConnection();
        c.setConnectTimeout(5000);c.setReadTimeout(6500);c.setInstanceFollowRedirects(false);
        try{if(c.getResponseCode()!=200)throw new IOException("HTTP "+c.getResponseCode());
            try(InputStream f=c.getInputStream()){return parse(f);}}finally{c.disconnect();}
    }
    static Snapshot parse(InputStream input) throws Exception {
        SAXParserFactory factory=SAXParserFactory.newInstance();factory.setNamespaceAware(false);
        XMLReader reader=factory.newSAXParser().getXMLReader();
        reader.setFeature("http://xml.org/sax/features/external-general-entities",false);
        reader.setFeature("http://xml.org/sax/features/external-parameter-entities",false);
        reader.setEntityResolver((pub,sys)->new InputSource(new StringReader("")));
        final Snapshot result=new Snapshot();
        reader.setContentHandler(new DefaultHandler(){
            final StringBuilder text=new StringBuilder();String code="",value="";int nominal=0;
            public void startElement(String uri,String local,String name,Attributes a){text.setLength(0);if(name.equals("ValCurs"))result.date=a.getValue("Date");if(name.equals("Valute")){code="";value="";nominal=0;}}
            public void characters(char[] ch,int start,int len){if(text.length()<2048)text.append(ch,start,Math.min(len,2048-text.length()));}
            public void endElement(String uri,String local,String name){String t=text.toString().trim();try{
                if(name.equals("CharCode"))code=t;if(name.equals("Nominal"))nominal=Integer.parseInt(t);if(name.equals("Value"))value=t;
                if(name.equals("Valute")&&nominal>0&&Arrays.asList(CODES).contains(code)){double d=Double.parseDouble(value.replace(',','.'))/nominal;if(d>0&&!Double.isInfinite(d)&&!Double.isNaN(d))result.values.put(code,d);}
            }catch(NumberFormatException ignored){}}
        });
        reader.parse(new InputSource(input));if(result.date==null||!result.complete())throw new IOException("Incomplete official rates");return result;
    }
}
