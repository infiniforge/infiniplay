package com.infiniplay.core;
import static org.junit.Assert.*;
import java.util.*;
import org.junit.Test;
public class ArchiveMediaTest {
 @Test public void firstGameIsStableAndTracksAreCompanions() {
  var paths=List.of("z/game.nes","a/track01.bin","a/Game.cue","readme.txt");
  assertEquals("a/Game.cue",ArchiveMedia.first(paths,Map.of("a/Game.cue","FILE \"TRACK01.BIN\" BINARY\n TRACK 01 MODE1/2352")));
  assertEquals("A.sms",ArchiveMedia.first(List.of("z.nes","A.sms","readme.txt"),Map.of()));
 }
 @Test public void playlistOwnsItsDiscDescriptors() {
  var paths=List.of("Disc 1.cue","Disc 1.bin","Game.m3u","Disc 2.nrg");
  assertEquals("Game.m3u",ArchiveMedia.first(paths,Map.of("Game.m3u","Disc 1.cue\nDisc 2.nrg","Disc 1.cue","FILE \"Disc 1.bin\" BINARY")));
 }
 @Test public void unrelatedEarlierRomWinsAndAudioPlaylistsAreIgnored() {
  assertEquals("a.nes",ArchiveMedia.first(List.of("z.cue","z.bin","a.nes"),Map.of("z.cue","FILE z.bin BINARY")));
  assertEquals("game.nes",ArchiveMedia.first(List.of("audio.m3u","song.mp3","game.nes"),Map.of("audio.m3u","song.mp3")));
 }
 @Test public void unsafeMissingOrAmbiguousReferencesFail() {
  for(String reference:List.of("../other.nes","missing.bin","track.bin")) {
   try {ArchiveMedia.resolve(List.of("Track.bin","TRACK.BIN"),"disc.cue",reference);fail(reference);}
   catch(IllegalArgumentException expected) {}
  }
 }
 @Test public void gameArchiveCanSkipMissingAudioButRequiresSharedData() {
  String cue="FILE data.bin BINARY\n TRACK 01 MODE1/2352\n TRACK 02 AUDIO\n INDEX 01 01:00:00\n"
      +"FILE missing.wav WAVE\n TRACK 03 AUDIO\n INDEX 01 00:01:25\n";
  assertEquals(Map.of("missing.wav",101L),CueAudio.audioOnlySectors(cue));
  assertEquals("disc.cue",ArchiveMedia.first(List.of("disc.cue","data.bin"),Map.of("disc.cue",cue),true));
  assertThrows(IllegalArgumentException.class,()->ArchiveMedia.first(List.of("disc.cue"),Map.of("disc.cue",cue),true));
 }
 @Test public void encodedAudioRewritesFilesAndPreservesIndexes()throws Exception {
  String cue="FILE \"music.flac\" WAVE\n TRACK 01 AUDIO\n INDEX 01 00:00:00\nFILE \"data.bin\" BINARY\n TRACK 02 MODE1/2352\n";
  String result=CueAudio.rewrite(cue,(ref,be)->{assertFalse(be);assertEquals("music.flac",ref);return "music.flac.cdda/track.wav";});
  assertTrue(result.contains("FILE \"music.flac.cdda/track.wav\" WAVE"));assertTrue(result.contains("INDEX 01 00:00:00"));assertTrue(result.contains("FILE \"data.bin\" BINARY"));
 }
 @Test public void bigEndianAudioIsExplicitAndEncodedDataIsRejected()throws Exception {
  CueAudio.rewrite("FILE track.bin MOTOROLA\n TRACK 01 AUDIO",(ref,be)->{assertTrue(be);return "out.wav";});
  try {CueAudio.rewrite("FILE track.mp3 MP3\n TRACK 01 MODE1/2352",(ref,be)->"out.wav");fail();}catch(java.io.IOException expected){}
 }
}
