package com.infiniplay.core;
import org.junit.Test;
import static org.junit.Assert.*;

public class StereoScreenLayoutTest {
  @Test public void controlsFitBelowStereoScreensInBothOrientations() {
    for (Console system : new Console[]{Console.VIRTUALBOY, Console.MASTERSYSTEM, Console.NES}) {
      for (double[] size : new double[][]{{2400,1080},{1080,2400},{800,360}}) {
        double footer = system == Console.NES ? 140 : 90;
        var screen = ScreenLayout.fitWithFooter(system,size[0],size[1],size[1]>size[0],0,footer).get(0).destination();
        assertTrue(screen.bottom()+footer <= size[1]);
        assertTrue(screen.left()>=0 && screen.right()<=size[0]);
        assertEquals(system.aspect,screen.width()/screen.height(),.00001);
      }
    }
  }
  @Test public void ordinaryScreensKeepTheirExistingLayout() {
    assertEquals(ScreenLayout.fit(Console.NES,2400,1080,false,0),
        ScreenLayout.fitWithFooter(Console.NES,2400,1080,false,0,0));
  }
}
