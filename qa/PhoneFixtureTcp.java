package qa;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

/**
 * Test-only unprivileged Android app_process client. Android toybox nc accepts
 * -s but its client connect path may ignore it. This fixture explicitly binds
 * an assigned test-only IPv4 address and verifies the actual socket source.
 * HTTP bytes (including temporary auth) are exclusively stdin/stdout.
 */
public final class PhoneFixtureTcp {
    private static final int MAX_REQUEST=8*1024*1024+64*1024;
    private static final int MAX_RESPONSE=1024*1024;
    private static InetAddress privateAddress(String text) throws IOException {
        String[] parts=text.split("\\.",-1);
        if(parts.length!=4)throw new IOException();
        byte[] address=new byte[4];
        int[] values=new int[4];
        for(int i=0;i<4;i++){
            if(!parts[i].matches("[0-9]{1,3}"))throw new IOException();
            values[i]=Integer.parseInt(parts[i]);if(values[i]>255)throw new IOException();
            address[i]=(byte)values[i];
        }
        if(!(values[0]==10 || values[0]==172 && values[1]>=16 && values[1]<=31
                || values[0]==192 && values[1]==168))throw new IOException();
        return InetAddress.getByAddress(address);
    }
    private static void marker(String value) {
        try {
            // System.out/err can be redirected to logcat in Android RuntimeInit.
            // Raw file descriptors preserve binary data and prevent token logging.
            FileOutputStream err=new FileOutputStream(FileDescriptor.err);
            err.write((value+"\n").getBytes(StandardCharsets.US_ASCII));err.flush();
        }catch(IOException ignored){}
    }
    public static void main(String[] args) {
        String stage="ARGS";
        try {
            if(args.length!=4)throw new IOException();
            InetAddress source=privateAddress(args[0]),target=privateAddress(args[1]);
            int port=Integer.parseInt(args[2]),length=Integer.parseInt(args[3]);
            if(port<1||port>65535||length<1||length>MAX_REQUEST)throw new IOException();
            try(Socket socket=new Socket()) {
                stage="BIND";
                socket.bind(new InetSocketAddress(source,0));
                if(!source.equals(socket.getLocalAddress()))throw new IOException();
                stage="CONNECT";
                socket.connect(new InetSocketAddress(target,port),5000);
                if(!source.equals(socket.getLocalAddress())||!target.equals(socket.getInetAddress()))throw new IOException();
                socket.setSoTimeout(25000);
                marker("BOUND_SOURCE_VERIFIED");
                stage="REQUEST";
                FileInputStream in=new FileInputStream(FileDescriptor.in);
                FileOutputStream out=new FileOutputStream(FileDescriptor.out);
                byte[] buffer=new byte[16384];
                OutputStream wire=socket.getOutputStream();
                int remaining=length;
                // Exact input length; adb does not have to deliver EOF.
                while(remaining>0){
                    int n=in.read(buffer,0,Math.min(buffer.length,remaining));
                    if(n<0)throw new EOFException();
                    wire.write(buffer,0,n);remaining-=n;
                }
                wire.flush();socket.shutdownOutput();
                stage="RESPONSE";
                InputStream reply=socket.getInputStream();
                int n,total=0;
                while((n=reply.read(buffer))>=0){
                    if((total+=n)>MAX_RESPONSE)throw new IOException();
                    out.write(buffer,0,n);
                }
                out.flush();
            }
        } catch(Exception error) {
            // Phase only, never raw exception text (could contain private IP).
            marker("FIXTURE_FAILURE_"+stage);
            System.exit(2);
        }
    }
}
