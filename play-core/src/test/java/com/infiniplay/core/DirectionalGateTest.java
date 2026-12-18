package com.infiniplay.core;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Random;

public class DirectionalGateTest {
  @Test public void fourWayHasExactlyOneCardinalAcrossEveryAngleWithAndWithoutPwm() {
    for(boolean pwm:new boolean[]{false,true}) {
      var gate=new DirectionalGate();var config=DirectionalGate.Config.standard(true);
      for(double angle=-720;angle<720;angle+=.125) {
        var result=gate.evaluate(config,Math.cos(Math.toRadians(angle)),Math.sin(Math.toRadians(angle)),pwm,100,TouchController.Curve.LINEAR);
        assertTrue(result.sector()%2==0);
        assertTrue((result.x()==0) != (result.y()==0));
      }
    }
  }
  @Test public void standardSectorCentersAndBoundariesAndDeadZone() {
    var gate=new DirectionalGate();var config=DirectionalGate.Config.standard(false).tuning(.2,0,true);
    for(int i=0;i<8;i++) {
      var r=gate.evaluate(config,Math.cos(i*Math.PI/4),Math.sin(i*Math.PI/4),false,100,TouchController.Curve.LINEAR);
      assertEquals(i,r.sector());assertEquals(DirectionalGate.X[i],r.x(),0);assertEquals(DirectionalGate.Y[i],r.y(),0);
    }
    assertEquals(-1,gate.evaluate(config,.1,.1,false,100,TouchController.Curve.LINEAR).sector());
    assertEquals(-1,gate.evaluate(config,Double.NaN,0,false,100,TouchController.Curve.LINEAR).sector());
  }
  @Test public void hysteresisHoldsPreviousUntilOutsideMargin() {
    var gate=new DirectionalGate();var config=DirectionalGate.Config.standard(false);
    gate.evaluate(config,1,0,false,100,TouchController.Curve.LINEAR);
    assertEquals(0,at(gate,config,24).sector());assertEquals(1,at(gate,config,27).sector());
    assertEquals(1,at(gate,config,21).sector());assertEquals(0,at(gate,config,18).sector());
  }
  private DirectionalGate.Result at(DirectionalGate g,DirectionalGate.Config c,double degrees) {
    return g.evaluate(c,Math.cos(Math.toRadians(degrees)),Math.sin(Math.toRadians(degrees)),false,100,TouchController.Curve.LINEAR);
  }
  @Test public void arbitraryDividerEditsAlwaysPartitionAndAllowZeroDiagonals() {
    for(boolean four:new boolean[]{false,true}) {
      var c=DirectionalGate.Config.standard(four).tuning(.12,0,false);
      var random=new Random(4);
      for(int n=0;n<2000;n++) {
        c=c.moveBoundary(random.nextInt(8),random.nextDouble()*300-150);
        double sum=0;for(double w:c.widths()){assertTrue(w>=0);sum+=w;}assertEquals(360,sum,1e-8);
        var gate=new DirectionalGate();
        for(int a=0;a<360;a++) {var r=at(gate,c,a+.25);assertTrue(r.sector()>=0);if(four)assertEquals(0,r.sector()%2);}
      }
    }
    var c=DirectionalGate.Config.standard(false).diagonals(0);
    var g=new DirectionalGate();for(int a=0;a<360;a++)assertEquals(0,at(g,c,a).sector()%2);
  }
  @Test public void hysteresisDoesNotSwallowNarrowCustomSectors() {
    var c=new DirectionalGate.Config(true,0,new double[]{357,0,1,0,1,0,1,0},.12,15,false);
    var g=new DirectionalGate();assertEquals(0,at(g,c,0).sector());
    assertEquals(2,at(g,c,357.75).sector());
    assertEquals(4,at(g,c,358.75).sector());
    assertEquals(6,at(g,c,359.75).sector());
  }
  @Test public void symmetryAndImmutableWidths() {
    var c=DirectionalGate.Config.standard(false).moveBoundary(1,10);
    var w=c.widths();for(int i=2;i<8;i++)assertEquals(w[i%2],w[i],0);
    w[0]=0;assertTrue(c.widths()[0]>0);
    var four=DirectionalGate.Config.standard(true).moveBoundary(0,7);
    for(int i=0;i<8;i+=2)assertEquals(90,four.widths()[i],0);
  }
}
