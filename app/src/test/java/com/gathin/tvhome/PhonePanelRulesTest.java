package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
public class PhonePanelRulesTest {
 @Test public void routes(){assertTrue(PhoneRequestRules.postPath("/order"));assertTrue(PhoneRequestRules.postPath("/preview"));assertTrue(PhoneRequestRules.postPath("/status"));assertFalse(PhoneRequestRules.length("/order",65537));assertFalse(PhoneRequestRules.length("/preview",129));assertTrue(PhoneRequestRules.volume("mute"));assertFalse(PhoneRequestRules.volume("home"));}
}