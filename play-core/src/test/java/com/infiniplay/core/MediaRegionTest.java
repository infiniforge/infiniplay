package com.infiniplay.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import static com.infiniplay.core.MediaRegion.Region.*;

public class MediaRegionTest {
 @Rule public TemporaryFolder temp=new TemporaryFolder();
 private void put(byte[] data,int at,String text){System.arraycopy(text.getBytes(StandardCharsets.US_ASCII),0,data,at,text.length());}
 private byte[] sega(int code){byte[] data=new byte[2048];put(data,0,"SEGADISCSYSTEM");data[0x20b]=(byte)code;return data;}
 private byte[] saturn(String area){byte[] data=new byte[2048];put(data,0,"SEGA SEGASATURN");put(data,0x40,area);return data;}
 private byte[] psx(String territory){byte[] data=new byte[2048*5];put(data,2048*4,"          Licensed  by          Sony Computer Entertainment "+territory);return data;}
 private File file(String name,byte[] data)throws Exception {File file=new File(temp.getRoot(),name);Files.write(file.toPath(),data);return file;}
 private MediaRegion.Detection detect(Console system,File file){return MediaRegion.inspect(system,temp.getRoot(),file);}
 private byte[] raw(byte[] cooked,int sector,int payload,int prefix) {
  byte[] data=new byte[(prefix+cooked.length/2048)*sector];
  for(int i=0;i<cooked.length/2048;i++) {
   int at=(prefix+i)*sector;
   if(sector==2352){Arrays.fill(data,at+1,at+11,(byte)255);data[at+15]=(byte)(payload==16?1:2);}
   System.arraycopy(cooked,i*2048,data,at+payload,2048);
  }
  return data;
 }
 @Test public void segaSecurityHeadersOverrideMisleadingNames()throws Exception {
  assertEquals(EUROPE,detect(Console.SEGACD,file("game (USA).iso",sega(0x64))).region());
  assertEquals(JAPAN,detect(Console.SEGACD,file("game.img",raw(sega(0xa1),2352,16,0))).region());
  assertEquals(USA,detect(Console.SEGACD,file("us.iso",sega(0x7a))).region());
  assertNull(detect(Console.SEGACD,file("Europe.iso",new byte[2048])).region());
 }
 @Test public void cueUsesFirstDataIndexWithStoredPregapAndSkipsAudio()throws Exception {
  file("image.bin",raw(sega(0x64),2352,16,151));
  File cue=file("disc.cue",("FILE \"missing-audio.wav\" WAVE\n TRACK 01 AUDIO\n INDEX 01 00:00:00\n"+
   "FILE \"image.bin\" BINARY\n TRACK 02 MODE1/2352\n INDEX 00 00:00:00\n INDEX 01 00:02:01\n").getBytes());
  assertEquals(EUROPE,detect(Console.SEGACD,cue).region());
 }
 @Test public void saturnUsesCoreRegionPriorityAndAllSupportedAreas()throws Exception {
  String codes="UJKEBTAL";
  var expected=List.of(USA,JAPAN,KOREA,EUROPE,BRAZIL,ASIA_NTSC,ASIA_PAL,LATIN_AMERICA);
  for(int i=0;i<codes.length();i++)assertEquals(expected.get(i),detect(Console.SATURN,file("s"+i+".iso",saturn(codes.substring(i,i+1)))).region());
  assertEquals(USA,detect(Console.SATURN,file("multi.iso",saturn("JUE"))).region());
 }
 @Test public void playStationLicenseSectorInCookedAndRawDiscs()throws Exception {
  String[] license={"Inc.\n","Amer  ica","Euro pe","of America"};
  var expected=List.of(JAPAN,USA,EUROPE,USA);
  for(int i=0;i<license.length;i++) {
   byte[] data=psx(license[i]);
   assertEquals(expected.get(i),detect(Console.PSX,file("p"+i+".iso",data)).region());
   assertEquals(expected.get(i),detect(Console.PSX,file("p"+i+".bin",raw(data,2352,24,0))).region());
  }
 }
 @Test public void modeTwo2336HasSubheaderAndHonorsCueOffset()throws Exception {
  file("data.bin",raw(psx("Euro pe"),2336,8,150));
  File cue=file("psx.cue","FILE data.bin BINARY\n TRACK 01 MODE2/2336\n INDEX 01 00:02:00\n".getBytes());
  assertEquals(EUROPE,detect(Console.PSX,cue).region());
 }
 @Test public void playlistChecksEveryDiscAndDeclinesConflictingRegions()throws Exception {
  file("one.iso",sega(0x64));file("two.iso",sega(0x64));
  File playlist=file("set.m3u","one.iso\ntwo.iso\n".getBytes());
  assertEquals(EUROPE,detect(Console.SEGACD,playlist).region());
  file("two.iso",sega(0xa1));
  assertNull(detect(Console.SEGACD,playlist).region());
 }
 @Test public void unsupportedCompressedContainersDoNotGuessFromNameOrPayload()throws Exception {
  for(String ext:List.of("chd","pbp","7z"))assertNull(detect(Console.SEGACD,file("Japan."+ext,sega(0xa1))).region());
  assertNull(detect(Console.SEGACD,file("truncated.iso",new byte[5])).region());
  assertNull(detect(Console.PSX,file("unknown.iso",new byte[2048*5])).region());
 }
 @Test public void rejectsEscapingReferencesAndExcessiveDescriptors()throws Exception {
  File outside=File.createTempFile("region-test-",".bin");
  try {
   Files.write(outside.toPath(),sega(0x64));
   Files.createSymbolicLink(new File(temp.getRoot(),"escape.bin").toPath(),outside.toPath());
   assertNull(detect(Console.SEGACD,file("escape.cue","FILE escape.bin BINARY\n TRACK 01 MODE1/2048\n INDEX 01 00:00:00\n".getBytes())).region());
  } finally {outside.delete();}
  File big=file("large.cue",new byte[1024*1024+1]);assertNull(detect(Console.SEGACD,big).region());
  assertNull(detect(Console.SEGACD,file("bad.cue","FILE data.bin BINARY\n TRACK 01 MODE1/2352\n INDEX 01 999999999999999999999:00:00\n".getBytes())).region());
 }
 @Test public void regionalBiosGateDoesNotAcceptAnotherRegionsExistingFile()throws Exception {
  File dir=temp.newFolder();File us=new File(dir,"scph5501.bin");try(var out=new RandomAccessFile(us,"rw")){out.setLength(524288);}
  assertTrue(Firmware.missing("pcsx_rearmed",dir,USA).isEmpty());
  assertEquals("scph5502.bin",Firmware.missing("pcsx_rearmed",dir,EUROPE).get(0).name());
  assertEquals("scph5500.bin",Firmware.missing("pcsx_rearmed",dir,JAPAN).get(0).name());
  assertEquals(List.of("sega_101.bin"),Firmware.requirements("beetle_saturn",JAPAN).stream().map(Firmware.Required::name).toList());
  assertEquals(List.of("mpr-17933.bin"),Firmware.requirements("beetle_saturn",EUROPE).stream().map(Firmware.Required::name).toList());
  assertEquals(1,Firmware.requirements("beetle_saturn",USA).size());
  assertEquals("sega_101.bin",Firmware.requirements("beetle_saturn",ASIA_NTSC).get(0).name());
 }
 @Test public void segaCdChecksRegionalBiosContentsAndAllowsAmbiguousHeaders()throws Exception {
  var europe = Firmware.requirements("segacd_eu").get(0);
  var usa = Firmware.requirements("segacd_us").get(0);
  var japan = Firmware.requirements("segacd_jp").get(0);
  byte[] bios = new byte[131072];
  put(bios, 0x100, "SEGA MEGA DRIVE");
  put(bios, 0x1f0, "U 2             ");
  File installed = file(europe.name(), bios);
  Firmware.validateFile(usa, installed);
  var error = assertThrows(IllegalArgumentException.class, () -> Firmware.validateFile(europe, installed));
  assertTrue(error.getMessage().contains("North America (NTSC)"));
  assertEquals(List.of(europe), Firmware.missing("segacd_eu", temp.getRoot()));
  put(bios, 0x1f0, "EUROPE          ");
  Firmware.validateFile(europe, file(europe.name(), bios));
  put(bios, 0x1f0, "J               ");
  Firmware.validateFile(japan, file(japan.name(), bios));
  put(bios, 0x1f0, "JUE             ");
  Firmware.validateFile(europe, file(europe.name(), bios));
  Firmware.validateFile(japan, file(japan.name(), new byte[131072]));
 }
 @Test public void selectedConsoleAndFirmwareStayConsistentWithoutChangingOtherCores() {
  assertEquals("segacd_eu",MediaRegion.core("segacd_us",EUROPE));
  assertTrue(MediaRegion.options("segacd_eu", null).isEmpty());
  assertEquals("bios_CD_E.bin",Firmware.requirements(MediaRegion.core("segacd_us",EUROPE),EUROPE).get(0).name());
  assertEquals("Japan",MediaRegion.options("beetle_saturn",JAPAN).get("beetle_saturn_region"));
  assertEquals("genesis_plus_gx",MediaRegion.core("genesis_plus_gx",EUROPE));
  assertEquals(Firmware.requirements("pcecd"),Firmware.requirements("pcecd",JAPAN));
  assertEquals(3,Firmware.available("pcsx_rearmed").size());
 }
}
