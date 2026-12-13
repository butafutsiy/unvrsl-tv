package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
public class PhoneTransferRulesTest {
 @Test public void bounds(){assertTrue(PhoneRequestRules.length("/upload-wallpaper",32*1024*1024));assertFalse(PhoneRequestRules.length("/upload-wallpaper",32*1024*1024+1));assertTrue(PhoneRequestRules.length("/upload-apk",128*1024*1024));assertFalse(PhoneRequestRules.length("/upload-apk",128*1024*1024+1));assertFalse(PhoneRequestRules.length("/upload-apk",0));}
 @Test public void routes(){assertTrue(PhoneRequestRules.postPath("/upload-apk"));assertTrue(PhoneRequestRules.upload("/upload-wallpaper"));assertFalse(PhoneRequestRules.postPath("/upload-apk/../"));assertFalse(PhoneRequestRules.upload("/install"));}
}