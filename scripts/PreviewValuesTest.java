package com.altvos;
public final class PreviewValuesTest {
    static void check(boolean value,String what){if(!value)throw new AssertionError(what);}
    public static void main(String[] args){
        assert PreviewValues.allowed(true,"grid_slot_3");
        assert !PreviewValues.allowed(true,"grid_slot_4");
        assert PreviewValues.actionAllowed("widget:loadLayout:1");
        assert !PreviewValues.actionAllowed("widget:saveLayout:0");
        PreviewValues p=new PreviewValues();
        check(!p.put(false,"glass",false),"outside staging");
        p.begin();check(p.active(),"begin");
        check(p.put(false,"glass",false),"stage glass");
        check(p.put(true,"clock_size",4),"stage clock size");
        check(!p.put(true,"note","private"),"no note mutation");
        check(!p.put(true,"media_consent",true),"no consent mutation");
        check(!p.put(false,"phoneWall",false),"no wallpaper source mutation");
        check(!p.put(true,"show_unknown",true),"unknown widget rejected");
        check(p.put(true,"show_spotify",true),"visual Spotify placement only");
        check((Boolean)p.get(true,"show_spotify",false),"staged widget visibility");
        p.begin();check((Integer)p.get(true,"clock_size",2)==4,"idempotent begin");
        check(!(Boolean)p.get(false,"glass",true),"staged value");
        check(p.changes(false).size()==1&&p.changes(true).size()==2,"dirty only");
        p.cancel();check(!p.active()&&(Boolean)p.get(false,"glass",true),"cancel reverts");
        check(p.changes(false).isEmpty()&&p.changes(true).isEmpty(),"cancel no residual");
        check(!PreviewValues.actionAllowed("widget:spotify:permission")
                &&!PreviewValues.actionAllowed("widget:mediaConsent")
                &&!PreviewValues.actionAllowed("widget:city")
                &&!PreviewValues.actionAllowed("wall:source")
                &&!PreviewValues.actionAllowed("wall:pick")
                &&!PreviewValues.actionAllowed("vpn:open"),"external actions blocked");
        check(PreviewValues.actionAllowed("widget:inkMode")&&PreviewValues.allowed(true,"widget_ink_mode"),"stage row ink");
        check(PreviewValues.actionAllowed("wall:dim")
                &&PreviewValues.actionAllowed("widget:move:media")
                &&PreviewValues.actionAllowed("widget:show:spotify"),"visual actions supported");
        check(DashboardPolicy.clockSize(-1)==0&&DashboardPolicy.clockSize(99)==4
                &&DashboardPolicy.nextClockSize(0,-1)==0&&DashboardPolicy.nextClockSize(4,1)==4
                &&DashboardPolicy.nextClockSize(2,-1)==1&&DashboardPolicy.nextClockSize(2,1)==3,"clock clamped");
        check(DashboardPolicy.clockPosition(true,true)==0&&DashboardPolicy.clockPosition(true,false)==1&&DashboardPolicy.clockPosition(false,true)==2,"center/right/off");
        check(DashboardPolicy.nextClockPosition(true,true,1)==1&&DashboardPolicy.nextClockPosition(true,false,1)==2&&DashboardPolicy.nextClockPosition(false,false,1)==0,"position cycle");
        check(DashboardPolicy.nextClockPosition(true,true,-1)==2,"reverse position cycle");
        p.begin(); check(p.put(true,"clock_position",3)&&p.put(true,"widget_alignment",2)&&p.put(true,"widget_glass_style",1)&&p.put(true,"wide_news",true),"new visual staging");
        check(!p.put(true,"wide_notes",true)&&!p.put(false,"vpnTileEnabled",true),"nonvisual and unsupported width rejected");
        check(p.changes(true).size()==4 && p.changes(false).isEmpty(),"new stage dirty only");
        check(p.reset()&&p.active()&&p.changes(true).isEmpty(),"reset reverts draft without leaving preview");
        check(p.put(true,"widget_alignment",0),"continue after reset");
        p.cancel(); check(p.changes(true).isEmpty()&&!p.reset(),"new stage cancellation");
        check(PreviewValues.actionAllowed("widget:size:weather") && PreviewValues.actionAllowed("widget:size:notes") && PreviewValues.actionAllowed("widget:align") && PreviewValues.actionAllowed("widget:glassStyle"),"wide scope and native presets");
        p.begin();
        for(String id:DashboardPolicy.IDS){
            check(PreviewValues.actionAllowed("widget:size:"+id),"every widget size actionable");
            check(p.put(true,"widget_size_"+id,2),"compact size staged");
            check(((Integer)p.get(true,"widget_size_"+id,0))==2,"compact size reads draft");
        }
        check(!p.put(true,"widget_size_unknown",1),"unknown widget rejected");
        p.cancel();
        check((Integer)p.get(true,"widget_size_notes",0)==0&&p.changes(true).isEmpty(),"size cancel restores default");
        p.begin();
        check(p.put(true,"clock_position",7)&&p.put(true,"clock_style",8)
                &&p.put(true,"show_clock_date",false),"stage immersive clock/style/date");
        check((Integer)p.get(true,"clock_position",0)==7
                &&(Integer)p.get(true,"clock_style",0)==8
                &&!(Boolean)p.get(true,"show_clock_date",true),"immersive draft values");
        check(PreviewValues.actionAllowed("widget:clockDate"),"date toggle staged");
        p.cancel();check((Integer)p.get(true,"clock_position",0)==0
                &&(Integer)p.get(true,"clock_style",0)==0
                &&(Boolean)p.get(true,"show_clock_date",true),"cancel leaves preferences intact");
        System.out.println("Preview state and clock size assertions passed");
        PreviewValues grid=new PreviewValues();grid.begin();
        assert grid.put(true,"grid_preset",2)&&grid.put(true,"grid_cells","weather=16,rates=10,news=14");
        assert grid.put(true,"grid_legacy","fixture")&&grid.put(true,"grid_custom","fixture");
        assert PreviewValues.actionAllowed("widget:gridPreset");
        assert PreviewValues.actionAllowed("widget:gridX:weather");
        assert PreviewValues.actionAllowed("widget:gridY:news");
        assert PreviewValues.actionAllowed("widget:gridSize:rates");
        assert !PreviewValues.actionAllowed("widget:gridSize:invalid");
        assert !grid.put(true,"grid_secret",1);
        grid.cancel();
        assert grid.changes(true).isEmpty();
    }
}
