package com.infiniplay.core;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
public class NrgMediaTest {
 @Rule public TemporaryFolder temp=new TemporaryFolder();
 private File disc(File root,String name)throws Exception {
  File f=new File(root,name);f.getParentFile().mkdirs();
  try(var out=new DataOutputStream(new FileOutputStream(f))) {
   out.write(new byte[2048*2]);out.writeBytes("ETNF");out.writeInt(20);
   out.writeInt(0);out.writeInt(4096);out.writeInt(0);out.writeInt(0);out.writeInt(0);
   out.writeBytes("END!");out.writeInt(0);out.writeBytes("NERO");out.writeInt(4096);
  }return f;
 }
 @Test public void nrgNeedsASystemChoiceRatherThanCartridgeHeaderGuessing() {
  byte[] header=new byte[512];System.arraycopy("SEGA".getBytes(java.nio.charset.StandardCharsets.US_ASCII),0,header,256,4);
  assertNull(MediaSystem.identify("disc.nrg",header));
  assertEquals(Console.SATURN,MediaSystem.fromFilename("disc.nrg",Console.SATURN));
 }
 @Test public void directImportSelectsGeneratedCueAndRetainsOriginal()throws Exception {
  File root=temp.newFolder(),nrg=disc(root,"disc.nrg");byte[] original=Files.readAllBytes(nrg.toPath());
  assertTrue(NrgMedia.needsPreparation(root,"disc.nrg"));
  var prepared=NrgMedia.prepare(root,"disc.nrg",Console.SATURN,100000);
  assertFalse(NrgMedia.needsPreparation(root,prepared.entry()));
  assertEquals("disc.nrg.tracks/disc.cue",prepared.entry());
  File cue=new File(root,prepared.entry());assertEquals(List.of("track01.bin"),MediaManifest.references(cue.getName(),Files.readString(cue.toPath())));
  assertEquals(4096,new File(cue.getParentFile(),"track01.bin").length());
  assertArrayEquals(original,Files.readAllBytes(nrg.toPath()));assertEquals(4096+cue.length(),prepared.extraBytes());
 }
 @Test public void playlistDiscReferencesAreRewrittenWithinTheirOwnDirectory()throws Exception {
  File root=temp.newFolder();disc(root,"nested/one.nrg");disc(root,"nested/TWO.NRG");
  File playlist=new File(root,"nested/set.m3u");Files.writeString(playlist.toPath(),"#EXTM3U\none.nrg\nTWO.NRG\n");
  var prepared=NrgMedia.prepare(root,"nested/set.m3u",Console.PSX,100000);
  assertEquals("nested/set.m3u",prepared.entry());
  assertFalse(NrgMedia.needsPreparation(root,prepared.entry()));
  assertEquals(List.of("one.nrg.tracks/disc.cue","TWO.NRG.tracks/disc.cue"),MediaManifest.references("set.m3u",Files.readString(playlist.toPath())));
 }
 @Test public void unsupportedConsoleAndInsufficientBudgetAreExplicit()throws Exception {
  for(Console system:List.of(Console.PSP,Console.SATURN)) {
   File root=temp.newFolder();disc(root,"disc.nrg");
   try{NrgMedia.prepare(root,"disc.nrg",system,system==Console.PSP?100000:1);fail();}catch(IOException expected){}
   assertFalse(new File(root,"disc.nrg.tracks").exists());assertTrue(new File(root,"disc.nrg").isFile());
  }
 }
 @Test public void ordinaryCuesDoNotTriggerNrgNormalization()throws Exception {
  File root=temp.newFolder();disc(root,"data.nrg");Files.writeString(new File(root,"disc.cue").toPath(),"FILE \"data.nrg\" BINARY\n TRACK 01 MODE1/2048\n INDEX 01 00:00:00\n");
  assertEquals(0,NrgMedia.prepare(root,"disc.cue",Console.SATURN,0).extraBytes());
 }
}
