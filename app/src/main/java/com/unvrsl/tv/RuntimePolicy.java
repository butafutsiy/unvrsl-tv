package com.unvrsl.tv;
/** Pure policies, exercised without an Android runtime. Android keycodes: SETTINGS=176, NOTIFICATION=83. */
final class RuntimePolicy {
    static boolean gear(int code,boolean map83){return code==176||(map83&&code==83);}
    static int profile(int chosen,boolean lowRam,int heapMb,boolean slow){if(chosen==3)return lowRam||heapMb<=128||slow?0:1;return Math.max(0,Math.min(2,chosen));}
}
