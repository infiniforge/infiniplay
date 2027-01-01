package com.infiniplay.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class Chip8SpeedTest {
 @Test public void logarithmicRangeIsBoundedAndMonotone() {
  assertEquals(60,Chip8Speed.fromProgress(0));assertEquals(500000,Chip8Speed.fromProgress(1000));
  int previous=0;
  for(int p=0;p<=1000;p++) {int rate=Chip8Speed.fromProgress(p);assertTrue(rate>=previous);previous=rate;assertTrue(Math.abs(Chip8Speed.toProgress(rate)-p)<=1);}
  assertEquals(Chip8Speed.fromProgress(0),Chip8Speed.fromProgress(-10));
  assertEquals(500000,Chip8Speed.fromProgress(1100));
  assertEquals(Math.sqrt(60d*500000),Chip8Speed.fromProgress(500),1d);
 }
 @Test public void automaticModeUsesPerArchitectureVariable() {
  assertEquals("infiniplay_chip8_auto",Chip8Speed.autoOption("jaxe"));
  assertEquals("infiniplay_chip8_auto",Chip8Speed.autoOption("jaxe_schip"));
  assertEquals("infiniplay_chip8_auto",Chip8Speed.autoOption("jaxe_xo"));
  assertEquals("infiniplay_mega_auto",Chip8Speed.autoOption("cadmium_mega"));
 }
 @Test public void defaultsPreserveOrdinaryGamesAndRecognizeFarm() {
  assertEquals(1000,Chip8Speed.defaultRate("jaxe",null));
  assertEquals(500000,Chip8Speed.defaultRate("cadmium_mega",null));
  byte[] h={0x12,0x0a,'I','F','A','R','M','8',1,2};
  assertEquals(50000,Chip8Speed.defaultRate("jaxe_xo",h));
  assertFalse(Chip8Speed.supported("vemulator"));
 }
 @Test public void megaProfileRoutesItsOwnCoreAndKeypad() {
  assertEquals(Console.MEGACHIP,MediaSystem.fromFilename("infinifarm-b16.megachip.ch8",null));
  assertEquals(Console.MEGACHIP,MediaSystem.fromFilename("farm.mc8",null));
  assertEquals(Console.XOCHIP,MediaSystem.fromFilename("farm.xo.ch8",null));
  assertEquals(Console.SUPERCHIP,MediaSystem.fromFilename("farm.schip.ch8",null));
  assertEquals("cadmium_mega",CoreCatalog.get("cadmium_mega").id());
  assertEquals(16,PadLayout.defaults(Console.MEGACHIP,true).size());
  assertEquals(16,PadLayout.defaults(Console.MEGACHIP,false).size());
  assertEquals(4.0/3,Console.MEGACHIP.aspect,0);
 }
}
