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
 @Test public void preparedMediaSurvivesMovingIntoAnExistingGame()throws Exception {
  File games=temp.newFolder();String id=java.util.UUID.randomUUID().toString();
  File staged=new File(games,id);staged.mkdir();
  Files.write(new File(staged,"track.bin").toPath(),new byte[2352]);
  Files.writeString(new File(staged,"disc.cue").toPath(),"FILE track.bin BINARY\n TRACK 01 AUDIO\n INDEX 01 00:00:00\n");
  var boot=CdBootMedia.prepare(staged,"disc.cue",0);
  File game=new File(games,java.util.UUID.randomUUID().toString());game.mkdir();
  Path moved=Files.move(staged.toPath(),new File(game,"media-import-"+id).toPath());
  Path cue=moved.resolve(boot.entry());String ref=MediaManifest.references(cue.getFileName().toString(),Files.readString(cue)).get(0);
  Path link=cue.getParent().resolve(ref);
  assertFalse(Files.readSymbolicLink(link).isAbsolute());assertEquals(2352,Files.size(link));
  assertTrue(Files.isSameFile(moved.resolve("track.bin"),link));assertEquals(0,CdBootMedia.repairRelocatedLinks(game));
 }
 @Test public void oldAbsoluteAliasesAreRepairedWithoutCopyingOrChangingPayloads()throws Exception {
  File games=temp.newFolder();String id=java.util.UUID.randomUUID().toString();
  Path staged=Files.createDirectory(games.toPath().resolve(id));byte[] data={1,2,3,4};
  Path source=Files.write(staged.resolve("original.bin"),data);
  Path boot=Files.createDirectory(staged.resolve(".play-cd-test"));
  Files.createSymbolicLink(boot.resolve("track0002.bin"),source);
  File game=new File(games,java.util.UUID.randomUUID().toString());game.mkdir();
  Path moved=Files.move(staged,new File(game,"media-import-"+id).toPath());
  Path link=moved.resolve(".play-cd-test/track0002.bin");assertFalse(Files.exists(link));
  assertEquals(1,CdBootMedia.repairRelocatedLinks(game));assertEquals(0,CdBootMedia.repairRelocatedLinks(game));
  assertFalse(Files.readSymbolicLink(link).isAbsolute());assertArrayEquals(data,Files.readAllBytes(link));
  assertTrue(Files.isSameFile(link,moved.resolve("original.bin")));assertFalse(Files.exists(staged));
 }
 @Test public void relocationRepairDoesNotFollowEscapingOrUnrelatedAliases()throws Exception {
  File games=temp.newFolder(),game=new File(games,"game");game.mkdir();String id=java.util.UUID.randomUUID().toString();
  Path media=Files.createDirectory(new File(game,"media-import-"+id).toPath());
  Path boot=Files.createDirectory(media.resolve(".play-cd-test"));
  Path outside=Files.write(games.toPath().resolve("outside.bin"),new byte[]{1});
  Files.createSymbolicLink(boot.resolve("unrelated.bin"),outside);
  assertEquals(0,CdBootMedia.repairRelocatedLinks(game));assertEquals(outside,Files.readSymbolicLink(boot.resolve("unrelated.bin")));
  Files.createSymbolicLink(media.resolve("escape.bin"),outside);
  Path old=games.toPath().resolve(id).resolve("escape.bin");Files.createSymbolicLink(boot.resolve("track0002.bin"),old);
  try {CdBootMedia.repairRelocatedLinks(game);fail();}catch(IOException expected){}
  assertEquals(old,Files.readSymbolicLink(boot.resolve("track0002.bin")));assertArrayEquals(new byte[]{1},Files.readAllBytes(outside));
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
  assertEquals("232",CoreSettings.defaults("pcecd").get(CoreSettings.PCE_LAST_SCANLINE));
  assertEquals("242",CoreSettings.pceCdLastScanline(false));
 }
}
