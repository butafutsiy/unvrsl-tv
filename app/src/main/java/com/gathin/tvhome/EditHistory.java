package com.gathin.tvhome;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Keep only editor-owned deltas. A background refresh must never roll back with a style. */
final class EditHistory {
    static final class Delta {
        final Map<String,Object> before=new LinkedHashMap<>(), after=new LinkedHashMap<>();
        boolean current(Map<String,Object> values){
            for(String key:after.keySet())if(!Objects.equals(after.get(key),values.get(key)))return false;
            return true;
        }
    }
    private final ArrayDeque<Delta> steps=new ArrayDeque<>();
    boolean available(){return !steps.isEmpty();}
    void record(Map<String,Object> old,Map<String,Object> now){
        Delta d=new Delta();
        for(String key:now.keySet())if(!Objects.equals(old.get(key),now.get(key))){
            d.before.put(key,old.get(key));d.after.put(key,now.get(key));
        }
        if(!d.after.isEmpty()){
            steps.addLast(d);if(steps.size()>32)steps.removeFirst();
        }
    }
    Delta undo(Map<String,Object> now){
        Delta d=steps.pollLast();return d!=null&&d.current(now)?d:null;
    }
    static int step(int[] values,int current,int delta){
        if(delta>0){
            for(int value:values)if(value>current)return value;
            return values[values.length-1];
        }
        for(int i=values.length-1;i>=0;i--)if(values[i]<current)return values[i];
        return values[0];
    }
}
