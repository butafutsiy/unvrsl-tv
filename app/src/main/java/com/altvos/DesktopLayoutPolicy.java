package com.altvos;

import java.util.List;
import java.util.Map;

/** Stable persisted desktop IDs; old Media (4) safely falls back to Home. */
final class DesktopLayoutPolicy {
    static int mode(int raw){return raw>=0&&raw<=3?raw:0;}
    static int rowShape(int size){return size==2?0:size==1?2:1;}
    static int rowSize(int shape){return shape==0?2:shape==2?1:0;}
    static boolean stretchedPair(int mode,int preset,List<String> ids,Map<String,Integer> cells){
        return mode==0&&preset==5&&ids.size()==2&&cells!=null&&
            cells.values().stream().allMatch(c->DashboardGrid.y(c)==0&&DashboardGrid.kind(c)==1);
    }
}
