package com.infiniplay.core;

/** Genesis Plus GX Mega Mouse controller profile. */
public final class TouchMouse {
  public static final int PORT = 0;
  public static final int DEVICE = 2; // RETRO_DEVICE_MOUSE

  private TouchMouse() {}

  public static boolean supported(Console console, String coreId) {
    return (console == Console.MEGADRIVE && "genesis_plus_gx".equals(coreId))
        || (console == Console.SEGACD && ("segacd_us".equals(coreId)
            || "segacd_eu".equals(coreId) || "segacd_jp".equals(coreId)));
  }
}
