package com.infiniplay.core;

import java.util.*;
import java.util.regex.*;

/** Conservative ISO + numbered MP3 layout proposal. Original gap/index data is unavailable. */
public final class NumberedDisc {
 private NumberedDisc() {}
 private static final Pattern NAME=Pattern.compile("(?i)^(.*\\D)?(\\d{1,2})(\\D*)\\.(iso|mp3)$");
 public record Layout(List<String> files,String cue) {public Layout {files=List.copyOf(files);}}
 public static boolean firstIso(String path) {
  Matcher m=NAME.matcher(path.substring(path.lastIndexOf('/')+1));
  return m.matches() && m.group(4).equalsIgnoreCase("iso") && Integer.parseInt(m.group(2))==1;
 }
 public static Layout propose(Collection<String> paths,String selected) {
  selected=MediaManifest.path(selected);if(!firstIso(selected))return null;
  String parent=selected.contains("/")?selected.substring(0,selected.lastIndexOf('/')+1):"";
  Matcher base=NAME.matcher(selected.substring(parent.length()));base.matches();
  String prefix=Objects.toString(base.group(1),"");
  TreeMap<Integer,String> tracks=new TreeMap<>();
  for(String raw:paths) {
   String path=MediaManifest.path(raw);if(!path.startsWith(parent) || path.substring(parent.length()).contains("/"))continue;
   Matcher m=NAME.matcher(path.substring(parent.length()));
   if(!m.matches() || !Objects.toString(m.group(1),"").equalsIgnoreCase(prefix))continue;
   int number=Integer.parseInt(m.group(2));
   if(number<1 || number>99 || (number==1)!=m.group(4).equalsIgnoreCase("iso"))
    throw new IllegalArgumentException("Numbered disc needs ISO track 01 followed by MP3 tracks 02–99");
   String leaf=path.substring(parent.length());
   if(leaf.contains("\""))throw new IllegalArgumentException("A CUE filename cannot contain quotes");
   if(tracks.putIfAbsent(number,leaf)!=null)throw new IllegalArgumentException("Ambiguous numbered CD track "+number);
  }
  if(tracks.size()<2)return null;
  StringBuilder cue=new StringBuilder("REM ESTIMATED ISO/MP3 LAYOUT; ORIGINAL INDICES AND GAPS UNAVAILABLE\n");
  int expected=1;
  for(var entry:tracks.entrySet()) {
   if(entry.getKey()!=expected++)throw new IllegalArgumentException("Missing numbered CD track "+(expected-1));
   boolean data=entry.getKey()==1;
   cue.append("FILE \"").append(entry.getValue()).append(data?"\" BINARY\n":"\" MP3\n");
   cue.append(String.format(Locale.ROOT,"  TRACK %02d %s\n",entry.getKey(),data?"MODE1/2048":"AUDIO"));
   if(!data)cue.append("    PREGAP 00:02:00\n");
   cue.append("    INDEX 01 00:00:00\n");
  }
  return new Layout(new ArrayList<>(tracks.values()),cue.toString());
 }
}
