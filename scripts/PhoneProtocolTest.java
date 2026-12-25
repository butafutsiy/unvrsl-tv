package com.altvos;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import io.nayuki.qrcodegen.QrCode;

public final class PhoneProtocolTest {
    private static int n;
    private static void ok(boolean v){if(!v)throw new AssertionError("case "+n);n++;}
    private static void bad(String s,int code)throws Exception {
        try{request(s);throw new AssertionError("accepted malformed");}
        catch(PhoneProtocol.BadRequest e){ok(e.code==code);}
    }
    private static PhoneProtocol.Request request(String s)throws Exception {
        return PhoneProtocol.read(new ByteArrayInputStream(s.getBytes(StandardCharsets.US_ASCII)),System.nanoTime()+1_000_000_000L);
    }
    public static void main(String[] args)throws Exception {
        String a="192.168.10.2:40000";
        String post="POST /api/pair HTTP/1.1\r\nHost: "+a+"\r\nOrigin: http://"+a+"\r\nContent-Length: 0\r\n";
        PhoneProtocol.Session p=new PhoneProtocol.Session(0);
        ok(p.pairingToken.length()==32&&!p.pairingToken.equals(PhoneProtocol.token()));
        ok(!p.approve(1));ok(!p.auth("192.168.10.3",p.pairingToken,1));
        ok("denied".equals(p.pair("192.168.10.3","bad",1)));
        ok("pending".equals(p.pair("192.168.10.3",p.pairingToken,1)));
        ok(p.pending());ok("denied".equals(p.pair("192.168.10.4",p.pairingToken,2)));
        ok(p.approve(2));String session=p.pair("192.168.10.3",p.pairingToken,3);
        ok(session.length()==32&&!session.equals(p.pairingToken));ok(p.paired());
        ok("denied".equals(p.pair("192.168.10.3",p.pairingToken,4)));
        ok(!p.auth("192.168.10.4",session,4));ok(!p.auth("192.168.10.3",p.pairingToken,4));
        ok(p.auth("192.168.10.3",session,4));p.revoke();ok(!p.auth("192.168.10.3",session,5));
        PhoneProtocol.Session expired=new PhoneProtocol.Session(0);
        ok(expired.expired(PhoneProtocol.PAIR_MS));ok("denied".equals(expired.pair("x",expired.pairingToken,PhoneProtocol.PAIR_MS)));
        PhoneProtocol.Session idle=new PhoneProtocol.Session(0);idle.pair("x",idle.pairingToken,1);idle.approve(2);
        String t=idle.pair("x",idle.pairingToken,3);
        ok(!idle.auth("x",t,3+PhoneProtocol.IDLE_MS));
        PhoneProtocol.Session max=new PhoneProtocol.Session(0);max.pair("x",max.pairingToken,1);max.approve(2);String m=max.pair("x",max.pairingToken,3);
        for(int i=1;i<20;i++)ok(max.auth("x",m,3+i*60000));
        ok(!max.auth("x",m,3+PhoneProtocol.SESSION_MS));
        PhoneProtocol.Session rate=new PhoneProtocol.Session(0);
        for(int i=0;i<12;i++)ok(rate.rate(1));ok(!rate.rate(1));ok(rate.rate(1001));
        InetAddress local=InetAddress.getByName("192.168.10.2");
        ok(PhoneProtocol.sameSubnet(local,InetAddress.getByName("192.168.10.3"),24));
        ok(!PhoneProtocol.sameSubnet(local,InetAddress.getByName("192.168.11.3"),24));
        ok(!PhoneProtocol.sameSubnet(local,InetAddress.getByName("192.168.10.255"),24));
        ok(!PhoneProtocol.sameSubnet(local,InetAddress.getByName("192.168.10.0"),24));
        ok(!PhoneProtocol.sameSubnet(local,local,24));
        ok(!PhoneProtocol.privateIpv4(InetAddress.getByName("127.0.0.1")));
        ok(!PhoneProtocol.privateIpv4(InetAddress.getByName("8.8.8.8")));
        ok(!PhoneProtocol.privateIpv4(InetAddress.getByName("fd00::1")));
        PhoneProtocol.Request good=request(post+"Authorization: Bearer "+m+"\r\n\r\n");good.verify(a);ok(m.equals(good.bearer()));
        try{good.verify("evil.local");throw new AssertionError();}catch(PhoneProtocol.BadRequest e){ok(e.code==403);}
        try{request(post.replace("http://"+a,"https://evil.local")+"\r\n").verify(a);throw new AssertionError();}catch(PhoneProtocol.BadRequest e){ok(e.code==403);}
        try{request(post+"Sec-Fetch-Site: cross-site\r\n\r\n").verify(a);throw new AssertionError();}catch(PhoneProtocol.BadRequest e){ok(e.code==403);}
        bad(post+"Host: "+a+"\r\n\r\n",400);bad(post+"Transfer-Encoding: chunked\r\n\r\n",400);
        bad(post.replace("Content-Length: 0","Content-Length: -1")+"\r\n",400);
        bad(post.replace("Content-Length: 0","Content-Length: 99999999")+"\r\n",413);
        bad(post.replace("Content-Length: 0\r\n","")+"\r\n",411);
        bad(post.replace("/api/pair","/../file")+"\r\n",400);
        bad(post.replace("/api/pair","http://evil.local/")+"\r\n",400);
        bad(post.replace("/api/pair","/api/pair?token=bad")+"\r\n",400);
        bad(post+"Expect: 100-continue\r\n\r\n",400);
        ok(new String(PhoneProtocol.body(new ByteArrayInputStream(new byte[]{1,2}),2,2,System.nanoTime()+1_000_000_000L),"ISO-8859-1").length()==2);
        try{PhoneProtocol.body(new ByteArrayInputStream(new byte[0]),3,2,Long.MAX_VALUE);throw new AssertionError();}catch(PhoneProtocol.BadRequest e){ok(e.code==413);}
        try{PhoneProtocol.body(new ByteArrayInputStream(new byte[0]),1,2,Long.MAX_VALUE);throw new AssertionError();}catch(EOFException e){ok(true);}
        QrCode qr=QrCode.encodeText("http://"+a+"/#p="+t,QrCode.Ecc.MEDIUM);
        ok(qr.size>=29 && qr.getModule(0,0) && qr.getModule(6,6));
        System.out.println("Phone protocol, token, QR and input checks: "+n+" PASS");
    }
}
