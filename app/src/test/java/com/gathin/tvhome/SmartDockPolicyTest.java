package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
public class SmartDockPolicyTest {
 @Test public void center(){assertEquals(200,DockDecoration.centerSpace(1000,200,3));assertEquals(0,DockDecoration.centerSpace(1000,200,6));assertEquals(0,DockDecoration.centerSpace(0,200,3));}
 @Test public void inset(){assertEquals(0,DockOptions.insetLimit(-2));assertEquals(32,DockOptions.insetLimit(99));}
}