package com.infiniplay.core;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class Firmware {
  public record Required(String name, String description, List<Long> sizes, List<String> entries) {
    public Required(String name,String description,List<Long> sizes) {
      this(name,description,sizes,switch(name==null?"":name) {
        case "aes.zip" -> List.of("neo-epo.bin","000-lo.lo");
        case "neogeo.zip" -> List.of("sp-u2.sp1","000-lo.lo","sfix.sfix","sm1.sm1");
        default -> List.of();
      });
    }
    public Required {
      // Cores such as Flycast and xemu require firmware in relative subdirectories.
      if (name == null || !name.matches("[A-Za-z0-9_.-]+(?:/[A-Za-z0-9_.-]+)*")
          || Arrays.stream(name.split("/")).anyMatch(part -> part.equals(".") || part.equals("..")))
        throw new IllegalArgumentException("Invalid firmware name");
      sizes = List.copyOf(sizes);
      entries = List.copyOf(entries);
    }
    public void validate(long size) {
      if (size <= 0 || size > 32 * 1024 * 1024L || !sizes.isEmpty() && !sizes.contains(size))
        throw new IllegalArgumentException(
            "Wrong file size for " + name + "; expected " + sizes + " bytes");
    }
  }
  public static List<Required> requirements(String core) {
    return switch (core) {
      case "vecx" -> List.of(new Required("vecx.bin", "Vectrex system ROM", List.of(8192L)));
      case "beetle_saturn" -> List.of(
          new Required("sega_101.bin","Saturn Japan BIOS",List.of(524288L)),
          new Required("mpr-17933.bin","Saturn North America/Europe BIOS",List.of(524288L)));
      case "handy" -> List.of(new Required("lynxboot.img", "Atari Lynx boot ROM", List.of(512L)));
      case "pcecd" ->
        List.of(
            new Required("syscard3.pce", "PC Engine CD System Card 3", List.of(262144L, 262656L)));
      case "segacd_us" ->
        List.of(new Required("bios_CD_U.bin", "Sega CD USA BIOS", List.of(131072L)));
      case "segacd_eu" ->
        List.of(new Required("bios_CD_E.bin", "Mega-CD Europe BIOS", List.of(131072L)));
      case "segacd_jp" ->
        List.of(new Required("bios_CD_J.bin", "Mega-CD Japan BIOS", List.of(131072L)));
      case "geolith_aes" -> List.of(new Required("aes.zip", "Neo Geo AES BIOS archive", List.of()));
      case "geolith_mvs" ->
        List.of(new Required("neogeo.zip", "Neo Geo MVS BIOS archive", List.of()));
      case "fceumm_fds" ->
        List.of(new Required("disksys.rom", "Famicom Disk System BIOS", List.of(8192L)));
      case "xemu" -> List.of(
          new Required("xemu/mcpx_1.0.bin", "Xbox MCPX boot ROM", List.of(512L)),
          new Required("xemu/Complex_4627v1.03.bin", "Xbox flash BIOS", List.of(262144L,1048576L)));
      case "flycast" -> List.of(
          new Required("dc/dc_boot.bin", "Dreamcast boot ROM", List.of(2097152L)),
          new Required("dc/dc_flash.bin", "Dreamcast flash ROM", List.of(131072L)));
      case "pcsx_rearmed" ->
        List.of(new Required("scph5501.bin",
            "PlayStation BIOS (512 KiB; selected BIOS will use this core filename)",
            List.of(524288L)));
      case "gpsp" ->
        List.of(new Required("gba_bios.bin", "Game Boy Advance BIOS", List.of(16384L)));
      case "melonds" ->
        List.of(new Required("bios7.bin", "Nintendo DS ARM7 BIOS", List.of(16384L)),
            new Required("bios9.bin", "Nintendo DS ARM9 BIOS", List.of(4096L)),
            new Required(
                "firmware.bin", "Nintendo DS firmware", List.of(131072L, 262144L, 524288L)));
      default -> List.of();
    };
  }
  /** Region-specific launch gate. Setup may still enumerate every supported BIOS. */
  public static List<Required> requirements(String core, MediaRegion.Region region) {
    if(region==null)return requirements(core);
    if(core.equals("geolith_aes"))return List.of(new Required("aes.zip","Neo Geo AES "+region.title+" BIOS archive",List.of(),
        List.of(region==MediaRegion.Region.JAPAN?"neo-po.bin":"neo-epo.bin","000-lo.lo")));
    if(core.equals("geolith_mvs")) {
      String bios=switch(region) {case JAPAN->"japan-j3.bin";case EUROPE->"sp-s2.sp1";case ASIA_NTSC->"sp-45.sp1";default->"sp-u2.sp1";};
      return List.of(new Required("neogeo.zip","Neo Geo MVS "+region.title+" BIOS archive",List.of(),List.of(bios,"000-lo.lo","sfix.sfix","sm1.sm1")));
    }
    if(core.equals("beetle_saturn")) {
      String name=region==MediaRegion.Region.JAPAN || region==MediaRegion.Region.ASIA_NTSC?"sega_101.bin":"mpr-17933.bin";
      return requirements(core).stream().filter(r->r.name().equals(name)).toList();
    }
    if(core.equals("pcsx_rearmed")) {
      String name=switch(region){case JAPAN->"scph5500.bin";case EUROPE->"scph5502.bin";default->"scph5501.bin";};
      return List.of(new Required(name,"PlayStation "+region.title+" BIOS",List.of(524288L)));
    }
    return requirements(core);
  }
  public static List<Required> available(String core) {
    if(core.equals("pcsx_rearmed"))return List.of(MediaRegion.Region.JAPAN,MediaRegion.Region.USA,MediaRegion.Region.EUROPE).stream()
        .flatMap(region->requirements(core,region).stream()).toList();
    return requirements(core);
  }
  public static void validateFile(Required required, File file) {
    required.validate(file.isFile() ? file.length() : 0);
    String mismatch = segaCdRegionMismatch(required, file);
    if (mismatch != null) throw new IllegalArgumentException(mismatch);
    List<String> entries = required.entries();
    if (!entries.isEmpty())
      try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file)) {
        for (String name : entries) {
          var entry = zip.getEntry(name);
          if (entry == null || entry.isDirectory() || entry.getSize() <= 0
              || entry.getSize() > 8 * 1024 * 1024)
            throw new IllegalArgumentException(
                "BIOS archive needs " + name + " for " + required.description());
        }
      } catch (IOException e) {
        throw new IllegalArgumentException("Unreadable BIOS archive", e);
      }
  }
  /** Compare the selected slot with an unambiguous region in the private BIOS header. */
  public static String segaCdRegionMismatch(Required required, File file) {
    MediaRegion.Region expected = switch (required.name()) {
      case "bios_CD_E.bin" -> MediaRegion.Region.EUROPE;
      case "bios_CD_U.bin" -> MediaRegion.Region.USA;
      case "bios_CD_J.bin" -> MediaRegion.Region.JAPAN;
      default -> null;
    };
    if (expected == null || file.length() != 131072L) return null;
    byte[] header = new byte[256];
    try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
      input.seek(0x100);
      input.readFully(header);
    } catch (IOException error) {
      throw new IllegalArgumentException("Unreadable Sega CD BIOS", error);
    }
    if (!new String(header, 0, 16, StandardCharsets.US_ASCII).startsWith("SEGA ")) return null;
    // Some BIOS revisions include a separate numeric marker after the territory.
    String area = new String(header, 0xf0, 16, StandardCharsets.US_ASCII)
        .trim().toUpperCase(Locale.ROOT).replaceFirst(" +[0-9]+$", "");
    MediaRegion.Region actual = switch (area) {
      case "E", "EUR", "EUROPE" -> MediaRegion.Region.EUROPE;
      case "U", "USA" -> MediaRegion.Region.USA;
      case "J", "JAPAN" -> MediaRegion.Region.JAPAN;
      default -> null;
    };
    if (actual == null || actual == expected) return null;
    return "This BIOS identifies itself as " + actual.title + " ("
        + (MediaRegion.pal(actual) ? "PAL" : "NTSC") + "). This slot requires "
        + expected.title + " (" + (MediaRegion.pal(expected) ? "PAL" : "NTSC") + ").";
  }

  public static List<Required> missing(String core, File directory) {
    return missing(core,directory,null);
  }
  public static List<Required> missing(String core, File directory, MediaRegion.Region region) {
    List<Required> missing = new ArrayList<>();
    for (Required r : requirements(core,region)) {
      File f = new File(directory, r.name);
      try {
        validateFile(r, f);
      } catch (IllegalArgumentException e) {
        missing.add(r);
      }
    }
    return missing;
  }
}
