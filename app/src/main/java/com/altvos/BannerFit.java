package com.altvos;

import java.util.Arrays;

/** Preserve aspect-fit TV banners while extending the actual artwork edges.
 * Wide artwork must not leave transparent bands over a logo-derived accent.
 * Operates on one already rendered, fixed-size straight-ARGB bitmap. */
final class BannerFit {
    private static final int NEUTRAL = 0xff252e3a;

    private BannerFit() {}

    static void fill(int[] pixels,int width,int height,int left,int top,int contentW,int contentH) {
        if(width<1||height<1||contentW<1||contentH<1||left<0||top<0||
                left+contentW>width||top+contentH>height||pixels.length!=width*height) {
            throw new IllegalArgumentException("Invalid banner bounds");
        }
        final int right=left+contentW-1,bottom=top+contentH-1;
        int matte=edgeMatte(pixels,width,left,top,right,bottom);
        // First resolve real artwork transparency against its own perimeter
        // (neutral only if it has no meaningful opaque perimeter).
        for(int y=top;y<=bottom;y++) {
            for(int x=left;x<=right;x++) {
                int i=y*width+x;
                pixels[i]=composite(pixels[i],matte);
            }
        }
        // Then extend edge pixels, not an average/accent from the inner logo.
        // This preserves gradients and the complete logo without aspect stretch.
        for(int y=0;y<height;y++) {
            int srcY=Math.max(top,Math.min(bottom,y));
            for(int x=0;x<width;x++) {
                if(x>=left&&x<=right&&y>=top&&y<=bottom)continue;
                int srcX=Math.max(left,Math.min(right,x));
                pixels[y*width+x]=pixels[srcY*width+srcX];
            }
        }
    }

    private static int edgeMatte(int[] p,int stride,int l,int t,int r,int b) {
        int capacity=2*(r-l+1)+2*(b-t+1);
        int[] red=new int[capacity],green=new int[capacity],blue=new int[capacity];
        int n=0;
        for(int i=0;i<capacity;i++) {
            int x,y,wide=r-l+1,tall=b-t+1;
            if(i<wide){x=l+i;y=t;}
            else if(i<2*wide){x=l+i-wide;y=b;}
            else if(i<2*wide+tall){x=l;y=t+i-2*wide;}
            else {x=r;y=t+i-2*wide-tall;}
            int v=p[y*stride+x];
            if((v>>>24)<230)continue;
            red[n]=(v>>>16)&255;green[n]=(v>>>8)&255;blue[n]=v&255;n++;
        }
        // A cut-out icon on transparent padding is not a flat colored banner.
        if(n<Math.max(1,capacity/6))return NEUTRAL;
        Arrays.sort(red,0,n);Arrays.sort(green,0,n);Arrays.sort(blue,0,n);
        return 0xff000000|red[n/2]<<16|green[n/2]<<8|blue[n/2];
    }

    private static int composite(int fg,int bg) {
        final int a=fg>>>24;
        if(a==255)return fg;
        if(a==0)return bg;
        int r=blend((fg>>>16)&255,(bg>>>16)&255,a);
        int g=blend((fg>>>8)&255,(bg>>>8)&255,a);
        int b=blend(fg&255,bg&255,a);
        return 0xff000000|(r<<16)|(g<<8)|b;
    }

    private static int blend(int fg,int bg,int a){return (fg*a+bg*(255-a)+127)/255;}
}
