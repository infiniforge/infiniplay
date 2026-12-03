package com.infiniplay.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class TouchControlsTimeoutTest {
  @Test public void hidesTenSecondsAfterTheLastTouch() {
    var clock=new TouchControlsTimeout();clock.touch(100,0);
    assertEquals(1,clock.remaining(10099));assertEquals(0,clock.remaining(10100));
    clock.touch(10200,0);assertEquals(10000,clock.remaining(10200));
  }
  @Test public void heldButtonsStayVisibleAndReleaseRestartsTheDeadline() {
    var clock=new TouchControlsTimeout();clock.touch(100,2);
    assertEquals(10000,clock.remaining(50100));
    clock.touch(50200,1);assertEquals(10000,clock.remaining(90200));
    clock.touch(90300,0);assertEquals(10000,clock.remaining(90300));assertEquals(0,clock.remaining(100300));
  }
}
