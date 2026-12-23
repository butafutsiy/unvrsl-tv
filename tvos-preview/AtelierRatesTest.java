package com.unvrsl.tv.tvos;
import java.io.*;
import java.nio.charset.StandardCharsets;
class AtelierRatesTest {
    static ByteArrayInputStream stream(String s){return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));}
    public static void main(String[] args) throws Exception {
        StringBuilder xml=new StringBuilder("<ValCurs Date='01.01.2026'>");
        for(String c:AtelierRates.CODES)xml.append("<Valute><CharCode>").append(c).append("</CharCode><Nominal>10</Nominal><Value>123,45</Value></Valute>");
        xml.append("</ValCurs>");
        AtelierRates.Snapshot r=AtelierRates.parse(stream(xml.toString()));
        if(!"01.01.2026".equals(r.date)||Math.abs(r.values.get("CNY")-12.345)>1e-10)throw new AssertionError("nominal");
        try{AtelierRates.parse(stream(xml.toString().replace("USD","BAD")));throw new AssertionError("accepted incomplete");}catch(IOException expected){}
        System.out.println("PASS: official date / comma decimal / nominal / refuse partial response");
    }
}
