package com.infiniplay;
/** App-owned JNI helpers available after the host has loaded its native library. */
public final class NativeScreens {
  /** True only after native content and graphics initialization completed. */
  public static native boolean surfaceReady();
  public static native void videoDiagnostics(boolean enabled);
  /** Configure app-private bounded logging before the core starts; no GL-thread wait. */
  public static native void debugLog(String path);
  /** App-owned PCM descriptors, registered before core initialization; null arrays clear the table. */
  public static native void privateReaders(Class<?> reader,String[] paths,long[] lengths);
  public static native void discEvents(Class<?> events);
  public static native void privateFiles(String[] paths,int[] descriptors,long[] lengths);
  public static native void stereo(Class<?> callback, String corePath, float[] rectangle);
  public static native void gun(int port,float x,float y,boolean pressed);
  public static native void resetGuns();
  /** Thread-safe ingress for relative mouse motion and buttons from Android input events. */
  public static native void mouse(int port,int dx,int dy,int buttons,int wheel);
  public static native void resetMouse();
  /** Touch frame commands execute on the same thread as the Libretro core. */
  public static native void touchButton(int slot, int key, boolean held, boolean latched, int rate, boolean cancelTap);
  public static native void touchPad(int pad, float x, float y, boolean fourWay);
  public static native void resetTouchInput();
  /** Snapshot of pressed scheduled touch buttons, safe to read from the UI thread. */
  public static native long buttonPressMask();
  /** Completed retro_run calls, including batched frames. */
  public static native long emulatedFrames();
  public static native boolean vmuConnect(String corePath);
  public static native void vmuClose();
  public static native byte[] vmuLcd();
  public static native byte[] vmuCard();
  /** Fresh video, duplicates, emulated nanoseconds, core calls, target millihertz, generated-audio nanoseconds and samples. */
  public static native long[] frameStats();
  /** Snapshot of the fire-rate rings, safe to read from the UI thread. */
  public static native long fireRateMask();
  public static native long directionMask();
  public static native int detectGun(String corePath);
  public static native void set(float[] rectangles);
  public static native void setN64Deinterlace(boolean enabled);
  public static native void key(int port, int code, boolean pressed);
  public static native int[] media(int command, int index);
}
