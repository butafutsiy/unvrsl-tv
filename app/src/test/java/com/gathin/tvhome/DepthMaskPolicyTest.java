package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
public class DepthMaskPolicyTest {
 @Test public void curve(){int[] p=DepthMaskPolicy.parse("20,30,40,50,60");assertNotNull(p);float[] f=DepthMaskPolicy.interpolate(p);assertEquals(.2f,f[0],.001f);assertEquals(.4f,f[48],.001f);assertEquals(.6f,f[96],.001f);}
 @Test public void rejects(){assertNull(DepthMaskPolicy.parse("0,20,20,20,20"));assertNull(DepthMaskPolicy.parse("20,20"));assertNull(DepthMaskPolicy.parse("a,20,20,20,20"));}
}