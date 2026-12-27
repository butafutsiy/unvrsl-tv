package com.altvos;

final class WallpaperPolicy {
    static final String[] CATEGORIES = {"Все", "Природа", "Горы", "Океан", "Космос", "Города", "Абстракция"};
    private static final String[] TAGS = {"", "nature", "mountains", "ocean", "space", "cityscape", "abstract"};
    static final String[] PERIODS = {"Вручную", "15 минут", "1 час", "6 часов", "Сутки"};
    private static final int[] MINUTES = {0, 15, 60, 360, 1440};

    // Sample bounded, distant TV text regions. Pixel data never leaves this device.
    interface PixelReader { int rgb(int x,int y) throws java.io.IOException; }
    private static final int LAYOUT_GRID=64,LAYOUT_BASE=24,CLOCK_BASE=LAYOUT_BASE+LAYOUT_GRID*2;
    private static final int GRID_BASE=CLOCK_BASE+4,GRID_X=32,GRID_Y=18;
    private static final int[][] INK_REGIONS = {{20,80,10,35},{35,65,91,97},{78,98,4,12}};
    static int[] foregroundLuma(int w,int h,PixelReader read) throws java.io.IOException {
        // First three samples serve the clock/footer. The next 20 cover
        // each 1..4-card row with and without centered clock using native geometry.
        int[] out=new int[GRID_BASE+GRID_X*GRID_Y];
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
            int px=Math.max(0,Math.min(w-1,Math.round(u*(.42f+11.90f*(.06f+.88f*x/12)))));
            int py=Math.max(0,Math.min(h-1,Math.round(u*(.19f+.84f*(.18f+.64f*y/2)))));
            int rgb=read.rgb(px,py);
            total+=(54*((rgb>>>16)&255)+183*((rgb>>>8)&255)+19*(rgb&255))>>8;
        }
        out[23]=total/39;
        // Two bounded horizontal strips at the actual card interior heights.
        // Each bin averages the existing three vertical sample positions;
        // no bitmap retained or GL readback when rearranging widgets.
        for(int mode=0;mode<2;mode++)for(int x=0;x<LAYOUT_GRID;x++){
            int sum=0;
            int px=Math.max(0,Math.min(w-1,Math.round(w*(x+.5f)/LAYOUT_GRID)));
            float top=u*(1.10f+(mode==0?2.45f:1.55f));
            for(int y=0;y<3;y++){
                int py=Math.max(0,Math.min(h-1,Math.round(top+u*1.62f*(.18f+.64f*y/2))));
                int rgb=read.rgb(px,py);
                sum+=(54*((rgb>>>16)&255)+183*((rgb>>>8)&255)+19*(rgb&255))>>8;
            }
            out[LAYOUT_BASE+mode*LAYOUT_GRID+x]=sum/3;
        }
        // Additional clock anchors preserve the old center/top-right samples.
        // Fourth anchor spans the broad central fullscreen clock; old samples retain their indices.
        final int[][] anchors={{7,50,12,38},{50,93,12,38},{4,31,12,26},{12,88,25,70}};
        for(int i=0;i<anchors.length;i++){
            int[] r=anchors[i];int sum=0;
            for(int y=0;y<3;y++)for(int x=0;x<7;x++){
                int px=Math.min(w-1,w*(r[0]+(r[1]-r[0])*x/6)/100);
                int py=Math.min(h-1,h*(r[2]+(r[3]-r[2])*y/2)/100);
                int rgb=read.rgb(px,py);
                sum+=(54*((rgb>>>16)&255)+183*((rgb>>>8)&255)+19*(rgb&255))>>8;
            }
            out[CLOCK_BASE+i]=sum/21;
        }
        // A tiny 2-D luma grid is computed only while decoding/restoring a
        // wallpaper. Arbitrarily moved or tall cards can then adapt ink
        // without retaining bitmaps, reading GL, or doing I/O on D-pad input.
        for(int gy=0;gy<GRID_Y;gy++)for(int gx=0;gx<GRID_X;gx++){
            int sum=0;
            for(int dy=0;dy<2;dy++)for(int dx=0;dx<2;dx++){
                int px=Math.min(w-1,Math.max(0,(int)(w*(gx+(dx==0?.25f:.75f))/GRID_X)));
                int py=Math.min(h-1,Math.max(0,(int)(h*(gy+(dy==0?.25f:.75f))/GRID_Y)));
                int rgb=read.rgb(px,py);
                sum+=(54*((rgb>>>16)&255)+183*((rgb>>>8)&255)+19*(rgb&255))>>8;
            }
            out[GRID_BASE+gy*GRID_X+gx]=sum/4;
        }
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
    // Wallpaper decode/cache is always 16:9. Match normalized widget geometry
    // (2.61/3.48/5.22 units, .18 gap and .75 safe area), selecting bins within the
    // text interior of each actual card rather than guessing by card index.
    private static float layoutWeight(int code,int index){int mode=(code>>(2*index))&3;return mode==1?1.5f:mode==2?.75f:1f;}
    private static int[] widgetLayoutLuma(int[] raw,int count,boolean centered,int sizeCode,int alignment){
        if(count<1||count>4||raw.length<LAYOUT_BASE+2*LAYOUT_GRID)return new int[0];
        float weight=0f;
        for(int i=0;i<count;i++)weight+=layoutWeight(sizeCode,i);
        float cw=Math.min(3.48f,(16f-1.50f-.18f*(count-1))/weight);
        float row=weight*cw+.18f*(count-1);
        float left=alignment==0?.75f:alignment==2?16f-.75f-row:(16f-row)/2f;
        int base=LAYOUT_BASE+(centered?0:LAYOUT_GRID);
        int[] out=new int[count];
        for(int i=0;i<count;i++){
            float width=cw*layoutWeight(sizeCode,i);
            float start=left+.12f*width,end=left+.88f*width;
            int sum=0,n=0;
            for(int x=0;x<LAYOUT_GRID;x++){
                float point=16f*(x+.5f)/LAYOUT_GRID;
                if(point>=start&&point<=end){sum+=raw[base+x];n++;}
            }
            out[i]=n==0?0:sum/n;
            left+=width+.18f;
        }
        return out;
    }
    static int widgetForegroundMaskLayout(int[] raw,int dim,int count,boolean centered,int sizeCode,int alignment){
        if(sizeCode==0&&alignment==1)return widgetForegroundMask(raw,dim,count,centered);
        int[] luma=widgetLayoutLuma(raw,count,centered,sizeCode,alignment);
        int factor=10-Math.max(0,Math.min(5,dim)),mask=0;
        for(int i=0;i<luma.length;i++) if(luma[i]*factor>=1250)mask|=1<<i;
        return mask;
    }
    static boolean widgetRowDarkLayout(int[] raw,int dim,int count,boolean centered,int sizeCode,int alignment){
        if(sizeCode==0&&alignment==1)return widgetRowDark(raw,dim,count,centered);
        int[] luma=widgetLayoutLuma(raw,count,centered,sizeCode,alignment);
        if(luma.length==0)return false;
        int factor=10-Math.max(0,Math.min(5,dim)),bright=0;
        for(int i=0;i<luma.length;i++){luma[i]*=factor;if(luma[i]>=1400)bright++;}
        java.util.Arrays.sort(luma);
        int median=count%2==1?luma[count/2]:(luma[count/2-1]+luma[count/2])/2;
        return bright*4>=count*3&&median>=1500;
    }
    static int widgetForegroundMaskGrid(int[] raw,int dim,int count,int position,boolean shown,int code){
        return widgetForegroundMaskGrid(raw,dim,count,position,shown,code,false,false);
    }
    static int widgetForegroundMaskGrid(int[] raw,int dim,int count,int position,boolean shown,int code,
            boolean editing,boolean widgetDesktop){
        if(count<1||count>5||raw.length<GRID_BASE+GRID_X*GRID_Y)return 0;
        float top=!shown||position==2||position==1?1.28f:position==5||position==8?2.65f:3.55f;
        float workspace=editing?10.15f:16f, inset=widgetDesktop&&!editing?1.42f:.75f;
        float cw=(workspace-2*inset-3*.18f)/4, ch=(5.83f-top-.18f)/2;
        int factor=10-Math.max(0,Math.min(5,dim)),mask=0;
        for(int i=0;i<count;i++){
            int slot=(code>>(6*i))&63, x=slot&3,y=(slot>>2)&1,shape=(slot>>3)&7;
            int sw=shape==4?4:shape==3?3:shape==0?1:2,sh=shape==2||shape==3?2:1;
            if(shape>4||x+sw>4||y+sh>2)continue;
            float left=inset+x*(cw+.18f),upper=top+y*(ch+.18f),width=sw*cw+(sw-1)*.18f,height=sh*ch+(sh-1)*.18f;
            int sum=0,n=0;
            for(int gy=0;gy<GRID_Y;gy++)for(int gx=0;gx<GRID_X;gx++){
                float xx=16f*(gx+.5f)/GRID_X,yy=9f*(gy+.5f)/GRID_Y;
                if(xx>=left+.10f*width&&xx<=left+.90f*width&&yy>=upper+.10f*height&&yy<=upper+.90f*height){sum+=raw[GRID_BASE+gy*GRID_X+gx];n++;}
            }
            if(n>0&&sum*factor/n>=1250)mask|=1<<i;
        }
        return mask;
    }
    static boolean clockInkLayout(int[] raw,int dim,int position){
        int index=position==7?CLOCK_BASE+3:position==1?2:position==9?CLOCK_BASE:position==10?CLOCK_BASE+1:position>=3&&position<=5?CLOCK_BASE+position-3:0;
        int factor=10-Math.max(0,Math.min(5,dim));
        return raw.length>index&&raw[index]*factor>=1400;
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
