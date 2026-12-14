package com.gathin.tvhome;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class LayoutPlanTest {
    @Test public void distinctArrangementsWithoutEnablingHiddenWidgets(){
        Set<List<String>> all=new HashSet<>();
        for(LayoutPlan plan:LayoutPlan.values()){
            List<String> zones=new ArrayList<>();
            for(String key:ScenePolicy.KEYS){
                String zone=plan.zone(key);
                assertTrue(ScenePolicy.home(zone)||zone.equals("hub"));
                assertEquals("off",ScenePolicy.place(plan.layout,zone,false));
                assertEquals(zone,ScenePolicy.place(plan.layout,zone,true));
                zones.add(zone);
            }
            assertTrue(all.add(zones));
        }
        assertEquals(4,all.size());
    }
    @Test public void fourCardsFitAcrossTheStrip(){
        for(int w:new int[]{640,854,960,1280,1920}){
            SceneGeometry g=new SceneGeometry(w-104,w*9/16,"center",false,false,4);
            assertTrue(g.strip<=g.column-12);
            assertTrue((g.strip-24)/4>=120);
        }
    }
    @Test public void paletteKeysHaveMatchingLabels(){
        assertEquals(Design.KEYS.length,Design.TITLES.length);
        for(int i=0;i<Design.KEYS.length;i++)assertEquals(Design.VALUES[i].length,Design.LABELS[i].length);
        assertEquals(Design.VALUES[0].length,Design.TINTS.length);
        assertEquals(Design.VALUES[1].length,Design.ACCENTS.length);
        assertEquals(Design.VALUES[2].length,Design.TEXT.length);
    }
}
