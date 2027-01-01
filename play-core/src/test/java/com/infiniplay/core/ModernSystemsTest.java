package com.infiniplay.core;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
public class ModernSystemsTest {
  private static final String GDI="3\n1 0 4 2352 \"track 01.bin\" 0\n2 450 0 2352 track02.raw 0\n3 45000 4 2048 track03.bin 4096\n";
  @Test public void gdiPreservesTrackOrderAndNames() {
    assertEquals(List.of("track 01.bin","track02.raw","track03.bin"),MediaManifest.references("disc.gdi",GDI));
    String rewritten=MediaManifest.rewriteGdi(GDI,ref->"cache/"+ref);
    assertTrue(rewritten.contains("3 45000 4 2048 \"cache/track03.bin\" 4096"));
    assertEquals(List.of("cache/track 01.bin","cache/track02.raw","cache/track03.bin"),MediaManifest.references("disc.gdi",rewritten));
    assertEquals("disc.gdi",ArchiveMedia.first(List.of("disc.gdi","track 01.bin","track02.raw","track03.bin"),Map.of("disc.gdi",GDI)));
  }
  @Test public void malformedGdiCannotEscapeOrLoseTracks() {
    for(String invalid:List.of(GDI.replace("track03.bin","../escape.bin"),GDI.replace("3\n1","4\n1"),GDI.replace("2 450","5 450"),GDI.replace("45000","1"))) {
      try {MediaManifest.references("disc.gdi",invalid);fail(invalid);}catch(IllegalArgumentException expected) {}
    }
  }
  @Test public void opticalExtensionsRemainUnambiguousAndSharedIsoIsNotGuessed() {
    assertEquals(Console.DREAMCAST,MediaSystem.identify("game.gdi",new byte[0]));
    assertEquals(Console.GAMECUBE,MediaSystem.identify("game.gcm",new byte[0]));
    assertEquals(Console.GAMECUBE,MediaSystem.identify("game.rvz",new byte[0]));
    assertEquals(Console.WII,MediaSystem.identify("game.wbfs",new byte[0]));
    assertEquals(Console.WII,MediaSystem.identify("game.wia",new byte[0]));
    assertEquals(Console.WII,MediaSystem.fromFilename("game.rvz",Console.WII));
    assertEquals(Console.WII,MediaSystem.fromFilename("game.iso",Console.WII));
    assertTrue(MediaSystem.isWiiWarePackage(Console.WII,"titles/Sonic.wad"));
    assertFalse(MediaSystem.isWiiWarePackage(Console.GAMECUBE,"titles/Sonic.wad"));
    assertEquals("libdolphin.so",CoreCatalog.get("dolphin_wii").file());
    assertNull(MediaSystem.identify("game.iso",new byte[0]));
    assertEquals(Console.PS2,MediaSystem.fromFilename("game.cso",Console.PS2));
    assertEquals(Console.PSP,MediaSystem.fromFilename("game.cso",null));
  }
  @Test public void dreamcastUsesVblankPacingForTheHostClock() {
    assertEquals("enabled",CoreSettings.defaults("flycast").get("reicast_vblank_pacing"));
  }
  @Test public void dualSticksAndAllShouldersAreReachableWithoutGestures() {
    for(Console system:List.of(Console.GAMECUBE,Console.WII,Console.PS2,Console.XBOX)) for(boolean portrait:new boolean[]{true,false}) {
      var controls=PadLayout.defaults(system,portrait);
      assertEquals(2,controls.stream().filter(c->c.kind()==PadLayout.Kind.STICK).count());
      assertTrue(controls.stream().anyMatch(c->c.kind()==PadLayout.Kind.STICK && c.key()==2));
      var keys=new HashSet<Integer>();controls.forEach(c->keys.add(c.key()));
      assertTrue(keys.containsAll(List.of(96,97,99,100,104,105,108)));
      if(system==Console.PS2)assertTrue(keys.containsAll(List.of(102,103,106,107,109)));
    }
  }
}
