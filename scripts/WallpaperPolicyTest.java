package com.altvos;

public final class WallpaperPolicyTest {
    public static void main(String[] args) throws java.io.IOException {
        assert WallpaperPolicy.width(3840, 2160) == 1920;
        assert WallpaperPolicy.width(1280, 720) == 1280;
        assert WallpaperPolicy.width(1920, 720) == 1280;
        assert WallpaperPolicy.sample(3840, 2160, 1920) == 2;
        assert WallpaperPolicy.sample(1920, 1080, 1920) == 1;
        for (int w : new int[]{1280, 1920}) {
            for (int x : new int[]{1, 1200, 4096, 65535}) {
                for (int y : new int[]{1, 720, 2160, 65536}) {
                    int n = WallpaperPolicy.sample(x, y, w);
                    assert (n & (n - 1)) == 0;
                    assert (long)((x+n-1)/n) * ((y+n-1)/n) <= w*w*9/8;
                }
            }
        }
        try {
            WallpaperPolicy.sample(-1, 0, 1280);
            throw new AssertionError("Invalid image accepted");
        } catch (IllegalArgumentException expected) { }
        long[] intervals = {0, 900000, 3600000, 21600000, 86400000};
        assert !WallpaperPolicy.due(0, Long.MAX_VALUE);
        for (int i = 1; i < intervals.length; i++) {
            assert !WallpaperPolicy.due(i, intervals[i]-1);
            assert WallpaperPolicy.due(i, intervals[i]);
        }
        for (int i = 0; i < WallpaperPolicy.CATEGORIES.length; i++) {
            String url = WallpaperPolicy.search(i, 1920);
            assert url.contains("purity=100") && url.contains("ratios=16x9");
            assert url.contains("atleast=1920x1080");
            assert url.contains("&q=") == (i != 0);
        }
        assert WallpaperPolicy.search(2, 1280).endsWith("1280x720&q=mountains");
        assert WallpaperPolicy.foregroundMask(WallpaperPolicy.foregroundLuma(1280,720,(x,y)->0xffffff),0)==15;
        assert WallpaperPolicy.foregroundMask(WallpaperPolicy.foregroundLuma(1920,1080,(x,y)->0x101419),0)==0;
        assert WallpaperPolicy.foregroundMask(WallpaperPolicy.foregroundLuma(1280,720,(x,y)->y>650?0xffffff:0),0)==2;
        assert WallpaperPolicy.foregroundMask(new int[]{255,255,255},5)==2;
        assert WallpaperPolicy.foregroundMask(new int[]{180,110,220},0)==5;
        for(int width:new int[]{1280,1920}){
            int h=width*9/16;
            int[] brightTray=WallpaperPolicy.foregroundLuma(width,h,(x,y)->x<width*.65&&y<h*.12?0xffffff:0);
            assert (WallpaperPolicy.foregroundMask(brightTray,0)&8)!=0;
            assert (WallpaperPolicy.foregroundMask(brightTray,5)&8)==0;
            int[] darkTray=WallpaperPolicy.foregroundLuma(width,h,(x,y)->x<width*.65&&y<h*.12?0:0xffffff);
            assert (WallpaperPolicy.foregroundMask(darkTray,0)&8)==0;
        }
        assert WallpaperPolicy.rgb565(0xffff)==0xffffff;
        assert WallpaperPolicy.rgb565(0xf800)==0xff0000;
        assert WallpaperPolicy.rgb565(0x07e0)==0x00ff00;
        int[] white=WallpaperPolicy.foregroundLuma(1280,720,(x,y)->0xffffff);
        int[] dark=WallpaperPolicy.foregroundLuma(1920,1080,(x,y)->0x101419);
        int[] mixed=WallpaperPolicy.foregroundLuma(1280,720,(x,y)->x<640?0xffffff:0x101419);
        for(int count=1;count<=4;count++){
            assert WallpaperPolicy.widgetForegroundMask(white,0,count,true)==(1<<count)-1;
            assert WallpaperPolicy.widgetForegroundMask(white,0,count,false)==(1<<count)-1;
            assert WallpaperPolicy.widgetForegroundMask(dark,0,count,true)==0;
            assert WallpaperPolicy.widgetForegroundMask(dark,0,count,false)==0;
        }
        for(int count=1;count<=4;count++){
            assert WallpaperPolicy.widgetRowDark(white,0,count,true);
            assert WallpaperPolicy.widgetRowDark(white,0,count,false);
            assert !WallpaperPolicy.widgetRowDark(dark,0,count,true);
            assert !WallpaperPolicy.widgetRowDark(dark,0,count,false);
        }
        assert !WallpaperPolicy.widgetRowDark(mixed,0,4,true);
        assert !WallpaperPolicy.widgetRowDark(mixed,0,4,false);
        assert !WallpaperPolicy.widgetRowDark(white,5,4,true);
        assert !WallpaperPolicy.widgetRowDark(new int[3],0,4,true);
        int[] mixedThree=white.clone();mixedThree[8]=50;
        assert !WallpaperPolicy.widgetRowDark(mixedThree,0,3,true);
        assert WallpaperPolicy.widgetForegroundMask(mixed,0,4,true)==3;
        assert WallpaperPolicy.widgetForegroundMask(mixed,0,4,false)==3;
        assert WallpaperPolicy.widgetForegroundMask(new int[3],0,4,true)==0;
        assert WallpaperPolicy.widgetForegroundMask(white,0,5,true)==0;
        // Layout follows actual placement, not fixed card-index brightness.
        for(int width:new int[]{1280,1920}) {
            int[] half=WallpaperPolicy.foregroundLuma(width,width*9/16,(x,y)->x<width/2?0xffffff:0);
            assert WallpaperPolicy.clockInkLayout(half,0,3);
            assert !WallpaperPolicy.clockInkLayout(half,0,4);
            assert WallpaperPolicy.clockInkLayout(half,0,5);
            assert !WallpaperPolicy.clockInkLayout(half,5,3);
            assert WallpaperPolicy.clockInkLayout(white,0,0)&&WallpaperPolicy.clockInkLayout(white,0,1)&&WallpaperPolicy.clockInkLayout(white,0,6);
            assert WallpaperPolicy.clockInkLayout(white,0,7);
            assert !WallpaperPolicy.clockInkLayout(dark,0,7) && !WallpaperPolicy.clockInkLayout(white,5,7);
            int h=width*9/16;
            int[] broadBright=WallpaperPolicy.foregroundLuma(width,h,(x,y)->y>=h*.25&&y<=h*.70?0xffffff:0);
            int[] broadDark=WallpaperPolicy.foregroundLuma(width,h,(x,y)->y>=h*.25&&y<=h*.70?0:0xffffff);
            assert WallpaperPolicy.clockInkLayout(broadBright,0,7);
            assert !WallpaperPolicy.clockInkLayout(broadDark,0,7);
            for(boolean centered:new boolean[]{false,true}){
                assert WallpaperPolicy.widgetForegroundMaskLayout(half,0,1,centered,1,0)==1;
                assert WallpaperPolicy.widgetForegroundMaskLayout(half,0,1,centered,1,2)==0;
                assert WallpaperPolicy.widgetForegroundMaskLayout(half,0,1,centered,2,0)==1;
                assert WallpaperPolicy.widgetForegroundMaskLayout(half,0,1,centered,2,2)==0;
                for(int count=1;count<=4;count++)for(int mask=0;mask<(1<<(2*count));mask++)for(int align=0;align<=2;align++){
                    assert WallpaperPolicy.widgetForegroundMaskLayout(white,0,count,centered,mask,align)==(1<<count)-1;
                    assert WallpaperPolicy.widgetRowDarkLayout(white,0,count,centered,mask,align);
                    assert WallpaperPolicy.widgetForegroundMaskLayout(dark,0,count,centered,mask,align)==0;
                    assert !WallpaperPolicy.widgetRowDarkLayout(dark,0,count,centered,mask,align);
                }
            }
        }
        assert WallpaperPolicy.widgetForegroundMaskLayout(new int[24],0,4,true,1,0)==0;
        System.out.println("Wallpaper policy tests passed");
        // A true 2x2 left card and two right-row cards sample their own
        // region of the wallpaper, regardless of provider order or size.
        for(int width:new int[]{1280,1920}){
            int height=width*9/16;
            int[] half=WallpaperPolicy.foregroundLuma(width,height,(x,y)->x<width/2?0xffffff:0x101419);
            int slots=16|(10<<6)|(14<<12);
            assert WallpaperPolicy.widgetForegroundMaskGrid(half,0,3,8,true,slots)==1;
            int[] top=WallpaperPolicy.foregroundLuma(width,height,(x,y)->y<height*.485?0xffffff:0x101419);
            assert (WallpaperPolicy.widgetForegroundMaskGrid(top,0,3,8,true,slots)&2)==2;
            assert (WallpaperPolicy.widgetForegroundMaskGrid(top,0,3,8,true,slots)&4)==0;
        }
    }
}
