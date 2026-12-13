package com.gathin.tvhome;

import static org.junit.Assert.*;
import org.junit.Test;
import java.util.*;

public class EditHistoryTest {
    @Test public void limitsAndIntermediateValues(){
        int[] values={70,85,100,115};
        assertEquals(70,EditHistory.step(values,70,-1));
        assertEquals(115,EditHistory.step(values,115,1));
        assertEquals(85,EditHistory.step(values,80,1));
        assertEquals(70,EditHistory.step(values,80,-1));
    }
    @Test public void deltaDoesNotRestoreOtherKeys(){
        EditHistory h=new EditHistory();Map<String,Object> a=new HashMap<>();
        a.put("size",null);a.put("layout","cinema");
        Map<String,Object> b=new HashMap<>(a);b.put("size",85);
        h.record(a,b);b.put("layout","horizon");
        EditHistory.Delta d=h.undo(b);assertEquals(1,d.before.size());
        assertTrue(d.before.containsKey("size"));assertNull(d.before.get("size"));
        assertFalse(h.available());
    }
    @Test public void refuseConcurrentOverwrite(){
        EditHistory h=new EditHistory();h.record(Collections.singletonMap("k",1),Collections.singletonMap("k",2));
        assertNull(h.undo(Collections.singletonMap("k",3)));
    }
    @Test public void bounded(){
        EditHistory h=new EditHistory();
        for(int i=1;i<=35;i++)h.record(Collections.singletonMap("k",i-1),Collections.singletonMap("k",i));
        for(int i=35;i>3;i--)assertEquals(i-1,h.undo(Collections.singletonMap("k",i)).before.get("k"));
        assertFalse(h.available());
    }
}
