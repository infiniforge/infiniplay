package com.infiniplay.core;
import java.util.*;
/** Core-specific public Libretro controller IDs; emulation stays in the pinned cores. */
public record TouchLightGun(String label,int port,int device) {
  public static final TouchLightGun OFF=new TouchLightGun("Off · controller",-1,1);
  public static boolean supported(Console console,String coreId) {
    return switch(console) {
      case MASTERSYSTEM -> "sms".equals(coreId);
      case MEGADRIVE -> "genesis_plus_gx".equals(coreId);
      case NES -> "fceumm".equals(coreId);
      case SNES -> "snes9x2010".equals(coreId);
      default -> false;
    };
  }
  public static List<TouchLightGun> choices(Console console) {
    return switch(console) {
      case MASTERSYSTEM -> List.of(OFF,new TouchLightGun("Light Phaser",0,260));
      case NES -> List.of(OFF,new TouchLightGun("Zapper",1,258));
      case MEGADRIVE -> List.of(OFF,new TouchLightGun("Menacer",1,516),new TouchLightGun("Justifier",1,772));
      case SNES -> List.of(OFF,new TouchLightGun("Super Scope",1,260),new TouchLightGun("Justifier",1,516));
      default -> List.of(OFF);
    };
  }
  public static double[] aim(ScreenLayout.Rect screen,double x,double y,boolean paired) {
    if(!screen.contains(x,y)) return new double[]{-1,-1};
    double nx=(x-screen.left())/screen.width(),ny=(y-screen.top())/screen.height();
    if(paired) nx=nx<.5?nx*2:(nx-.5)*2;
    return new double[]{Math.min(1,nx),Math.min(1,ny)};
  }
}
