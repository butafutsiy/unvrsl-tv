package com.altvos;

import java.util.Arrays;

public final class DesktopLayoutPolicyTest {
    public static void main(String[] args){
        for(int i=0;i<4;i++)assert DesktopLayoutPolicy.mode(i)==i;
        for(int i:new int[]{-1,4,5,999})assert DesktopLayoutPolicy.mode(i)==0;
        for(int i=0;i<=2;i++)assert DesktopLayoutPolicy.rowShape(DesktopLayoutPolicy.rowSize(i))==i;
        var ids=Arrays.asList("rates","notes");
        var pair=DashboardGrid.resolve(ids,"rates=8,notes=10");
        assert DesktopLayoutPolicy.stretchedPair(0,5,ids,pair);
        assert !DesktopLayoutPolicy.stretchedPair(2,5,ids,pair);
        assert !DesktopLayoutPolicy.stretchedPair(0,0,ids,pair);
        assert !DesktopLayoutPolicy.stretchedPair(0,5,ids,DashboardGrid.resolve(ids,"rates=16,notes=10"));
        assert !DesktopLayoutPolicy.stretchedPair(0,5,ids,DashboardGrid.resolve(ids,"rates=8,notes=14"));
        System.out.println("DesktopLayoutPolicyTest: removed Media, reversible S/M/L and targeted balanced migration");
    }
}
