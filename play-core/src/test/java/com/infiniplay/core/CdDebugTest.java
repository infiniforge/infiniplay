package com.infiniplay.core;
import static org.junit.Assert.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.nio.file.*;
public class CdDebugTest {
 @Rule public TemporaryFolder temp=new TemporaryFolder();
 @Test public void cdPathsAreShortPreserveIndexesAndDoNotCopyLargePayloads()throws Exception {
  File root=temp.newFolder();File nested=new File(root,"a-very-long-directory-name-with-spaces");nested.mkdirs();
  File data=new File(nested,"a very long data track name that is safe in a modern parser but unnecessarily large for older CD cores.bin");
  try(RandomAccessFile out=new RandomAccessFile(data,"rw")){out.setLength(0x90000000L);out.writeBytes("SEGADISCSYSTEM");}
  File cue=new File(nested,"game.cue");String text="\tfile \""+data.getName()+"\" binary\n\ttrack 1 mode1/2048\n\tindex 0 00:00:00\n\tindex 1 00:02:00\n";Files.writeString(cue.toPath(),text);
  var result=CdBootMedia.prepare(root,"a-very-long-directory-name-with-spaces/game.cue",0);
  File prepared=new File(root,result.entry());String output=Files.readString(prepared.toPath());
  assertTrue(output.contains("TRACK 01 MODE1/2048"));assertTrue(output.contains("INDEX 01 00:02:00"));assertEquals(0,result.copiedBytes());assertEquals(1,result.links());
  String ref=MediaManifest.references(prepared.getName(),output).get(0);
  assertFalse(ref.contains("/"));assertTrue(ref.length()<30);assertTrue(Files.isSameFile(data.toPath(),new File(prepared.getParentFile(),ref).toPath()));
  assertEquals(text,Files.readString(cue.toPath()));
 }
 @Test public void failedPreparationLeavesOriginalFilesAndNoBootDirectory()throws Exception {
  File root=temp.newFolder();Files.writeString(new File(root,"game.cue").toPath(),"FILE missing.bin BINARY\n TRACK 01 MODE1/2048\n INDEX 01 00:00:00\n");
  try {CdBootMedia.prepare(root,"game.cue",0);fail();}catch(IOException expected){}
  assertEquals(1,root.list().length);
 }
 @Test public void legacyConversionCanReuseItsRetainedEncodedSource()throws Exception {
  File root=temp.newFolder();Files.writeString(new File(root,"music.flac").toPath(),"encoded source");
  File converted=new File(root,"music.flac.cdda");converted.mkdirs();Files.writeString(new File(converted,"track.wav").toPath(),"old pcm");
  Files.writeString(new File(root,"disc.cue").toPath(),"FILE \"music.flac.cdda/track.wav\" WAVE\n TRACK 01 AUDIO\n INDEX 01 00:00:00\n");
  var boot=CdBootMedia.prepare(root,"disc.cue",0,true);File cue=new File(root,boot.entry());String ref=MediaManifest.references(cue.getName(),Files.readString(cue.toPath())).get(0);
  assertEquals("encoded source",Files.readString(new File(cue.getParentFile(),ref).toPath()));
 }
 @Test public void reportsFlagNoDataMissingFilesAndIndexBeyondEnd()throws Exception {
  File root=temp.newFolder();Files.write(new File(root,"track.bin").toPath(),new byte[2352]);
  File cue=new File(root,"game.cue");Files.writeString(cue.toPath(),"FILE track.bin BINARY\n TRACK 01 AUDIO\n INDEX 01 01:00:00\nFILE missing.bin BINARY\n TRACK 02 AUDIO\n INDEX 01 00:00:00\n");
  String report=DiscDiagnostics.describe(cue);assertTrue(report.contains("no data tracks"));assertTrue(report.contains("outside file"));assertTrue(report.contains("exists=false"));
 }
 @Test public void reportsProbeTheDeclaredDataIndexRatherThanThePregap()throws Exception {
  File file=temp.newFile();try(RandomAccessFile out=new RandomAccessFile(file,"rw")){out.setLength(2048*152);out.seek(2048*150);out.writeBytes("SEGA SEGASATURN");}
  File cue=temp.newFile("disc.cue");Files.writeString(cue.toPath(),"FILE \""+file.getName()+"\" BINARY\n TRACK 01 MODE1/2048\n INDEX 01 00:02:00\n");
  assertTrue(DiscDiagnostics.describe(cue).contains("Saturn boot signature=true"));
 }
 @Test public void reportTextHidesLocationCredentialsAndQueryTokens() {
  String report=DiagnosticText.clean("read sftp://alice:password@server/private/game.cue?access_token=ABC#part Authorization: Bearer DEADBEEF",4000);
  assertFalse(report.contains("alice"));assertFalse(report.contains("password@"));assertFalse(report.contains("ABC"));assertFalse(report.contains("DEADBEEF"));assertTrue(report.contains("sftp://server"));
 }
 @Test public void cdCoresNeverDefaultToWholeImageRamCaching() {
  assertEquals("disabled",CoreSettings.defaults("beetle_saturn").get("beetle_saturn_cdimagecache"));
  assertEquals("disabled",CoreSettings.defaults("pcecd").get("pce_fast_cdimagecache"));
 }
}
