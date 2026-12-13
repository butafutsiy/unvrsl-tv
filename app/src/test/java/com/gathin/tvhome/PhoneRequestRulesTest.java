package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
public class PhoneRequestRulesTest {
 @Test public void restrictRoutes(){assertTrue(PhoneRequestRules.postPath("/settings"));assertFalse(PhoneRequestRules.postPath("/install"));assertFalse(PhoneRequestRules.postPath("/settings?x=1"));}
 @Test public void bounds(){assertTrue(PhoneRequestRules.length("/key",16));assertFalse(PhoneRequestRules.length("/key",17));assertFalse(PhoneRequestRules.length("/profile",129));assertTrue(PhoneRequestRules.length("/settings",8192));assertFalse(PhoneRequestRules.length("/settings",8193));assertFalse(PhoneRequestRules.length("/state",0));}
 @Test public void depthPackRoute(){assertTrue(PhoneRequestRules.postPath("/upload-depth"));assertTrue(PhoneRequestRules.upload("/upload-depth"));assertTrue(PhoneRequestRules.length("/upload-depth",8*1024*1024));assertFalse(PhoneRequestRules.length("/upload-depth",8*1024*1024+1));assertFalse(PhoneRequestRules.length("/upload-depth",0));assertFalse(PhoneRequestRules.postPath("/upload-depth?file=bad"));}
 @Test public void depthGalleryRoutes(){for(String route:new String[]{"/depth-gallery","/depth-apply"}){assertTrue(PhoneRequestRules.postPath(route));assertFalse(PhoneRequestRules.upload(route));assertTrue(PhoneRequestRules.length(route,128));assertFalse(PhoneRequestRules.length(route,129));assertFalse(PhoneRequestRules.length(route,0));assertFalse(PhoneRequestRules.postPath(route+"?id=x"));}}
 @Test public void origin(){String h="192.168.1.3:1234";assertTrue(PhoneRequestRules.origin(h,h,"http://"+h));assertFalse(PhoneRequestRules.origin(h,h,"https://"+h));assertFalse(PhoneRequestRules.origin(h,h,"http://evil.test"));assertFalse(PhoneRequestRules.origin(h,"evil.test","http://"+h));}
 @Test public void commands(){assertTrue(PhoneRequestRules.key("home"));assertFalse(PhoneRequestRules.key("shell"));assertFalse(PhoneRequestRules.key("up\n"));}
}
