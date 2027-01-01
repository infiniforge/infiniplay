package com.infiniplay.core;

import java.util.Locale;

/** Unambiguous cartridge extensions override the import selection, including older library entries. */
public final class MediaSystem {
  private MediaSystem() {}

  /** Null means ambiguous content: request a system once rather than guessing a core. */
  public static Console identify(String filename, byte[] header) {
    Console extension = fromFilename(filename, null);
    // Pocket Color cartridges are also commonly distributed with the .ngp suffix.
    if (extension == Console.NGP && header.length >= 0x24 && (header[0x23] & 255) == 0x10)
      return Console.NGPC;
    if (extension != null) return extension;
    if(filename.toLowerCase(Locale.ROOT).endsWith(".nrg")) return null; // Disc wrapper is shared by multiple systems.
    if (header.length >= 8 && new String(header, 0, 8, java.nio.charset.StandardCharsets.US_ASCII).equals("PS-X EXE")) return Console.PSX;
    if (header.length >= 4 && header[0]=='N' && header[1]=='E' && header[2]=='S' && header[3]==0x1a) return Console.NES;
    if (header.length >= 4 && header[0]=='F' && header[1]=='D' && header[2]=='S' && header[3]==0x1a) return Console.FDS;
    if (header.length >= 260 && header[256]=='S' && header[257]=='E' && header[258]=='G' && header[259]=='A') return Console.MEGADRIVE;
    return null;
  }

  /** A raw track is not a complete disc layout and some cores mistake it for a cartridge. */
  public static boolean needsDiscManifest(Console system, String filename) {
    String ext=filename.substring(filename.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
    return java.util.Set.of(Console.PCECD,Console.SEGACD).contains(system)
        && (java.util.Set.of("bin","img").contains(ext) || (system==Console.PCECD && ext.equals("iso")));
  }

  public static Console fromFilename(String filename, Console selected) {
    String name = filename.replace('\\', '/');
    name = name.substring(name.lastIndexOf('/') + 1);
    String lower = name.toLowerCase(Locale.ROOT);
    if (lower.endsWith(".megachip.ch8") || lower.endsWith(".mc8")) return Console.MEGACHIP;
    if (lower.endsWith(".schip.ch8")) return Console.SUPERCHIP;
    if (lower.endsWith(".xo.ch8")) return Console.XOCHIP;
    String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    return switch (extension) {
      case "vms", "dci", "vmu" -> Console.VMU;
      case "xiso" -> Console.XBOX;
      case "gdi", "cdi" -> Console.DREAMCAST;
      case "gcm", "dol" -> Console.GAMECUBE;
      case "rvz", "gcz" -> selected == Console.WII ? Console.WII : Console.GAMECUBE;
      case "wbfs", "wia", "wdf" -> Console.WII;
      case "cso" -> selected == Console.PS2 ? Console.PS2 : Console.PSP;
      case "vec" -> Console.VECTREX;
      case "j64", "jag", "abs", "cof" -> Console.JAGUAR;
      case "ch8", "c8", "hc8" -> Console.CHIP8;
      case "sc8" -> Console.SUPERCHIP;
      case "xo8" -> Console.XOCHIP;
      case "gba", "agb" -> Console.GBA;
      case "ngp" -> selected == Console.NGPC ? Console.NGPC : Console.NGP;
      case "ngc", "ngpc" -> Console.NGPC;
      case "ws" -> Console.WONDERSWAN;
      case "wsc" -> Console.WONDERSWANCOLOR;
      case "nds" -> Console.DS;
      case "3ds", "cci", "cxi", "3dsx" -> Console.THREEDS;
      case "z64", "n64", "v64" -> Console.N64;
      case "fds" -> Console.FDS;
      case "nes" -> Console.NES;
      case "gb" -> Console.GB;
      case "gbc" -> Console.GBC;
      case "sg" -> Console.SG1000;
      case "sms" -> Console.MASTERSYSTEM;
      case "sc" -> Console.SC3000;
      case "gg" -> Console.GAMEGEAR;
      case "md", "gen", "smd" -> Console.MEGADRIVE;
      case "32x" -> Console.SEGA32X;
      case "pce" -> Console.PCE;
      case "lnx", "lyx" -> Console.LYNX;
      case "a26" -> Console.ATARI2600;
      case "a52", "car" -> Console.ATARI5200;
      case "a78" -> Console.ATARI7800;
      case "vb", "vboy" -> Console.VIRTUALBOY;
      case "neo" -> Console.NEOGEO;
      case "sfc", "smc" -> Console.SNES;
      default -> selected;
    };
  }
  /** WiiWare/Virtual Console WADs are title installers, not disc images. */
  public static boolean isWiiWarePackage(Console system, String filename) {
    if (system != Console.WII || filename == null) return false;
    String name = filename.replace('\\', '/');
    name = name.substring(name.lastIndexOf('/') + 1);
    return name.toLowerCase(Locale.ROOT).endsWith(".wad");
  }

  public static String wiiWarePackageMessage() {
    return "Import a Wii NAND backup first from Setup > Wii core > Import Wii NAND backup. Wii disc images (.wbfs, .wia, .rvz, or .iso) do not need this environment.";
  }
}
