package com.gathin.tvhome;
import android.content.Context;
import android.graphics.Typeface;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** A single local, user-imported font. Never downloads fonts or accepts arbitrary filesystem paths. */
final class LocalClockFont {
    private static Typeface cached,dot;
    private static long modified=-1;
    private static File file(Context c){return new File(c.getFilesDir(),"unvrsl-clock-font.bin");}
    static boolean available(Context c){return file(c).isFile();}
    static synchronized Typeface face(Context c,String value){
        if("dot".equals(value)){if(dot==null)try{dot=new Typeface.Builder(c.getAssets(),"fonts/Doto.ttf").setFontVariationSettings("'wght' 550, 'ROND' 100").build();}catch(RuntimeException ignored){}return dot!=null?dot:Typeface.MONOSPACE;}
        if(!"custom".equals(value))return Typeface.create(value,Typeface.NORMAL);
        File f=file(c);
        if(f.isFile())try{
            if(cached==null||modified!=f.lastModified()){cached=Typeface.createFromFile(f);modified=f.lastModified();}
            if(cached!=null)return cached;
        }catch(RuntimeException ignored){}
        return Typeface.create("sans-serif-light",Typeface.NORMAL);
    }
    static synchronized void install(Context c,InputStream in)throws Exception{
        File target=file(c),tmp=File.createTempFile("clock-font-",".tmp",c.getFilesDir());
        try{
            try(OutputStream out=new FileOutputStream(tmp)){
                byte[] bytes=new byte[16384];int n,total=0;
                while((n=in.read(bytes))!=-1){total+=n;if(total>8*1024*1024)throw new IOException("Font too large");out.write(bytes,0,n);}
            }
            try(DataInputStream data=new DataInputStream(new FileInputStream(tmp))){
                int tag=data.readInt();if(tag!=0x00010000&&tag!=0x4f54544f&&tag!=0x74727565)throw new IOException("Not TTF/OTF");
            }
            Typeface check=Typeface.createFromFile(tmp);if(check==null)throw new IOException("Invalid font");
            Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.REPLACE_EXISTING);cached=check;modified=target.lastModified();
        }finally{tmp.delete();}
    }
}