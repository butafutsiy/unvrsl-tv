package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
public class ScenePolicyTest {
 @Test public void placement(){assertEquals("left",ScenePolicy.place("studio_left","auto",true));assertEquals("right",ScenePolicy.place("studio_right","auto",true));assertEquals("bottom",ScenePolicy.place("compact","auto",true));assertEquals("hub",ScenePolicy.place("cinema","auto",true));assertEquals("hub",ScenePolicy.place("studio_left","hub",true));assertEquals("off",ScenePolicy.place("studio_left","right",false));}
 @Test public void spotifyPlacement(){assertTrue(java.util.Arrays.asList(ScenePolicy.KEYS).contains("spotify"));assertEquals(ScenePolicy.KEYS.length,ScenePolicy.NAMES.length);assertEquals("off",ScenePolicy.place("cinema","hub",false));assertEquals("bottom",ScenePolicy.place("cinema","bottom",true));}
 @Test public void anchor(){assertEquals("right",ScenePolicy.anchor("studio_left","auto"));assertEquals("left",ScenePolicy.anchor("studio_right","auto"));assertEquals("center",ScenePolicy.anchor("studio_right","center"));}
}
