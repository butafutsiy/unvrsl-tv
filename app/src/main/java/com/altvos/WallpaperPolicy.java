package com.altvos;

final class WallpaperPolicy {
    static final String[] CATEGORIES = {"Все", "Природа", "Горы", "Океан", "Космос", "Города", "Абстракция"};
    private static final String[] TAGS = {"", "nature", "mountains", "ocean", "space", "cityscape", "abstract"};
    static final String[] PERIODS = {"Вручную", "15 минут", "1 час", "6 часов", "Сутки"};
    private static final int[] MINUTES = {0, 15, 60, 360, 1440};

    // Sample bounded, distant TV text regions. Pixel data never leaves this device.
    interface PixelReader { int rgb(int x,int y) throws java.io.IOException; }
    private static final int[][] INK_REGIONS = {{20,80,10,35},{35,65,91,97},{78,98,4,12}};
    static int[] foregroundLuma(int w,int h,PixelReader read) throws java.io.IOException {
        // First three samples serve the clock/footer. The next 20 cover
        // each 1..4-card row with and without centered clock using native geometry.
        int[] out=new int[24];
        if(w<=0||h<=0)return out;
        for(int i=0;i<INK_REGIONS.length;i++){
            int[] r=INK_REGIONS[i]; int total=0;
            for(int y=0;y<3;y++)for(int x=0;x<7;x++){
                int px=Math.min(w-1,w*(r[0]+(r[1]-r[0])*x/6)/100);
                int py=Math.min(h-1,h*(r[2]+(r[3]-r[2])*y/2)/100);
                int rgb=read.rgb(px,py);
                total+=(54*((rgb>>>16)&255)+183*((rgb>>>8)&255)+19*(rgb&255))>>8;
            }
            out[i]=total/21;
        }
        final float u=Math.min(w/16f,h/9f),gap=u*.18f;
        for(int mode=0;mode<2;mode++)for(int n=1;n<=4;n++){
            float cw=Math.min(u*3.48f,(w-u*1.50f-gap*(n-1))/n);
            float row=cw*n+gap*(n-1),left=(w-row)/2f;
            float top=u*(1.10f+(mode==0?2.45f:1.55f)),height=u*1.62f;
            int base=3+mode*10+n*(n-1)/2;
            for(int i=0;i<n;i++){
                int total=0;
                for(int y=0;y<3;y++)for(int x=0;x<5;x++){
                    int px=Math.max(0,Math.min(w-1,Math.round(left+i*(cw+gap)+cw*(.12f+.76f*x/4))));
                    int py=Math.max(0,Math.min(h-1,Math.round(top+height*(.18f+.64f*y/2))));
                    int rgb=read.rgb(px,py);
                    total+=(54*((rgb>>>16)&255)+183*((rgb>>>8)&255)+19*(rgb&255))>>8;
                }
                out[base+i]=total/15;
            }
        }
        // Exact native preview-tray interior: x=.42u..10.32u, y=.19u..1.03u.
        // Cache restore already recomputes these bounded samples from RGB565.
        int total=0;
        for(int y=0;y<3;y++)for(int x=0;x<13;x++){
            int px=Math.max(0,Math.min(w-1,Math.round(u*(.42f+9.90f*(.06f+.88f*x/12)))));
            int py=Math.max(0,Math.min(h-1,Math.round(u*(.19f+.84f*(.18f+.64f*y/2)))));
            int rgb=read.rgb(px,py);
            total+=(54*((rgb>>>16)&255)+183*((rgb>>>8)&255)+19*(rgb&255))>>8;
        }
        out[23]=total/39;
        return out;
    }
    static int widgetForegroundMask(int[] raw,int dim,int count,boolean centered){
        if(count<1||count>4)return 0;
        int base=3+(centered?0:10)+count*(count-1)/2;
        if(raw.length<base+count)return 0;
        int factor=10-Math.max(0,Math.min(5,dim)),mask=0;
        for(int i=0;i<count;i++)if(raw[base+i]*factor>=1250)mask|=1<<i;
        return mask;
    }
    // One coherent text colour for the entire unfocused widget row. Use
    // actual sampled wallpaper geometry; mixed/darker landscapes prefer
    // white, while a predominantly bright row uses dark ink consistently.
    static boolean widgetRowDark(int[] raw,int dim,int count,boolean centered){
        if(count<1||count>4)return false;
        int base=3+(centered?0:10)+count*(count-1)/2;
        if(raw.length<base+count)return false;
        int factor=10-Math.max(0,Math.min(5,dim)),bright=0;
        int[] luma=new int[count];
        for(int i=0;i<count;i++){luma[i]=raw[base+i]*factor;if(luma[i]>=1400)bright++;}
        java.util.Arrays.sort(luma);
        int median=count%2==1?luma[count/2]:(luma[count/2-1]+luma[count/2])/2;
        return bright*4>=count*3&&median>=1500;
    }
    static int foregroundMask(int[] raw,int dim){
        int factor=10-Math.max(0,Math.min(5,dim)), mask=0;
        for(int i=0;i<Math.min(3,raw.length);i++)
            if(raw[i]*factor>=(i==1?1250:1400))mask|=1<<i;
        if(raw.length>23&&raw[23]*factor>=1400)mask|=8;
        return mask;
    }
    static int rgb565(int pixel) {
        return (((pixel>>>11)&31)*255/31)<<16 | (((pixel>>>5)&63)*255/63)<<8 | ((pixel&31)*255/31);
    }

    static boolean due(int period, long elapsed) {
        return period != 0 && elapsed >= MINUTES[period] * 60000L;
    }

    static int width(int w, int h) {
        return Math.max(16, Math.min(1920, Math.min(w, h * 16 / 9)) / 16 * 16);
    }

    static String search(int category, int width) {
        int min = width <= 1280 ? 1280 : 1920;
        return "https://wallhaven.cc/api/v1/search?ratios=16x9&purity=100&sorting=toplist&atleast="
                + min + "x" + min * 9 / 16 + (category == 0 ? "" : "&q=" + TAGS[category]);
    }

    // Bound the intermediate bitmap even for panoramas and portrait photos.
    static int sample(int w, int h, int target) {
        if (w <= 0 || h <= 0 || w > 65536 || h > 65536) throw new IllegalArgumentException();
        int n = 1;
        while ((long) ((w+n-1)/n) * ((h+n-1)/n) > (long) target * target * 9 / 8) n *= 2;
        return n;
    }
}
