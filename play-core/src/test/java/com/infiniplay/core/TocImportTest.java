package com.infiniplay.core;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class TocImportTest {
 @Test public void misleadingCueSuffixDelegatesTocMetadataAndKeepsTheDescriptorFirst() {
  String text="CD_ROM\nTRACK AUDIO\nFILE \"disc.bin\" 0 00:00:01\nTRACK MODE1_RAW\nDATAFILE \"disc.bin\" #2352 00:00:01\n";
  assertEquals(List.of("disc.bin"),MediaManifest.references("disc.cue",text));
  assertEquals("disc.cue",ArchiveMedia.first(List.of("disc.bin","disc.cue"),Map.of("disc.cue",text)));
  assertEquals("disc.toc",ArchiveMedia.first(List.of("disc.bin","disc.toc"),Map.of("disc.toc",text)));
 }
 @Test public void cdRawTracksNeedDescriptorsWhileCartridgesAndNativeDiscFormatsDoNot() {
  for(Console system:List.of(Console.PCECD,Console.SEGACD))
   assertTrue(MediaSystem.needsDiscManifest(system,"Disc [J].BIN"));
  assertTrue(MediaSystem.needsDiscManifest(Console.PCECD,"disc.iso"));
  assertFalse(MediaSystem.needsDiscManifest(Console.MEGADRIVE,"game.bin"));
  assertFalse(MediaSystem.needsDiscManifest(Console.PSP,"disc.iso"));
  assertFalse(MediaSystem.needsDiscManifest(Console.PSX,"disc.bin"));
  assertFalse(MediaSystem.needsDiscManifest(Console.SATURN,"disc.bin"));
  assertFalse(MediaSystem.needsDiscManifest(Console.THREEDO,"disc.bin"));
  assertFalse(MediaSystem.needsDiscManifest(Console.SATURN,"disc.iso"));
  assertFalse(MediaSystem.needsDiscManifest(Console.PCECD,"disc.chd"));
 }
}
