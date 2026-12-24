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
        int[] out=new int[INK_REGIONS.length];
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
        return out;
    }
    static int foregroundMask(int[] raw,int dim){
        int factor=10-Math.max(0,Math.min(5,dim)), mask=0;
        for(int i=0;i<Math.min(3,raw.length);i++)
            if(raw[i]*factor>=(i==1?1250:1400))mask|=1<<i;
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
