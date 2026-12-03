package com.infiniplay.core;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
public class AdditionalSystemsTest {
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
