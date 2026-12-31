package com.altvos;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

public final class DashboardGridTest {
    private static void valid(List<String> ids,Map<String,Integer> cells){
        assert cells!=null && cells.size()==ids.size();
        int used=0;
        for(String id:ids){
            int cell=cells.get(id);
            assert DashboardGrid.valid(cell);
            int next=DashboardGrid.occupied(cell);
            assert next!=0 && (used&next)==0 : cells;
            used|=next;
        }
    }
    public static void main(String[] args){
        assert DashboardGrid.preset(-1)==0 && DashboardGrid.preset(6)==0;
        assert DashboardGrid.nextPreset(5,1)==0 && DashboardGrid.nextPreset(0,-1)==5;
        List<String> info=Arrays.asList("weather","rates","news");
        // Moving news to bottom left forces both other cards to relocate.
        String reflow=DashboardGrid.moveTo(info,"weather=16,rates=10,news=6,notes=7","news",4);
        assert reflow!=null;
        valid(info,DashboardGrid.resolve(info,reflow));
        assert DashboardGrid.parse(reflow).get("notes")==7;
        assert DashboardGrid.parse(reflow).get("news")==4;
        assert DashboardGrid.moveTo(info,reflow,"vpn",1)==null;
        assert DashboardGrid.moveTo(info,reflow,"news",39)==null;
        String raw=DashboardGrid.presetCells(2);
        Map<String,Integer> initial=DashboardGrid.resolve(info,raw);
        valid(info,initial);
        assert DashboardGrid.height(initial.get("weather"))==2;
        assert DashboardGrid.width(initial.get("weather"))==2;
        assert DashboardGrid.y(initial.get("rates"))==0;
        assert DashboardGrid.y(initial.get("news"))==1;
        String wide=DashboardGrid.edit(info,raw,"weather","size",1);
        assert wide!=null;
        Map<String,Integer> enlarged=DashboardGrid.resolve(info,wide);
        valid(info,enlarged);
        assert DashboardGrid.width(enlarged.get("weather"))==4 && DashboardGrid.height(enlarged.get("weather"))==1;
        assert DashboardGrid.y(enlarged.get("rates"))==1 && DashboardGrid.y(enlarged.get("news"))==1;
        String small=DashboardGrid.edit(info,wide,"weather","size",1);
        assert small!=null && DashboardGrid.kind(DashboardGrid.resolve(info,small).get("weather"))==0;
        String moved=DashboardGrid.edit(info,small,"weather","x",1);
        assert moved!=null;
        assert DashboardGrid.x(DashboardGrid.resolve(info,moved).get("weather"))==1;
        assert DashboardGrid.edit(info,moved,"weather","x",1)!=null;
        String down=DashboardGrid.edit(info,moved,"weather","y",1);
        assert "weather=5,rates=8,news=14".equals(down) : down;
        valid(info,DashboardGrid.resolve(info,down));
        String restored=DashboardGrid.edit(info,down,"weather","y",-1);
        assert "weather=1,rates=10,news=14".equals(restored) : restored;
        // The desktop widget layout fills the two rows with five distinct cards.
        List<String> desktop=Arrays.asList("spotify","vpn","rates","notes","weather");
        String desktopCells="spotify=16,vpn=2,rates=3,notes=6,weather=7";
        assert DashboardGrid.packed(desktop,desktopCells).length==5;
        Map<String,Integer> layout=DashboardGrid.resolve(desktop,desktopCells);
        valid(desktop,layout);
        assert DashboardGrid.kind(layout.get("spotify"))==2;
        String smaller=DashboardGrid.resize(desktop,desktopCells,"spotify",1);
        assert smaller!=null;
        valid(desktop,DashboardGrid.resolve(desktop,smaller));
        assert DashboardGrid.resize(desktop,desktopCells,"weather",2)==null;
        // A solitary widget can use absolutely every documented shape.
        List<String> only=Arrays.asList("notes");
        String single="";
        for(int kind=1;kind<=5;kind++){
            single=DashboardGrid.edit(only,single,"notes","size",1);
            assert DashboardGrid.kind(DashboardGrid.resolve(only,single).get("notes"))==kind%5;
        }
        // Every enabled subset, deliberately corrupt/overlapping persisted
        // layouts, then every possible edit: never lose or overlap a card.
        java.util.List<String> calendar=Arrays.asList("calendar","notes","media");
        valid(calendar,DashboardGrid.resolve(calendar,"calendar=16,notes=2,media=3"));
        assert DashboardGrid.kind(DashboardGrid.resolve(calendar,"calendar=16,notes=2,media=3").get("calendar"))==2;
        String[] ids={"notes","weather","rates","news","vpn","spotify","media","calendar"};
        Random random=new Random(35);
        int checks=0;
        for(int mask=1;mask<(1<<ids.length);mask++){
            List<String> enabled=new ArrayList<>();
            for(int i=0;i<ids.length;i++) if((mask&(1<<i))!=0)enabled.add(ids[i]);
            if(enabled.size()>4)continue;
            for(int attempt=0;attempt<30;attempt++){
                StringBuilder arbitrary=new StringBuilder("unknown=5");
                for(String id:ids)arbitrary.append(",").append(id).append("=").append(random.nextInt(64)-10);
                Map<String,Integer> resolved=DashboardGrid.resolve(enabled,arbitrary.toString());
                valid(enabled,resolved);
                String canonical=DashboardGrid.encode(resolved);
                assert DashboardGrid.resolve(enabled,canonical).equals(resolved);
                for(String id:enabled)for(String axis:new String[]{"x","y","size"})for(int delta:new int[]{-1,1}){
                    String next=DashboardGrid.edit(enabled,canonical,id,axis,delta);
                    if(next!=null){
                        Map<String,Integer> updated=DashboardGrid.resolve(enabled,next);
                        valid(enabled,updated);
                        for(String other:enabled)if(!other.equals(id))
                            assert DashboardGrid.kind(updated.get(other))==DashboardGrid.kind(resolved.get(other));
                        checks++;
                    }
                }
            }
        }
        // The compact editor can open a true grid without dropping providers.
        List<String> pair=Arrays.asList("notes","rates");
        Map<String,Integer> mediumPair=Map.of("notes",1,"rates",1);
        String converted=DashboardGrid.fromRow(pair,mediumPair);
        Map<String,Integer> convertedPair=DashboardGrid.resolve(pair,converted);
        valid(pair,convertedPair);
        assert DashboardGrid.kind(convertedPair.get("notes"))==1;
        assert DashboardGrid.kind(convertedPair.get("rates"))==1;
        assert DashboardGrid.x(convertedPair.get("rates"))==2;
        String pairMoved=DashboardGrid.edit(pair,converted,"notes","y",1);
        assert pairMoved!=null;
        assert DashboardGrid.y(DashboardGrid.parse(pairMoved).get("notes"))==1;
        List<String> crowded=Arrays.asList("notes","rates","weather","vpn","news");
        for(int mask=0;mask<243;mask++){
            Map<String,Integer> desired=new java.util.LinkedHashMap<>();
            int value=mask;
            for(String id:crowded){desired.put(id,value%3);value/=3;}
            String grid=DashboardGrid.fromRow(crowded,desired);
            valid(crowded,DashboardGrid.resolve(crowded,grid));
        }
        assert DashboardGrid.copyName("  Утро   2027 🚀 ").equals("Утро 2027");
        assert DashboardGrid.copyName("\nДом-1").equals("Дом-1");
        assert DashboardGrid.copyName("123456789012345678901234567890").length()==24;
        assert DashboardGrid.copyName(null).isEmpty();
        // Hidden card position is retained when the actual visible set changes.
        String withHidden=small+",notes=3";
        String changed=DashboardGrid.edit(info,withHidden,"weather","x",1);
        assert changed!=null&&DashboardGrid.parse(changed).get("notes")==3;
        assert DashboardGrid.parse("weather=999,news=-1,weather=0,weather=2").get("weather")==0;
        System.out.println("DashboardGridTest: "+checks+" non-overlapping validated edits; size/presets/hide preserved");
    }
}
