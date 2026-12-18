package com.infiniplay.core;

import java.util.Arrays;

/** Clockwise screen-space sectors: E, SE, S, SW, W, NW, N, NE. */
public final class DirectionalGate {
  public static final int[] X = {1,1,0,-1,-1,-1,0,1};
  public static final int[] Y = {0,1,1,1,0,-1,-1,-1};
  public static final String[] LABELS = {"Right","Down-right","Down","Down-left","Left","Up-left","Up","Up-right"};
  public record Config(boolean fourWay, double offset, double[] widths, double deadZone,
                       double hysteresis, boolean symmetry) {
    public Config {
      widths = widths.clone();
      if (widths.length != 8 || !Double.isFinite(offset + deadZone + hysteresis)) throw new IllegalArgumentException();
      double sum = 0;
      for (int i=0;i<8;i++) {
        if (!Double.isFinite(widths[i]) || widths[i]<0 || (fourWay && i%2==1 && widths[i]!=0)) throw new IllegalArgumentException();
        if (i%2==0 && widths[i]<1) throw new IllegalArgumentException("Cardinal sector must remain usable");
        sum += widths[i];
      }
      if (Math.abs(sum-360)>1e-6) throw new IllegalArgumentException("Sectors must partition 360 degrees");
      deadZone=Math.max(0,Math.min(.45,deadZone));
      hysteresis=Math.max(0,Math.min(15,hysteresis));
      offset=normalize(offset);
    }
    @Override public double[] widths() { return widths.clone(); }
    public static Config standard(boolean fourWay) {
      return new Config(fourWay, fourWay?-45:-22.5,
          fourWay?new double[]{90,0,90,0,90,0,90,0}:new double[]{45,45,45,45,45,45,45,45},.12,3,true);
    }
    public Config tuning(double dead, double hysteresis, boolean symmetric) {
      Config c = new Config(fourWay,offset,widths,dead,hysteresis,symmetric);
      return symmetric ? c.diagonals((widths[1]+widths[3]+widths[5]+widths[7])/4) : c;
    }
    public Config diagonals(double degrees) {
      double d = fourWay?0:Math.max(0,Math.min(89,degrees));
      return new Config(fourWay,-(90-d)/2,new double[]{90-d,d,90-d,d,90-d,d,90-d,d},deadZone,hysteresis,symmetry);
    }
    public double boundary(int index) {
      double a=offset;
      for(int i=0;i<index;i++) a+=widths[i];
      return a;
    }
    /** Move divider i; adjacent widths exchange area, never leaving holes or overlap. */
    public Config moveBoundary(int index, double delta) {
      if (!Double.isFinite(delta)) return this;
      int step=fourWay?2:1;
      if(fourWay) index=(index/2)*2;
      int[] indices=symmetry?new int[]{index,(index+2)%8,(index+4)%8,(index+6)%8}:new int[]{index};
      double min=-360,max=360;
      for(int i:indices) {
        int p=(i-step+8)%8;
        min=Math.max(min,(p%2==0?1:0)-widths[p]);
        max=Math.min(max,widths[i]-(i%2==0?1:0));
      }
      delta=Math.max(min,Math.min(max,delta));
      double[] next=widths.clone();
      for(int i:indices) {next[(i-step+8)%8]+=delta; next[i]-=delta;}
      // Symmetric four-way divider edits rotate the entire cross.
      if(fourWay && symmetry) return new Config(true,offset+delta,widths,deadZone,hysteresis,true);
      double nextOffset=offset+(Arrays.stream(indices).anyMatch(i->i==0)?delta:0);
      return new Config(fourWay,nextOffset,next,deadZone,hysteresis,symmetry);
    }
  }
  public record Result(int sector, float x, float y) {}
  private int previous=-1;
  public void reset() { previous=-1; }
  public Result evaluate(Config c,double x,double y,boolean pwm,int sensitivity,TouchController.Curve curve) {
    double radius=Math.hypot(x,y);
    if(!Double.isFinite(radius) || radius<=c.deadZone()) {reset();return new Result(-1,0,0);}
    double angle=normalize(Math.toDegrees(Math.atan2(y,x)));
    double[] widths=c.widths();
    int chosen=-1;
    if(previous>=0 && widths[previous]>0) {
      int left=(previous+7)%8,right=(previous+1)%8;
      while(widths[left]==0)left=(left+7)%8;
      while(widths[right]==0)right=(right+1)%8;
      double margin=Math.min(c.hysteresis(),Math.min(widths[left],widths[right])/2);
      double from=normalize(angle-c.boundary(previous)+margin);
      if(from<widths[previous]+2*margin) chosen=previous;
    }
    if(chosen<0) {
      double from=normalize(angle-c.offset()); double edge=0;
      for(int i=0;i<8;i++) {edge+=widths[i];if(widths[i]>0 && from<edge) {chosen=i;break;}}
    }
    if(chosen<0) chosen=0;
    previous=chosen;
    double scale=pwm?curve.apply(Math.min(1,Math.max(0,(radius-c.deadZone())/(1-c.deadZone())*sensitivity/100.0))):1;
    // Angular classification is complete before modulation: 4-way can never retain a second axis.
    return new Result(chosen,(float)(X[chosen]*scale),(float)(Y[chosen]*scale));
  }
  public static double normalize(double angle) { return ((angle%360)+360)%360; }
}
