package com.infiniplay.core;
/** Monotonic screen-touch idle clock. Held touches never disappear mid-press. */
public final class TouchControlsTimeout {
  public static final long DELAY_MILLIS = 10_000;
  private long lastTouch;
  private int pointers;
  public void touch(long now, int activePointers) {
    if(now < 0 || activePointers < 0) throw new IllegalArgumentException();
    lastTouch=now; pointers=activePointers;
  }
  public long remaining(long now) {
    return pointers>0 ? DELAY_MILLIS : Math.max(0, DELAY_MILLIS-Math.max(0,now-lastTouch));
  }
}
