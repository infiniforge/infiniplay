package com.infiniplay.core;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class CloneCdImportTest {
 private static final String CCD="""
 [CloneCD]
 Version=3
 [Disc]
 TocEntries=4
 Sessions=1
 DataTracksScrambled=0
 CDTextLength=0
 [Entry 0]
 Session=1
 ADR=1
 Control=0
 Point=0xa0
 PMin=1
 [Entry 1]
 Session=1
 ADR=1
 Control=0
 Point=0xa1
 PMin=1
 [Entry 2]
 Session=1
 ADR=1
 Control=0
 Point=0xa2
 PLBA=300
 [Entry 3]
 Session=1
 ADR=1
 Control=4
 Point=1
 PLBA=0
 """;
 @Test public void cloneCdDescriptorSuppressesItsImageAndSubchannelCompanions() {
  var paths=List.of("folder/Disc [EU].img","folder/Disc [EU].sub","folder/Disc [EU].ccd");
  assertEquals(List.of("Disc [EU].img","Disc [EU].sub"),MediaManifest.references(paths.get(2),CCD));
  assertEquals(paths.get(2),ArchiveMedia.first(paths,Map.of(paths.get(2),CCD)));
 }
 @Test public void optionalLookupDistinguishesMissingFromAmbiguousAndUnsafeNames() {
  assertNull(ArchiveMedia.find(List.of("disc.img"),"disc.img","disc.cue"));
  assertEquals("DISC.CCD",ArchiveMedia.find(List.of("DISC.CCD"),"disc.img","disc.ccd"));
  assertThrows(IllegalArgumentException.class,()->ArchiveMedia.find(List.of("DISC.CCD","Disc.Ccd"),"disc.img","disc.ccd"));
  assertThrows(IllegalArgumentException.class,()->ArchiveMedia.find(List.of("outside"),"disc.img","../outside"));
 }
}
