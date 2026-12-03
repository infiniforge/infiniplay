package com.infiniplay;
/** Call on the Libretro GL thread, after the host has loaded its native library. */
public final class NativeScreens {
  public static native void stereo(Class<?> callback, String corePath, float[] rectangle);
  public static native void gun(int port,float x,float y,boolean pressed);
  public static native void resetGuns();
  public static native int detectGun(String corePath);
  public static native void set(float[] rectangles);
  public static native void setN64Deinterlace(boolean enabled);
  public static native void key(int port, int code, boolean pressed);
  public static native int[] media(int command, int index);
}
