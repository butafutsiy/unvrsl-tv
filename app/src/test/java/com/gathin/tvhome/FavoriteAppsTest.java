package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
public class FavoriteAppsTest {
 @Test public void initial(){Set<String> apps=new HashSet<>(Arrays.asList("a","b","c"));assertEquals(Collections.singleton("b"),FavoriteApps.initial(Arrays.asList("b","x"),apps,Collections.emptySet(),Collections.emptySet(),2));}
 @Test public void fallback(){Set<String> apps=new HashSet<>(Arrays.asList("a","b","c"));assertEquals(new HashSet<>(Arrays.asList("b","c")),FavoriteApps.initial(Collections.emptyList(),apps,Collections.emptySet(),Collections.singleton("a"),2));}
 @Test public void removedWins(){assertEquals(Collections.singleton("b"),FavoriteApps.merge(Collections.singleton("a"),new HashSet<>(Arrays.asList("a","b")),Collections.singleton("a")));}
 @Test public void noExtraDefaultsForExplicitChoices(){assertTrue(FavoriteApps.initial(Collections.emptyList(),Collections.singleton("a"),Collections.singleton("b"),Collections.emptySet(),6).isEmpty());}
}