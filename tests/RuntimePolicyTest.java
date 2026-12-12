package com.unvrsl.tv;
public class RuntimePolicyTest {
 static void test(boolean b,String label){if(!b)throw new AssertionError(label);System.out.println("PASS: "+label);}
 public static void main(String[] args){
  test(RuntimePolicy.gear(176,false)&&RuntimePolicy.gear(176,true),"standard gear 176 enabled");
  test(RuntimePolicy.gear(83,true)&&!RuntimePolicy.gear(83,false),"TCL 83 optional");
  for(int n:new int[]{3,4,19,20,21,22,23,66,85})test(!RuntimePolicy.gear(n,true),"unrelated remote key "+n+" not captured");
  test(RuntimePolicy.profile(3,true,256,false)==0&&RuntimePolicy.profile(3,false,128,false)==0,"adaptive low-RAM Turbo");
  test(RuntimePolicy.profile(3,false,256,false)==1&&RuntimePolicy.profile(3,false,256,true)==0,"adaptive slow-frame fallback");
  test(RuntimePolicy.profile(2,true,64,true)==2&&RuntimePolicy.profile(1,true,64,true)==1,"manual profiles respected");
 }
}
