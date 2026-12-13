package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
public class PhoneInputTest {
 @Test public void routes(){assertTrue(PhoneRequestRules.postPath("/text"));assertTrue(PhoneRequestRules.postPath("/clipboard"));assertTrue(PhoneRequestRules.postPath("/network-health"));assertFalse(PhoneRequestRules.length("/text",8193));}
}