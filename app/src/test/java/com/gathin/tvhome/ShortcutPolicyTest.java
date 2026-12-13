package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
public class ShortcutPolicyTest {
 @Test public void excludesCoreControls(){for(int key:new int[]{0,3,4,19,20,21,22,23,24,25,26,66,82,164,187})assertFalse(ShortcutPolicy.allowed(key));}
 @Test public void extras(){assertTrue(ShortcutPolicy.allowed(183));assertTrue(ShortcutPolicy.allowed(190));assertTrue(ShortcutPolicy.allowed(4062));assertFalse(ShortcutPolicy.allowed(65536));}
}