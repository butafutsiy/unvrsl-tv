package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
public class WallpaperDepthTest {
 @Test public void flatBackgroundHasNoMask(){int[] p=new int[96*54];java.util.Arrays.fill(p,0xff808080);assertNull(WallpaperDepth.analyze(p,96,54));}
 @Test public void clearHorizon(){int[] p=new int[96*54];for(int y=0;y<54;y++)for(int x=0;x<96;x++)p[y*96+x]=y<25?0xffd0dbe0:0xff354451;float[] line=WallpaperDepth.analyze(p,96,54);assertNotNull(line);assertTrue(line[48]>.40f&&line[48]<.55f);}
}