package com.gathin.tvhome;
import org.junit.Test;
import static org.junit.Assert.*;
public class RecentHistoryTest {
 @Test public void order(){assertEquals(java.util.Arrays.asList("a","b","c"),RecentHistory.reorder(java.util.Arrays.asList("b","a","c",""),"a"));}
 @Test public void cap(){java.util.List<String> a=new java.util.ArrayList<>();for(int i=0;i<30;i++)a.add("p"+i);assertEquals(20,RecentHistory.reorder(a,"new").size());}
}