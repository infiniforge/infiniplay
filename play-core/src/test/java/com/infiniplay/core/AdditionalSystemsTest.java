package com.infiniplay.core;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
public class AdditionalSystemsTest {
 @Test public void threeDoHasEveryPhysicalButton() {
  for(boolean portrait:new boolean[]{true,false}) {
   var controls=PadLayout.defaults(Console.THREEDO,portrait);
   var keys=new HashMap<String,Integer>();
   for(var control:controls) keys.put(control.label(),control.key());
   assertEquals(Map.of("D-pad",0,"A",100,"B",97,"C",96,"L",102,"R",103,"P",108,"X",109),keys);
  }
  assertEquals("1",CoreSettings.defaults("opera").get("opera_active_devices"));
 }
 @Test public void vectrexContract() {
  assertEquals(Console.VECTREX,MediaSystem.fromFilename("game.vec",null));
  assertNull(MediaSystem.fromFilename("game.bin",null));
  assertTrue(CoreCatalog.get("vecx").bundled());
  assertEquals(8192L,(long)Firmware.requirements("vecx").get(0).sizes().get(0));
  for(boolean portrait:new boolean[]{true,false}) {
   var controls=PadLayout.defaults(Console.VECTREX,portrait);
   assertEquals(5,controls.size());
   assertEquals(PadLayout.Kind.STICK,controls.get(0).kind());
   assertEquals(List.of(97,96,99,100),controls.subList(1,5).stream().map(PadLayout.Control::key).toList());
  }
 }
 @Test public void extensionsRouteWithoutConfusingDiscFormats() {
  assertEquals(Console.JAGUAR,MediaSystem.fromFilename("test.j64",null));
  assertEquals(Console.CHIP8,MediaSystem.fromFilename("test.ch8",null));
  assertEquals(Console.SUPERCHIP,MediaSystem.fromFilename("test.sc8",null));
  assertEquals(Console.XOCHIP,MediaSystem.fromFilename("test.xo8",null));
  assertNull(MediaSystem.fromFilename("disc.iso",null));
  assertEquals(Console.SATURN,MediaSystem.fromFilename("disc.cue",Console.SATURN));
 }
 @Test public void chipKeypadsCoverAllHexDigitsWithDistinctInputs() {
  for(var console:List.of(Console.CHIP8,Console.SUPERCHIP,Console.XOCHIP)) {
   var controls=PadLayout.defaults(console,true);
   assertEquals(16,controls.size());assertEquals(16,controls.stream().map(PadLayout.Control::key).distinct().count());
   assertEquals(Set.of("0","1","2","3","4","5","6","7","8","9","A","B","C","D","E","F"),new HashSet<>(controls.stream().map(PadLayout.Control::label).toList()));
  }
 }
 @Test public void jaguarKeyboardAndSaturnFirmwareContracts() {
  var controls=PadLayout.defaults(Console.JAGUAR,true);
  assertEquals(12,controls.stream().filter(c->c.key()>=2000).count());
  assertEquals("numbers",CoreSettings.defaults("virtualjaguar").get("virtualjaguar_p1_numpad_to_kb"));
  assertEquals(2,Firmware.requirements("beetle_saturn").size());
  assertTrue(Firmware.requirements("opera").isEmpty());
  assertEquals("disabled",CoreSettings.defaults("jaxe_xo").get("jaxe_quirk_6_sprite_wrapping"));
 }
}
