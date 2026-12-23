package com.unvrsl.tv.tvos;
public class AtelierStateTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args) {
        AtelierState s=new AtelierState(false);check(s.screen==AtelierState.Screen.WELCOME);check(!s.back());
        s=new AtelierState(true);check(s.screen==AtelierState.Screen.HOME);check(!s.back());
        s.open(AtelierState.Screen.SETTINGS);s.group=2;s.detail=true;
        check(s.back()&&!s.detail&&s.group==2&&s.screen==AtelierState.Screen.SETTINGS);
        check(s.back()&&s.screen==AtelierState.Screen.HOME);check(!s.back());
        s.open(AtelierState.Screen.APPS);check(s.back()&&s.screen==AtelierState.Screen.HOME);
        check(AtelierState.limit(-1,0,2)==0&&AtelierState.limit(2,0,2)==2&&AtelierState.limit(9,0,2)==2);
        System.out.println("PASS: onboarding / returning / settings detail / Back / apps / corrupt palette");
    }
}
