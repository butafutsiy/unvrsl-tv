package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
public class HubPolicyTest {
 @Test public void lowerPageRespectsGridAndSingleRow() {
   assertTrue(HubPolicy.canEnter(true,0,10,6,false));
   assertFalse(HubPolicy.canEnter(false,0,10,6,false));
   assertTrue(HubPolicy.canEnter(false,7,10,6,false));
   assertTrue(HubPolicy.canEnter(false,-1,0,6,true));
   assertFalse(HubPolicy.canEnter(true,-1,10,6,false));
 }
 @Test public void profilesAreBounded(){assertEquals(0,HubPolicy.profile(-1));assertEquals(2,HubPolicy.profile(8));}
}
