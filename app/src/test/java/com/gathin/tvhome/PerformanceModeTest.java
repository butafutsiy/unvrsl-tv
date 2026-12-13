package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
public class PerformanceModeTest {
 @Test public void resolution(){assertArrayEquals(new int[]{1920,1080},PerformanceMode.limit(3840,2160,true));assertArrayEquals(new int[]{1280,720},PerformanceMode.limit(1280,720,true));assertArrayEquals(new int[]{3840,2160},PerformanceMode.limit(3840,2160,false));}
 @Test public void phoneRoutes(){assertTrue(PhoneRequestRules.postPath("/apps"));assertTrue(PhoneRequestRules.postPath("/launch"));assertFalse(PhoneRequestRules.length("/launch",256));assertFalse(PhoneRequestRules.postPath("/uninstall"));}
}