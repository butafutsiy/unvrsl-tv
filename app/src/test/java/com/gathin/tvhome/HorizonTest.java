package com.gathin.tvhome;

import static org.junit.Assert.*;
import org.junit.Test;

public class HorizonTest {
    @Test public void greetingBoundaries(){
        assertEquals("Доброй ночи",Horizon.greeting(4,""));
        assertEquals("Доброе утро, Семён",Horizon.greeting(5," Семён "));
        assertEquals("Добрый день",Horizon.greeting(12,"  "));
        assertEquals("Добрый вечер",Horizon.greeting(18,""));
        assertEquals("Доброй ночи",Horizon.greeting(23,""));
    }
    @Test public void temperatureAndCondition(){
        assertEquals("−12° Снег",Horizon.brief("−12°C  ·  Иркутск\nСнег"));
        assertEquals("",Horizon.brief("Нет данных"));
    }
    @Test public void controls(){
        assertTrue(PhoneRequestRules.key("forecast"));assertTrue(PhoneRequestRules.key("quick"));
        assertEquals("left",ScenePolicy.anchor("horizon","auto"));
        assertEquals("center",ScenePolicy.anchor("horizon","center"));
    }
}
