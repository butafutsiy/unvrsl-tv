package com.altvos;

import java.util.ArrayList;
import java.util.List;

public final class MediaWindowTest {
    public static void main(String[] args) {
        int windows=0;
        for(int count=0;count<=17;count++){
            for(int rec=-1;rec<count;rec++)for(int resume=-1;resume<count;resume++){
                if(rec>=0&&rec==resume)continue;
                List<Integer> order=new ArrayList<>();
                if(rec>=0)order.add(rec);
                if(resume>=0)order.add(resume);
                for(int i=0;i<count;i++)if(!order.contains(i))order.add(i);
                for(int start=-1;start<=count+1;start++){
                    int[] visible=MediaWindow.visible(count,start,rec,resume);
                    for(int i=0;i<2;i++){
                        int position=Math.max(0,Math.min(start,count-2))+i;
                        assert visible[i]==(position<count?order.get(position):-1);
                    }
                    windows++;
                }
            }
        }
        System.out.println("Media window checks: "+windows);
    }
}
