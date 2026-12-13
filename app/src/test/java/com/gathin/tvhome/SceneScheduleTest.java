package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
public class SceneScheduleTest {
 @Test public void overnight(){assertTrue(SceneSchedule.night(0,420,1320));assertTrue(SceneSchedule.night(1320,420,1320));assertFalse(SceneSchedule.night(420,420,1320));assertFalse(SceneSchedule.night(720,420,1320));}
 @Test public void inverted(){assertTrue(SceneSchedule.night(600,1200,360));assertFalse(SceneSchedule.night(100,1200,360));assertFalse(SceneSchedule.night(100,420,420));}
}