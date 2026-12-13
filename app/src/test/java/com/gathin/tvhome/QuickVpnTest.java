package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
public class QuickVpnTest {
 @Test public void clients(){assertEquals("happ",QuickVpn.kind("su.happ.proxyutility"));assertEquals("happ",QuickVpn.kind("com.happproxy"));assertEquals("v2ray",QuickVpn.kind("com.v2ray.ang"));assertEquals("",QuickVpn.kind("unknown"));}
 @Test public void tunnel(){assertTrue(QuickVpn.tunnel("Home-1"));assertFalse(QuickVpn.tunnel(""));assertFalse(QuickVpn.tunnel("../bad/path"));}
}