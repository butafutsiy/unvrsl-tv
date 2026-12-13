package com.gathin.tvhome;

import org.junit.Test;
import static org.junit.Assert.*;

public class SceneGeometryTest {
    @Test public void fitsClockColumn(){
        for(int w:new int[]{640,854,960,1280,1920})
            for(String a:new String[]{"left","center","right"})
                for(int sides=0;sides<4;sides++)
                    for(int n=0;n<=3;n++){
                        SceneGeometry g=new SceneGeometry(w-104,w*9/16,a,(sides&1)!=0,(sides&2)!=0,n);
                        if(a.equals("center"))assertEquals(g.reserveLeft,g.reserveRight);
                        assertEquals(w-104,g.column+(g.reserveLeft?g.side:0)+(g.reserveRight?g.side:0));
                        assertTrue(g.strip>=0&&g.strip<=g.column-12);
                        assertEquals(n==0,g.strip==0);
                        if(n==1)assertTrue(g.strip<=210);
                        if(n>0)assertTrue((g.strip-8*(n-1))/n>=80);
                    }
    }
}
