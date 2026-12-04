package com.infiniplay.core;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class NumberedDiscTest {
 @Test public void proposesNumericOrderWithExplicitEstimatedGaps() {
  var files=new ArrayList<String>();files.add("folder/Game Track 01.iso");
  for(int i=12;i>=2;i--)files.add("folder/Game Track "+String.format("%02d",i)+".mp3");
  var layout=NumberedDisc.propose(files,files.get(0));
  assertEquals(12,layout.files().size());assertEquals("Game Track 02.mp3",layout.files().get(1));
  assertTrue(layout.cue().contains("REM ESTIMATED"));assertTrue(layout.cue().contains("TRACK 01 MODE1/2048"));
  assertEquals(11,layout.cue().split("PREGAP 00:02:00",-1).length-1);
  assertEquals(12,MediaManifest.references("disc.cue",layout.cue()).size());
 }
 @Test public void onlyIncludesMatchingGroupInSameDirectory() {
  var layout=NumberedDisc.propose(List.of("a/Track 01.iso","a/Track 02.MP3","a/other 03.mp3","b/Track 03.mp3"),"a/Track 01.iso");
  assertEquals(List.of("Track 01.iso","Track 02.MP3"),layout.files());
  assertNull(NumberedDisc.propose(List.of("Track 01.iso","music.mp3"),"Track 01.iso"));
  assertFalse(NumberedDisc.firstIso("Game 1994.iso"));
  assertEquals(2,NumberedDisc.propose(List.of("01 - Data.iso","02 - Music.mp3"),"01 - Data.iso").files().size());
 }
 @Test public void missingDuplicateOrSecondDataTracksAreErrors() {
  for(var files:List.of(List.of("Track 01.iso","Track 03.mp3"),List.of("Track 01.iso","Track 2.mp3","Track 02.mp3"),List.of("Track 01.iso","Track 02.iso","Track 03.mp3")))
   assertThrows(IllegalArgumentException.class,()->NumberedDisc.propose(files,"Track 01.iso"));
 }
 @Test public void requiresDataTrackOneAndSafeNames() {
  assertNull(NumberedDisc.propose(List.of("Track 02.iso","Track 03.mp3"),"Track 02.iso"));
  assertThrows(IllegalArgumentException.class,()->NumberedDisc.propose(List.of("Track 01.iso","../Track 02.mp3"),"Track 01.iso"));
  assertThrows(IllegalArgumentException.class,()->NumberedDisc.propose(List.of("a\"01.iso","a\"02.mp3"),"a\"01.iso"));
 }
}
