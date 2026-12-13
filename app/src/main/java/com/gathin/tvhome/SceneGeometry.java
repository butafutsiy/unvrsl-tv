package com.gathin.tvhome;

/** Dimensions in dp, relative to the safe content area. */
final class SceneGeometry {
    final int side, column, strip, cardHeight;
    final boolean reserveLeft,reserveRight;
    SceneGeometry(int width,int height,String anchor,boolean left,boolean right,int count){
        boolean balance="center".equals(anchor)&&(left||right);
        reserveLeft=balance||left;
        reserveRight=balance||right;
        side=Math.round(width*.24f);
        column=width-(reserveLeft?side:0)-(reserveRight?side:0);
        strip=Math.min(column-12,count*210+Math.max(0,count-1)*8);
        cardHeight=Math.min(106,Math.round(height*.18f));
    }
}
