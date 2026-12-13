package com.infiniplay.core;

/** Master System paddle profile exposed by the bundled Genesis Plus GX core. */
public final class TouchPaddle {
  public static final int PORT = 0;
  public static final int DEVICE = 261; // RETRO_DEVICE_SUBCLASS(RETRO_DEVICE_ANALOG, 0)

  private TouchPaddle() {}

  public static boolean supported(Console console, String coreId) {
    return console == Console.MASTERSYSTEM && "sms".equals(coreId);
  }
}
