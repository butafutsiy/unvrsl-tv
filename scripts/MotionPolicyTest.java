package com.altvos;
public final class MotionPolicyTest {
    private static void check(boolean value,String what){if(!value)throw new AssertionError(what);}
    public static void main(String[] args){
        check(MotionPolicy.defaultValue(MotionPolicy.LABELS)==1&&MotionPolicy.defaultValue(MotionPolicy.ZOOM)==2,
                "compatibility: focused labels and gentle zoom");
        check(MotionPolicy.value(MotionPolicy.ZOOM,99)==2&&MotionPolicy.value(MotionPolicy.AVATAR,-1)==0,
                "invalid saved values bounded");
        for(String action:new String[]{"motion:icons","motion:dockGap","motion:dockSize","motion:dockOffset","motion:labels","motion:scale","motion:mode","motion:quality","motion:avatar","motion:shape"}){
            String key=MotionPolicy.key(action);
            check(MotionPolicy.actionAllowed(action)&&MotionPolicy.allowed(key),"action/allowlist "+action);
            for (int i=0;i<50;i++){
                int next=MotionPolicy.next(key,i,1);
                check(!MotionPolicy.label(key,next).isEmpty(),"bounded display label");
                check(MotionPolicy.next(key,next,-1)==MotionPolicy.value(key,i),"reverse cycle "+key);
            }
        }
        check(!MotionPolicy.actionAllowed("motion:avatarReset")&&!MotionPolicy.actionAllowed("motion:unknown"),"side-effect not visual preview");
        for(int l=0;l<=2;l++)for(int z=0;z<=4;z++)for(int m=0;m<=1;m++)for(int a=0;a<=6;a++)for(int s=0;s<=1;s++){
            int flags=MotionPolicy.snapshot(l,z,m,a,s);
            check((flags&3)==l&&((flags>>2)&7)==z&&((flags>>5)&1)==m&&((flags>>6)&7)==a&&((flags>>9)&1)==s,"dedicated JNI flag layout");
        }
        for(int size=0;size<3;size++)for(int gap=0;gap<3;gap++)for(int offset=0;offset<3;offset++){
            int flags=MotionPolicy.dockFlags(size,gap,offset);
            check((flags&1023)==0&&((flags>>10)&3)==size&&((flags>>12)&3)==gap&&((flags>>14)&3)==offset,"dock preferences");
        }
        check(MotionPolicy.qualityFlags(0,true)==(1<<19)&&MotionPolicy.qualityFlags(0,false)==0,"auto device budget");
        check(MotionPolicy.qualityFlags(1,false)==(1<<19)&&MotionPolicy.qualityFlags(2,true)==0,"manual graphics overrides");
        check(MotionPolicy.qualityFlags(99,true)==(1<<19),"invalid quality falls back to auto");
        PreviewValues p=new PreviewValues();p.begin();
        check(PreviewValues.actionAllowed("motion:quality")&&p.put(false,MotionPolicy.QUALITY,1),"quality preview");
        check(PreviewValues.allowed(false,MotionPolicy.LABELS)&&PreviewValues.actionAllowed("motion:labels"),"transactional motion action");
        check(p.put(false,MotionPolicy.LABELS,2)&&p.put(false,MotionPolicy.AVATAR,4),"transaction stages choices");
        check((int)p.get(false,MotionPolicy.LABELS,1)==2 && (int)p.get(false,MotionPolicy.AVATAR,0)==4,"draft values");
        check(!PreviewValues.actionAllowed("motion:avatarReset")&&!p.put(false,"phone-avatar.jpg",true),"photo delete/import forbidden in preview");
        p.cancel();
        check((int)p.get(false,MotionPolicy.QUALITY,0)==0,"quality cancel");
        check((int)p.get(false,MotionPolicy.LABELS,1)==1&&(int)p.get(false,MotionPolicy.AVATAR,0)==0&&p.changes(false).isEmpty(),"Cancel preserves photo and labels");
        System.out.println("Motion/labels/avatar snapshot and preview assertions passed");
    }
}
