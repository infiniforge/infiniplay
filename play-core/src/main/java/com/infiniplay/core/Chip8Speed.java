package com.infiniplay.core;
import java.util.*;
/** CPU instructions per second. Architecture timers do not follow this clock. */
public final class Chip8Speed {
  private Chip8Speed() {}
  public static final int MIN=60, MAX=500000, STEPS=1000;
  public static boolean supported(String core) { return Set.of("jaxe","jaxe_schip","jaxe_xo","cadmium_mega").contains(core); }
  public static String option(String core) { return core.equals("cadmium_mega") ? "infiniplay_mega_ips" : CoreSettings.CHIP8_CPU_FREQUENCY; }
  public static String autoOption(String core) { return core.equals("cadmium_mega") ? "infiniplay_mega_auto" : "infiniplay_chip8_auto"; }
  public static int clamp(int ips) { return Math.max(MIN,Math.min(MAX,ips)); }
  public static int fromProgress(int position) {
    return clamp((int)Math.round(MIN*Math.pow((double)MAX/MIN,Math.max(0,Math.min(STEPS,position))/(double)STEPS)));
  }
  public static int toProgress(int ips) { return (int)Math.round(STEPS*Math.log((double)clamp(ips)/MIN)/Math.log((double)MAX/MIN)); }
  public static int defaultRate(String core, byte[] header) {
    if(core.equals("cadmium_mega")) return MAX;
    return Integer.parseInt(CoreSettings.forContent(core,header).getOrDefault(option(core),"1000"));
  }
  public static String label(int ips) { return String.format(Locale.ROOT,"%,d instructions/s",clamp(ips)); }
}
