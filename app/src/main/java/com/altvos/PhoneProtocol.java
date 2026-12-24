package com.altvos;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

/** In-memory, single-peer LAN protocol. No Android privileges, no persistent tokens. */
final class PhoneProtocol {
    static final int MAX_IMAGE = 8 * 1024 * 1024, MAX_TEXT = 8192;
    static final long PAIR_MS = 120000, SESSION_MS = 20 * 60000, IDLE_MS = 3 * 60000;
    static final String PENDING = "pending", DENIED = "denied";
    private static final SecureRandom RANDOM = new SecureRandom();

    static String token() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
    static boolean same(String a, String b) {
        return a != null && b != null && MessageDigest.isEqual(a.getBytes(StandardCharsets.US_ASCII),
                b.getBytes(StandardCharsets.US_ASCII));
    }
    static boolean privateIpv4(InetAddress addr) {
        if (!(addr instanceof Inet4Address)) return false;
        byte[] b = addr.getAddress();
        int a = b[0]&255, second = b[1]&255;
        return a==10 || a==172 && second>=16 && second<=31 || a==192 && second==168;
    }
    static boolean sameSubnet(InetAddress a, InetAddress b, int prefix) {
        if (!privateIpv4(a) || !privateIpv4(b) || prefix < 8 || prefix > 30 || a.equals(b)) return false;
        byte[] x=a.getAddress(), y=b.getAddress();
        for (int i=0; i<prefix; i++) {
            int mask=128 >>> (i%8);
            if ((x[i/8]&mask)!=(y[i/8]&mask)) return false;
        }
        // Exclude subnet and broadcast addresses.
        boolean zero=true, one=true;
        for (int i=prefix; i<32; i++) {
            boolean bit=(y[i/8]&(128 >>> (i%8)))!=0;
            zero &= !bit; one &= bit;
        }
        return !zero && !one;
    }
    static final class Session {
        final String pairingToken = token();
        final long started;
        private String peer, sessionToken;
        private boolean approved, closed;
        private long accepted, last;
        private long window; private int requests;
        Session(long now) { started=now; }
        synchronized boolean expired(long now) {
            return closed || (sessionToken==null ? now-started >= PAIR_MS
                    : now-accepted >= SESSION_MS || now-last >= IDLE_MS);
        }
        synchronized boolean pending() { return peer!=null && !approved && !closed; }
        synchronized boolean paired() { return sessionToken!=null && !closed; }
        synchronized boolean approve(long now) {
            if (expired(now) || !pending()) return false;
            approved = true; return true;
        }
        synchronized String pair(String who,String secret,long now) {
            if (expired(now) || sessionToken!=null || !same(pairingToken,secret)) return DENIED;
            if (peer==null) peer=who;
            if (!same(peer,who)) return DENIED;
            if (!approved) return PENDING;
            sessionToken=token(); accepted=last=now;
            return sessionToken;
        }
        synchronized boolean auth(String who,String auth,long now) {
            if (expired(now) || sessionToken==null || !same(peer,who) || !same(sessionToken,auth)) return false;
            last=now; return true;
        }
        synchronized boolean rate(long now) {
            if (now-window>=1000) { window=now; requests=0; }
            return ++requests<=12;
        }
        synchronized void revoke() { closed=true; sessionToken=null; peer=null; }
    }

    static final class BadRequest extends IOException {
        final int code;
        BadRequest(int code) { super("HTTP "+code); this.code=code; }
    }
    static final class Request {
        final String method,path;
        final Map<String,String> headers;
        final int length;
        Request(String method,String path,Map<String,String> headers,int length) {
            this.method=method; this.path=path; this.headers=headers; this.length=length;
        }
        String header(String name) { return headers.get(name); }
        String bearer() {
            String h=header("authorization");
            return h!=null && h.startsWith("Bearer ") && h.length()==39 ? h.substring(7) : null;
        }
        void verify(String authority) throws BadRequest {
            if (!authority.equals(header("host"))) throw new BadRequest(403);
            if ("POST".equals(method)) {
                if (!("http://"+authority).equals(header("origin"))) throw new BadRequest(403);
                String site=header("sec-fetch-site");
                if (site!=null && !"same-origin".equals(site)) throw new BadRequest(403);
            } else if (length!=0) throw new BadRequest(400);
        }
    }
    static Request read(InputStream in,long deadlineNanos) throws IOException {
        String line=line(in,2048,deadlineNanos);
        String[] parts=line.split(" ",-1);
        if (parts.length!=3 || !("HTTP/1.1".equals(parts[2]) || "HTTP/1.0".equals(parts[2]))
                || !("GET".equals(parts[0]) || "POST".equals(parts[0]))
                || !parts[1].matches("/[a-zA-Z0-9/_.-]{0,80}") || parts[1].contains(".."))
            throw new BadRequest(400);
        Map<String,String> headers=new HashMap<>();
        int total=0;
        for (int i=0;i<48;i++) {
            line=line(in,4096,deadlineNanos);
            total+=line.length()+2;
            if (total>16384) throw new BadRequest(431);
            if (line.isEmpty()) {
                if (headers.containsKey("transfer-encoding") || headers.containsKey("expect"))
                    throw new BadRequest(400);
                int length=0;
                String raw=headers.get("content-length");
                if (raw!=null) {
                    if (!raw.matches("[0-9]{1,9}")) throw new BadRequest(400);
                    length=Integer.parseInt(raw);
                } else if ("POST".equals(parts[0])) throw new BadRequest(411);
                if (length>MAX_IMAGE) throw new BadRequest(413);
                return new Request(parts[0],parts[1],headers,length);
            }
            int split=line.indexOf(':');
            if (split<=0) throw new BadRequest(400);
            String key=line.substring(0,split).toLowerCase(Locale.ROOT);
            if (!key.matches("[a-z0-9-]+") || headers.put(key,line.substring(split+1).trim())!=null)
                throw new BadRequest(400);
        }
        throw new BadRequest(431);
    }
    private static String line(InputStream in,int max,long deadline) throws IOException {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        while (bytes.size()<max) {
            if (System.nanoTime()>deadline) throw new BadRequest(408);
            int b=in.read();
            if (b<0) throw new EOFException();
            if (b==13) {
                if (in.read()!=10) throw new BadRequest(400);
                return bytes.toString("US-ASCII");
            }
            if (b<32 || b>126) throw new BadRequest(400);
            bytes.write(b);
        }
        throw new BadRequest(431);
    }
    static byte[] body(InputStream in,int length,int limit,long deadlineNanos) throws IOException {
        if (length<0 || length>limit) throw new BadRequest(413);
        byte[] out=new byte[length];
        int offset=0;
        while (offset<length) {
            if (System.nanoTime()>deadlineNanos) throw new BadRequest(408);
            int n=in.read(out,offset,Math.min(length-offset,16384));
            if (n<0) throw new EOFException();
            offset+=n;
        }
        return out;
    }
}
