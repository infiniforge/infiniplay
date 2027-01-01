package com.infiniplay.core;
import java.util.*;
/** Required machine selection prevents multi-system cores from booting a different console. */
public final class CoreSettings {
  public static final String PCE_LAST_SCANLINE = "pce_fast_last_scanline";
  public static final String SEGA_CD_VIDEO_STANDARD = "genesis_plus_gx_vdp_mode";

  public enum SegaCdVideoStandard {
    AUTO("Auto (BIOS)", "auto"), PAL("PAL (50 Hz)", "50hz"), NTSC("NTSC (60 Hz)", "60hz");

    public final String label;
    public final String option;

    SegaCdVideoStandard(String label, String option) {
      this.label = label;
      this.option = option;
    }
  }

  public static String pceCdLastScanline(boolean trimBottom) {
    return trimBottom ? "232" : "242";
  }

  // Keep the upstream option spelling: JAXE exposes "requency".
  public static final String CHIP8_CPU_FREQUENCY = "jaxe_cpu_requency";

  /** An app-owned ROM marker opts InfiniFarm into an ordinary configurable clock.
   *  Other CHIP-8 games retain their selected core's default timing and quirks. */
  public static Map<String,String> forContent(String id, byte[] header) {
    var base=defaults(id);
    if (!Set.of("jaxe","jaxe_schip","jaxe_xo").contains(id) || header==null || header.length<10
        || (header[0]&0xf0)!=0x10 || (header[9]&0xff)>2) return base;
    byte[] marker={'I','F','A','R','M','8',1};
    for(int i=0;i<marker.length;i++) if(header[2+i]!=marker[i]) return base;
    var options=new HashMap<String,String>(base);
    options.put(CHIP8_CPU_FREQUENCY,"50000");
    return Map.copyOf(options);
  }

  private static Map<String,String> chipQuirks(boolean xo) {
    var options=new HashMap<String,String>();
    String[] names={"0_ram_init","1_8xy6_8xye","2_fx55_fx65","3_bnnn","4_big_sprite_lores","5_00fe_00ff","6_sprite_wrapping","7_collision_enumeration","8_collision_bottom_of_screen","9_disable_undefined_VF_after_logical_OR_AND_XOR"};
    for(int i=0;i<names.length;i++) options.put("jaxe_quirk_"+names[i],(!xo&&i==6 || xo&&i==9)?"enabled":"disabled");
    return Map.copyOf(options);
  }
  public static Map<String, String> defaults(String id) {
    return switch (id) {
      case "vemulator" -> Map.of("enable_flash_write","disabled");
      case "xemu" -> Map.of("xemu_renderer","vulkan");
      case "flycast" -> Map.of("reicast_hle_bios","disabled", "reicast_internal_resolution","640x480", "reicast_vblank_pacing","enabled");
      case "dolphin" -> Map.of("dolphin_renderer","Hardware", "dolphin_libretro_vfs_enabled","enabled");
      // The Wii path uses a Classic Controller profile so standard touch and
      // Android gamepad controls work without requiring a physical Wii Remote.
      case "dolphin_wii" -> Map.of("dolphin_renderer","Hardware", "dolphin_libretro_vfs_enabled","enabled",
          "dolphin_wiimote_default_device", "classic");
      case "opera" -> Map.of("opera_active_devices","1");
      case "beetle_saturn" -> Map.of("beetle_saturn_cdimagecache","disabled");
      case "virtualjaguar" -> Map.of("virtualjaguar_p1_numpad_to_kb","numbers");
      case "jaxe_schip", "jaxe_xo" -> chipQuirks(id.equals("jaxe_xo"));
      case "sg1000" -> Map.of("genesis_plus_gx_system_hw", "sg-1000 II");
      case "sms" -> Map.of("genesis_plus_gx_system_hw", "master system", MasterSystemFm.OPTION, "auto");
      case "gg" -> Map.of("genesis_plus_gx_system_hw", "game gear");
      case "genesis_plus_gx" -> Map.of("genesis_plus_gx_system_hw", "mega drive / genesis");
      case "segacd_us" -> Map.of("genesis_plus_gx_system_hw", "auto", "genesis_plus_gx_region_detect", "ntsc-u");
      case "segacd_eu" -> Map.of("genesis_plus_gx_system_hw", "auto", "genesis_plus_gx_region_detect", "pal");
      case "segacd_jp" -> Map.of("genesis_plus_gx_system_hw", "auto", "genesis_plus_gx_region_detect", "ntsc-j");
      case "picodrive_32x" ->
        Map.of("picodrive_input1", "6 button pad", "picodrive_input2", "6 button pad");
      case "picodrive_sc3000" -> Map.of("picodrive_smstype", "SC-3000",
          "picodrive_input1", "3 button pad", "picodrive_input2", "3 button pad");
      case "pcecd" -> Map.of("pce_fast_cdbios", "System Card 3", "pce_fast_cdimagecache", "disabled",
          PCE_LAST_SCANLINE, pceCdLastScanline(true));
      case "atari5200" -> Map.of("atari800_system", "5200", "atari800_keyboard", "poll");
      case "geolith_aes" -> Map.of("geolith_system_type", "aes");
      case "geolith_mvs" -> Map.of("geolith_system_type", "mvs");
      case "mgba" -> Map.of("mgba_use_bios", "OFF", "mgba_skip_bios", "ON");
      case "ngp", "ngpc" -> Map.of("ngp_language", "english");
      case "wswan", "wswan_color" -> Map.of("wswan_language", "english",
          "wswan_rotate_display", "manual", "wswan_rotate_keymap", "disabled");
      case "virtualboy" ->
        Map.of("vb_3dmode", "anaglyph", "vb_anaglyph_preset", "red & cyan", "vb_color_mode",
            "black & red", "vb_right_analog_to_digital", "On");
      case "mupen64plus_next" -> Map.of("mupen64plus-rdp-plugin", "gliden64", "mupen64plus-rsp-plugin", "hle", "mupen64plus-43screensize", "640x480");
      case "pcsx_rearmed" -> Map.of("pcsx_rearmed_bios", "auto", "pcsx_rearmed_drc", "enabled");
      case "ppsspp" -> Map.of("ppsspp_backend", "opengl", "ppsspp_internal_resolution", "480x272");
      case "desmume" -> Map.of("desmume_screens_layout", "top/bottom", "desmume_screens_gap", "0", "desmume_pointer_type", "touch", "desmume_internal_resolution", "256x192");
      case "melonds" -> Map.of("melonds_screen_layout", "Top/Bottom", "melonds_screen_gap", "0");
      case "citra" -> Map.of("citra_layout_option", "Default Top-Bottom Screen", "citra_resolution_factor", "1x (Native)", "citra_touch_touchscreen", "enabled", "citra_mouse_touchscreen", "disabled", "citra_use_libretro_save_path", "LibRetro Default");
      default -> Map.of();
    };
  }
}
