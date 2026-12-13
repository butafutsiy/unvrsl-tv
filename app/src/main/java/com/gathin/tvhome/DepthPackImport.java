package com.gathin.tvhome;

import android.content.Context;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.zip.*;
import java.security.MessageDigest;

/** Installs only the known UNVRSL Depth 2.0 artwork; never extracts arbitrary ZIP paths. */
final class DepthPackImport {
    static final String DIRECTORY="unvrsl-depth-art-v2-imported";
    static final int MAX_BYTES=8*1024*1024;
    private static final String PREFIX="app/src/main/assets/depth_wallpapers_v2/";
    private static final Map<String,String> HASHES=hashes();
    private DepthPackImport(){}
    private static Map<String,String> hashes(){
        Map<String,String> m=new LinkedHashMap<>();
        m.put("01-alpine.webp","fa918ab7107abb19f4d08b0aef132c0ebff9179d64b5b9ca5a9077b3cad9c8bb");
        m.put("01-alpine.webp.line","3a04578646e2085db208fd8eaa8943e6ac1ec6e8233e3e30c1d4b849294c1840");
        m.put("02-dunes.webp","dfdb4fa050e47857609d8a430e431b41c0463f602350ae33d43d55211603a648");
        m.put("02-dunes.webp.line","f008c58b9738a90dc94511345cdc574dbd893201d806de1a3323d3f733d1bf57");
        m.put("03-forest.webp","ea627149047e3c3c99e3069622422fc502781b70fecf2f9d3ca73822b494a53c");
        m.put("03-forest.webp.line","b418abfeed9a2e01a030af5f119f026d9a76da5e13a178052a485578d6ff7364");
        m.put("04-ocean.webp","14b4fd9695e8bba2abf1544d3b5b0ab324356ad8f70c5b3d505170b0ab1377a9");
        m.put("04-ocean.webp.line","ce2e0043f3f83dd81cb098d4d7942ec9e68ba5bf851963de131b79584dd5aada");
        m.put("05-city.webp","6f82ecf436ffd899333867442c6930c56f1bd88f021cedbe33dd28056b27b8a4");
        m.put("05-city.webp.line","591b5636137b189c2fa80d6d2d2fb3ee60ceb1a708f806af9bfb6fb2d6fe3909");
        m.put("06-japan.webp","aacec459d1799279b4fb7fd0bdadafa65bb2c242b37905b7649502e9144a1ae9");
        m.put("06-japan.webp.line","4fc28c61c46d800b58d882158a5faa2be8514e1fdefac73009e5ae414fd9048b");
        m.put("07-canyon.webp","27a9f3ba09212bbb6d0acdfaef35316067eb350e7fcc89588acb0e70630626d6");
        m.put("07-canyon.webp.line","1e19568a9103c4f77a291d1c4584e9cf870da3c37081b2f15d4ba5a6725d81f7");
        m.put("08-space.webp","3eee434df1a919fec5db6abe9fa51ad68469d4a139b9ab19a2e5f5c102117648");
        m.put("08-space.webp.line","f53a5addda0770334e4a4b68b72d946cae74286c760f7633fec6c55791221c4b");
        m.put("09-arctic.webp","3903ffd9eb12bd7dce9a78ef142076683cf9cd24cbb6902a7cfed5e0da3c83f1");
        m.put("09-arctic.webp.line","a216ac310480b27d92379923903bb87f760ff540573aeaad16b705d6f0d06a89");
        m.put("10-glass.webp","cf7e01184c482402670c5454b0224dba949b83b25f06d9b6b950ad4264b62c0b");
        m.put("10-glass.webp.line","5b75b0eba9bae7b636a4d596d7ebbb3bd0ab72ff63b5635da11c49a43604a791");
        m.put("catalog.json","2ca1b8bc25518ca8baa6ba624df061cda4ba31f5686ff28ce86a14e4bd22f461");
        return Collections.unmodifiableMap(m);
    }
    static boolean installed(Context c){
        File dir=new File(c.getFilesDir(),DIRECTORY);
        return new File(dir,".verified").isFile()&&HASHES.keySet().stream().allMatch(n->new File(dir,n).isFile());
    }
    static synchronized void install(Context c,InputStream input,BooleanSupplier valid)throws Exception{
        File parent=c.getFilesDir(),target=new File(parent,DIRECTORY);
        if(installed(c))return;
        File stage=new File(parent,DIRECTORY+".stage");
        clear(stage);
        if(!stage.mkdir())throw new IOException("Storage unavailable");
        try{
            Set<String> seen=new HashSet<>();int total=0,entries=0;
            try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(input))){
                ZipEntry entry;
                while((entry=zip.getNextEntry())!=null){
                    if(!valid.getAsBoolean()||++entries>32||entry.isDirectory())throw new IOException("Invalid ZIP");
                    String full=entry.getName();
                    if("DEPTH2_IMPORT.md".equals(full)){
                        byte[] b=new byte[4096];int n;while((n=zip.read(b))!=-1){total+=n;if(total>MAX_BYTES||!valid.getAsBoolean())throw new IOException("Size");}
                        zip.closeEntry();continue;
                    }
                    if(!full.startsWith(PREFIX))throw new IOException("Unknown path");
                    String name=full.substring(PREFIX.length());
                    String expected=HASHES.get(name);
                    if(expected==null||!seen.add(name))throw new IOException("Unknown or duplicate file");
                    MessageDigest digest=MessageDigest.getInstance("SHA-256");int count=0;
                    try(FileOutputStream out=new FileOutputStream(new File(stage,name))){
                        byte[] b=new byte[16384];int n;
                        while((n=zip.read(b))!=-1){
                            count+=n;total+=n;
                            if(count>(name.endsWith(".webp")?2*1024*1024:8192)||total>MAX_BYTES||!valid.getAsBoolean())throw new IOException("Size or session");
                            digest.update(b,0,n);out.write(b,0,n);
                        }
                    }
                    StringBuilder hash=new StringBuilder();for(byte b:digest.digest())hash.append(String.format(Locale.ROOT,"%02x",b&255));
                    if(!expected.equals(hash.toString()))throw new IOException("Artwork integrity");
                    zip.closeEntry();
                }
            }
            if(!seen.equals(HASHES.keySet())||!valid.getAsBoolean())throw new IOException("Incomplete pack");
            if(!new File(stage,".verified").createNewFile())throw new IOException("Marker");
            clear(target);
            if(!stage.renameTo(target))throw new IOException("Save failed");
        }finally{clear(stage);}
    }
    private static void clear(File dir){
        File[] children=dir.listFiles();if(children!=null)for(File f:children)if(f.isFile())f.delete();
        if(dir.isDirectory())dir.delete();
    }
}
