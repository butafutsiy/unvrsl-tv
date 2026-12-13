package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
public class DockOptionsTest {
 @Test public void scale(){assertEquals(70,DockOptions.scaled(100,50));assertEquals(80,DockOptions.scaled(100,80));assertEquals(100,DockOptions.scaled(100,120));assertEquals(1,DockOptions.scaled(0,90));}
 @Test public void radius(){assertEquals(25f,DockOptions.radius("capsule",12,50,1),.01f);assertEquals(25f,DockOptions.radius("rounded",12,50,1),.01f);assertEquals(12f,DockOptions.radius("soft",12,50,1),.01f);}
}