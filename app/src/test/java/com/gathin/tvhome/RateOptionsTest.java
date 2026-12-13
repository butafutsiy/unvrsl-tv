package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
public class RateOptionsTest {
 @Test public void defaults(){assertEquals("USD,EUR,CNY,TON,BTC,SOL",RateOptions.normalize(""));assertTrue(RateOptions.valid(RateOptions.DEFAULT));}
 @Test public void validates(){assertEquals("BTC,USD",RateOptions.normalize("BTC,INVALID,USD,BTC"));assertFalse(RateOptions.valid("BTC,INVALID"));assertTrue(RateOptions.crypto("TON"));assertFalse(RateOptions.crypto("CNY"));}
}