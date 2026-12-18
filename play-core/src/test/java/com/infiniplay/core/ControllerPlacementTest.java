package com.infiniplay.core;

import static org.junit.Assert.*;
import java.util.*;
import java.util.stream.Collectors;
import org.junit.Test;

public class ControllerPlacementTest {
  private static Map<String,PadLayout.Control> indexed(List<PadLayout.Control> c) {
    return c.stream().collect(Collectors.toMap(PadLayout.Control::id,v->v));
  }
  @Test public void measuredFaceGeometryRetainsOneScaleInBothOrientations() {
    var art=Map.of("dpad",new ControllerPlacement.Bounds(89,175,167,166),
        "B",new ControllerPlacement.Bounds(665,206,97,97),"A",new ControllerPlacement.Bounds(799,206,96,96));
    for(boolean p:new boolean[]{false,true}) {
      double w=p?400:800,h=p?800:400;
      var fit=indexed(ControllerPlacement.fit(PadLayout.defaults(Console.NES,p),art,w,h,p,false));
      double scale=fit.get("B").size()*Math.min(w,h)/97;
      assertEquals((847-713.5)*scale,(fit.get("A").x()-fit.get("B").x())*w,1e-8);
      assertEquals(96*scale,fit.get("A").size()*Math.min(w,h),1e-8);
      assertTrue(fit.get("dpad").x()<.5);assertTrue(fit.get("A").x()>.5);
    }
  }
  @Test public void everyProfileHasCompleteFiniteControlsInBothOrientationsAndSmallScreens() {
    for(var system:Console.values()) for(boolean p:new boolean[]{false,true}) {
      for(double shortSide:new double[]{320,400,600}) {
        double w=p?shortSide:shortSide*2,h=p?shortSide*2:shortSide;
        var defaults=PadLayout.defaults(system,p);
        var fit=ControllerPlacement.fit(defaults,Map.of(),w,h,p,system.dual());
        assertEquals(indexed(defaults).keySet(),indexed(fit).keySet());
        for(var c:fit) {
          double r=c.size()*Math.min(w,h)/2;
          assertTrue(system+" "+c.id(),c.x()*w-r>=-1e-7 && c.x()*w+r<=w+1e-7);
          assertTrue(system+" "+c.id(),c.y()*h-r>=-1e-7 && c.y()*h+r<=h+1e-7);
          assertEquals(indexed(defaults).get(c.id()).key(),c.key());
        }
      }
    }
  }
  @Test public void decorativeExtentsFitWithoutChangingCapGeometryOrBindings() {
    var caps=Map.of("B",new ControllerPlacement.Bounds(600,200,80,80),"A",new ControllerPlacement.Bounds(720,160,80,80));
    var trim=Map.of("B",new ControllerPlacement.Bounds(570,160,140,170),"A",new ControllerPlacement.Bounds(690,120,140,170));
    for(boolean p:new boolean[]{false,true}) {
      double w=p?360:800,h=p?800:360;
      var fit=indexed(ControllerPlacement.fit(PadLayout.defaults(Console.NES,p),caps,w,h,p,false,h*.5,trim));
      double scale=fit.get("B").size()*Math.min(w,h)/80;
      assertEquals(120*scale,(fit.get("A").x()-fit.get("B").x())*w,1e-8);
      assertEquals(-40*scale,(fit.get("A").y()-fit.get("B").y())*h,1e-8);
      for(String key:List.of("A","B")) {
        var c=fit.get(key);var cap=caps.get(key);var b=trim.get(key);
        double left=c.x()*w+(b.x()-cap.centerX())*scale;
        double top=c.y()*h+(b.y()-cap.centerY())*scale;
        assertTrue(left>=0 && left+b.width()*scale<=w);
        assertTrue(top>=0 && top+b.height()*scale<=h);
      }
    }
  }
  @Test public void dreamcastTriggersAlignDespiteUnequalClusterCounts() {
    for(boolean p:new boolean[]{false,true})for(double edge:new double[]{320,400,600}) {
      double w=p?edge:edge*2,h=p?edge*2:edge;
      var controls=indexed(ControllerPlacement.fit(PadLayout.defaults(Console.DREAMCAST,p),Map.of(),w,h,p,false));
      var l=controls.get("L");var r=controls.get("R");
      assertEquals(l.y(),r.y(),1e-9);
      assertEquals(l.size(),r.size(),1e-9);
      assertEquals(1,l.x()+r.x(),1e-9);
      assertEquals(104,l.key());assertEquals(105,r.key());
    }
  }
  @Test public void keypadsAndDualDirectionClustersAreCoherentGroups() {
    assertEquals("keypad",ControllerPlacement.cluster(PadLayout.defaults(Console.JAGUAR,true).stream().filter(c->c.key()>=2000).findFirst().orElseThrow(),false));
    var ws=PadLayout.defaults(Console.WONDERSWAN,true);
    assertEquals(4,ws.stream().filter(c->ControllerPlacement.cluster(c,false).equals("direction:X")).count());
    assertEquals(4,ws.stream().filter(c->ControllerPlacement.cluster(c,false).equals("direction:Y")).count());
  }
}
