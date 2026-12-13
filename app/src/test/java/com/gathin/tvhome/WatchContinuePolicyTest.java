package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
public class WatchContinuePolicyTest {
 @Test public void progress(){assertEquals(50,WatchContinuePolicy.progress(5000,10000));assertEquals(-1,WatchContinuePolicy.progress(0,100));assertEquals(-1,WatchContinuePolicy.progress(100,100));}
 @Test public void scheme(){assertTrue(WatchContinuePolicy.scheme("https"));assertTrue(WatchContinuePolicy.scheme("plex"));assertFalse(WatchContinuePolicy.scheme("file"));assertFalse(WatchContinuePolicy.scheme("intent"));assertFalse(WatchContinuePolicy.scheme("CONTENT"));}
}