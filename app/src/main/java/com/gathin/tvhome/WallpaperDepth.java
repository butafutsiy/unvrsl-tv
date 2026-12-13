package com.gathin.tvhome;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

/** Conservative skyline estimate for landscape photographs, not general subject segmentation. */
final class WallpaperDepth {
    private static final int W=96,H=54;
    private WallpaperDepth(){}
    static float[] estimate(Bitmap source){
        Bitmap tiny=Bitmap.createBitmap(W,H,Bitmap.Config.ARGB_8888);
        try{
            float scale=Math.max(W/(float)source.getWidth(),H/(float)source.getHeight());
            int sw=Math.min(source.getWidth(),Math.max(1,Math.round(W/scale))),sh=Math.min(source.getHeight(),Math.max(1,Math.round(H/scale)));
            int x=(source.getWidth()-sw)/2,y=(source.getHeight()-sh)/2;
            new Canvas(tiny).drawBitmap(source,new Rect(x,y,x+sw,y+sh),new Rect(0,0,W,H),new Paint(Paint.FILTER_BITMAP_FLAG));
            int[] pixels=new int[W*H];tiny.getPixels(pixels,0,W,0,0,W,H);
            return analyze(pixels,W,H);
        }finally{tiny.recycle();}
    }
    private static int luminance(int c){return (77*((c>>16)&255)+150*((c>>8)&255)+29*(c&255))>>8;}
    static float[] analyze(int[] pixels,int w,int h){
        if(w<12||h<18||pixels.length!=w*h)return null;
        float[] line=new float[w];int valid=0;float sum=0;
        for(int x=0;x<w;x++){
            int best=0,at=-1;
            for(int y=h/5;y<h*3/4;y++){
                int above=0,below=0;
                for(int d=1;d<=3;d++){above+=luminance(pixels[(y-d)*w+x]);below+=luminance(pixels[(y+d)*w+x]);}
                int score=(above-below)/3;
                if(score>best){best=score;at=y;}
            }
            if(best>=42&&at>=0){line[x]=at/(float)h;valid++;sum+=line[x];}else line[x]=-1;
        }
        if(valid<w*.80f)return null;
        float mean=sum/valid;
        if(mean<.25f||mean>.66f)return null;
        for(int x=0;x<w;x++)if(line[x]<0)line[x]=mean;
        float[] smooth=line.clone();
        int jumps=0;
        for(int x=1;x<w;x++)if(Math.abs(line[x]-line[x-1])>.13f)jumps++;
        if(jumps>w*.12f)return null;
        for(int x=0;x<w;x++){float a=0;int n=0;for(int d=-2;d<=2;d++){int i=x+d;if(i>=0&&i<w){a+=line[i];n++;}}smooth[x]=a/n;}
        return smooth;
    }
}