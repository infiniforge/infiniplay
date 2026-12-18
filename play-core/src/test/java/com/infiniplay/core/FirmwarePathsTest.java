package com.infiniplay.core;

import java.io.File;
import java.io.RandomAccessFile;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class FirmwarePathsTest {
  @Rule public TemporaryFolder temp = new TemporaryFolder();

  @Test public void everyBundledCoreCanEnumerateMissingFirmwareBeforeOpeningThePicker() throws Exception {
    for (var core : CoreCatalog.ALL) {
      if (!core.bundled()) continue;
      File directory = temp.newFolder();
      assertEquals(core.id(), Firmware.requirements(core.id()), Firmware.missing(core.id(), directory));
      for (var region : MediaRegion.Region.values()) {
        assertEquals(core.id(), Firmware.requirements(core.id(), region),
            Firmware.missing(core.id(), directory, region));
      }
      Firmware.available(core.id());
    }
  }

  @Test public void dreamcastAndXboxKeepTheirCoreRequiredPathsThroughInstallation() throws Exception {
    for (String core : List.of("flycast", "xemu")) {
      File directory = temp.newFolder();
      var requirements = Firmware.requirements(core);
      assertEquals(2, requirements.size());
      assertTrue(requirements.stream().allMatch(r -> r.name().startsWith(core.equals("flycast") ? "dc/" : "xemu/")));
      for (var requirement : requirements) {
        File file = new File(directory, requirement.name());
        assertTrue(file.getParentFile().isDirectory() || file.getParentFile().mkdirs());
        try (var output = new RandomAccessFile(file, "rw")) {
          output.setLength(requirement.sizes().get(0));
        }
        Firmware.validateFile(requirement, file);
        assertFalse(Firmware.missing(core, directory).contains(requirement));
      }
      assertTrue(Firmware.missing(core, directory).isEmpty());
    }
  }

  @Test public void firmwarePathsCannotEscapeOrUseAmbiguousSegments() {
    for (String name : List.of("", ".", "..", "/bios.bin", "../bios.bin", "dc/../bios.bin",
        "dc/./bios.bin", "dc//bios.bin", "dc/", "dc/..", "C:/bios.bin", "dc\\bios.bin")) {
      assertThrows(name, IllegalArgumentException.class,
          () -> new Firmware.Required(name, "test", List.of()));
    }
    assertThrows(IllegalArgumentException.class, () -> new Firmware.Required(null, "test", List.of()));
  }
}
