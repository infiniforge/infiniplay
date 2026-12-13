package com.infiniplay.core;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import static com.infiniplay.core.MediaRegion.Region.*;

public class CartridgeRegionTest {
 @Rule public TemporaryFolder temp=new TemporaryFolder();
 private File file(String name,byte[] bytes)throws Exception {File f=new File(temp.getRoot(),name);Files.write(f.toPath(),bytes);return f;}
 private MediaRegion.Region detect(Console c,File f){return MediaRegion.inspect(c,temp.getRoot(),f).region();}
 private byte[] sega(String country) {byte[] h=new byte[32768];System.arraycopy("SEGA MEGA DRIVE ".getBytes(),0,h,0x100,16);System.arraycopy(country.getBytes(),0,h,0x1f0,country.length());return h;}
 @Test public void megaDriveAnd32xUseTheCountryHeaderIncludingMasksAndPriorities()throws Exception {
  for(var pair:Map.of("J",JAPAN,"U",USA,"E",EUROPE,"JUE",USA,"8",EUROPE,"2",JAPAN_PAL,"eur",EUROPE).entrySet()) {
   File f=file("cart.bin",sega(pair.getKey()));
   assertEquals(pair.getKey(),pair.getValue(),detect(Console.MEGADRIVE,f));
   assertEquals(pair.getValue(),detect(Console.SEGA32X,f));
  }
  assertNull(detect(Console.MEGADRIVE,file("bad.bin",new byte[512])));
 }
 @Test public void swappedAndSmdHeadersPreserveTheirCountry()throws Exception {
  byte[] original=sega("E"),swapped=original.clone();
  for(int i=0;i<swapped.length;i+=2){byte b=swapped[i];swapped[i]=swapped[i+1];swapped[i+1]=b;}
  assertEquals(EUROPE,detect(Console.MEGADRIVE,file("swapped.bin",swapped)));
  byte[] smd=new byte[original.length+512];
  for(int block=0;block<original.length;block+=16384)for(int i=0;i<8192;i++){
   smd[512+block+i]=original[block+2*i+1];smd[512+block+8192+i]=original[block+2*i];
  }
  assertEquals(EUROPE,detect(Console.MEGADRIVE,file("copier.smd",smd)));
 }
 @Test public void nesTimingIncludesNesTwoDualRegionAndDendy()throws Exception {
  for(int timing=0;timing<4;timing++) {
   byte[] h=new byte[16];System.arraycopy(new byte[]{'N','E','S',26},0,h,0,4);h[7]=8;h[12]=(byte)timing;
   assertEquals(timing==0?USA:timing==1?EUROPE:timing==3?DENDY:null,detect(Console.NES,file("nes2.nes",h)));
  }
  byte[] h=new byte[16];System.arraycopy(new byte[]{'N','E','S',26},0,h,0,4);h[9]=1;
  assertEquals(EUROPE,detect(Console.NES,file("ines.nes",h)));
  assertEquals(JAPAN,detect(Console.FDS,file("disk.fds",new byte[4])));
 }
 @Test public void smsAndGameGearDoNotMistakeExportForPal()throws Exception {
  for(int region:new int[]{3,4,5,6,7}) {
   byte[] b=new byte[32768];System.arraycopy("TMR SEGA".getBytes(),0,b,0x7ff0,8);b[0x7fff]=(byte)(region<<4);
   assertEquals(region==3||region==5?JAPAN:null,detect(Console.MASTERSYSTEM,file("cart.sms",b)));
  }
 }
 @Test public void snesRequiresAValidatedHeaderAndRecognizesCopierPrefix()throws Exception {
  for(int country=0;country<4;country++) for(int copier:new int[]{0,512}) {
   byte[] b=new byte[32768+copier];int h=copier+0x7fc0;
   b[h+21]=0x20;b[h+25]=(byte)country;b[h+28]=0x34;b[h+29]=0x12;b[h+30]=(byte)0xcb;b[h+31]=(byte)0xed;b[h+61]=(byte)0x80;
   assertEquals(country==0?JAPAN:country==1?USA:EUROPE,detect(Console.SNES,file("cart.smc",b)));
   b[h+28]=0;assertNull(detect(Console.SNES,file("broken.smc",b)));
  }
 }
 @Test public void unsupportedDataUsesNativeAutoInsteadOfFilenameGuessing()throws Exception {
  for(Console system:List.of(Console.NES,Console.SNES,Console.MEGADRIVE,Console.SEGA32X,Console.GAMEGEAR))
   assertNull(detect(system,file("Europe-PAL-Japan.bin",new byte[1024])));
 }
 @Test public void coreRegionOptionsHaveExplicitTimingAndRespectJapaneseNtsc() {
  assertEquals("pal",MediaRegion.options("segacd_eu",EUROPE).get("genesis_plus_gx_region_detect"));
  assertEquals("ntsc-j",MediaRegion.options("segacd_jp",JAPAN).get("genesis_plus_gx_region_detect"));
  assertEquals("auto",MediaRegion.options("sms",null).get("genesis_plus_gx_region_detect"));
  assertEquals("Japan PAL",MediaRegion.options("picodrive_32x",JAPAN_PAL).get("picodrive_region"));
  assertEquals("auto",MediaRegion.options("genesis_plus_gx",JAPAN_PAL).get("genesis_plus_gx_region_detect"));
  assertEquals("pal",MediaRegion.options("snes9x2010",EUROPE).get("snes9x_2010_region"));
  assertEquals("Dendy",MediaRegion.options("fceumm",DENDY).get("fceumm_region"));
  assertEquals("PAL",MediaRegion.options("pcsx_rearmed",EUROPE).get("pcsx_rearmed_region"));
  assertEquals("enabled",MediaRegion.options("virtualjaguar",EUROPE).get("virtualjaguar_pal"));
  assertEquals("enabled",MediaRegion.options("virtualjaguar",null).get("virtualjaguar_pertitle_defaults"));
  assertEquals("disabled",MediaRegion.options("virtualjaguar",USA).get("virtualjaguar_pertitle_defaults"));
  assertEquals("pal1",MediaRegion.options("opera",EUROPE).get("opera_region"));
  assertEquals("jp",MediaRegion.options("geolith_aes",JAPAN).get("geolith_region"));
  assertEquals("Korea",MediaRegion.options("citra",KOREA).get("citra_region_value"));
  assertEquals("Auto",MediaRegion.options("citra",null).get("citra_region_value"));
  assertFalse(MediaRegion.pal(JAPAN));assertTrue(MediaRegion.pal(JAPAN_PAL));
 }
 @Test public void regionSpecificPoliciesKeepExistingFirmwareRequirements() {
  assertEquals("fceumm",MediaRegion.core("quicknes",EUROPE));
  assertEquals("fceumm",MediaRegion.core("quicknes",DENDY));
  assertEquals("quicknes",MediaRegion.core("quicknes",USA));
  assertEquals(8,MediaRegion.choices(Console.SATURN).size());
  assertFalse(MediaRegion.requiresChoice(Console.SNES));assertTrue(MediaRegion.requiresChoice(Console.THREEDO));
  assertTrue(Firmware.requirements("opera",EUROPE).isEmpty());
  assertEquals("scph5502.bin",Firmware.requirements("pcsx_rearmed",EUROPE).get(0).name());
 }
 private File biosZip(File directory,String name,List<String> entries)throws Exception {
  File f=new File(directory,name);
  try(var zip=new java.util.zip.ZipOutputStream(new FileOutputStream(f))) {
   for(String entry:entries){zip.putNextEntry(new java.util.zip.ZipEntry(entry));zip.write(new byte[128]);zip.closeEntry();}
  }
  return f;
 }
 @Test public void neoGeoAesJapanRequiresItsOwnArchiveEntry()throws Exception {
  File directory=temp.newFolder();
  biosZip(directory,"aes.zip",List.of("neo-epo.bin","000-lo.lo"));
  assertTrue(Firmware.missing("geolith_aes",directory,EUROPE).isEmpty());
  assertFalse(Firmware.missing("geolith_aes",directory,JAPAN).isEmpty());
  biosZip(directory,"aes.zip",List.of("neo-po.bin","000-lo.lo"));
  assertTrue(Firmware.missing("geolith_aes",directory,JAPAN).isEmpty());
  assertFalse(Firmware.missing("geolith_aes",directory,USA).isEmpty());
 }
 @Test public void neoGeoMvsGateMatchesEveryRegionalBiosMember()throws Exception {
  File directory=temp.newFolder();
  var names=Map.of(USA,"sp-u2.sp1",JAPAN,"japan-j3.bin",EUROPE,"sp-s2.sp1",ASIA_NTSC,"sp-45.sp1");
  for(var selected:names.entrySet()) {
   biosZip(directory,"neogeo.zip",List.of(selected.getValue(),"000-lo.lo","sfix.sfix","sm1.sm1"));
   for(var region:names.keySet())assertEquals(region==selected.getKey(),Firmware.missing("geolith_mvs",directory,region).isEmpty());
  }
 }

}
