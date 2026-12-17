package com.infiniplay.core;
import java.io.*;
import java.util.*;
import java.util.regex.*;
import org.infiniforge.vault.disc.CdrdaoToc;

/** CUE FILE rewrites only. Actual decoding and PCM conversion belong in libinfinisound. */
public final class CueAudio {
 private CueAudio() {}
 public interface Converter { String convert(String reference, boolean bigEndian) throws IOException; }
 private static final Pattern FILE=Pattern.compile("(?i)^\\s*FILE\\s+(?:\"([^\"]+)\"|(\\S+))\\s+(\\S+)\\s*$");
 private static final Pattern TRACK=Pattern.compile("(?i)^\\s*TRACK\\s+\\d+\\s+(\\S+)\\s*$");
 private static final Pattern TRACK_INDEX=Pattern.compile("(?i)^\\s*INDEX\\s+(\\d+)\\s+(\\d{1,2}):(\\d{1,2}):(\\d{1,2})\\s*$");
 private static final Pattern INDEX=Pattern.compile("(?i)^\\s*INDEX\\s+\\d+\\s+(\\d{1,2}):(\\d{1,2}):(\\d{1,2})\\s*$");
 /** Minimum file length that preserves every declared index when audio is unavailable. */
 public static Map<String,Long> audioOnlySectors(String text) {
  Map<String,Long> audio=new LinkedHashMap<>();Set<String> data=new HashSet<>();
  String ref=null;boolean audioTrack=false;
  for(String line:text.replace("\ufeff","").split("\\R")) {
   Matcher file=FILE.matcher(line),track=TRACK.matcher(line),index=INDEX.matcher(line);
   if(file.matches()) {
    ref=MediaManifest.path(file.group(1)!=null?file.group(1):file.group(2));audioTrack=false;
   } else if(ref!=null && track.matches()) {
    audioTrack=track.group(1).equalsIgnoreCase("AUDIO");
    if(audioTrack)audio.putIfAbsent(ref,1L);else data.add(ref);
   } else if(audioTrack && index.matches()) {
    long sector=(Long.parseLong(index.group(1))*60+Long.parseLong(index.group(2)))*75+Long.parseLong(index.group(3));
    audio.merge(ref,sector+1,Math::max);
   }
  }
  data.forEach(audio::remove);
  return audio;
 }
 /** Byte offset of the trailing audio in a mixed BINARY file with uniform 2352-byte sectors. */
 public static Map<String,Long> trailingRawAudio(String text) {
  Map<String,Long> result = new LinkedHashMap<>();
  Set<String> seen = new HashSet<>(), repeated = new HashSet<>();
  String[] lines = text.replace("\ufeff", "").split("\\R");
  for (int i = 0; i < lines.length; i++) {
   Matcher file = FILE.matcher(lines[i]);
   if (!file.matches()) continue;
   String path = MediaManifest.path(file.group(1) != null ? file.group(1) : file.group(2));
   if (!seen.add(path)) repeated.add(path);
   if (!file.group(3).equalsIgnoreCase("BINARY")) continue;
   boolean data = false, audio = false, valid = true;
   long audioStart = -1, lastIndex = -1;
   for (int j = i + 1; j < lines.length && !FILE.matcher(lines[j]).matches(); j++) {
    Matcher track = TRACK.matcher(lines[j]), index = TRACK_INDEX.matcher(lines[j]);
    if (track.matches()) {
     String mode = track.group(1).toUpperCase(Locale.ROOT);
     if (mode.equals("AUDIO")) audio = true;
     else if (!audio && Set.of("MODE1/2352", "MODE2/2352", "CDI/2352").contains(mode)) data = true;
     else { valid = false; break; }
    } else if (index.matches()) {
     long minute = Long.parseLong(index.group(2)), second = Long.parseLong(index.group(3));
     long frame = Long.parseLong(index.group(4)), sector = (minute * 60 + second) * 75 + frame;
     if (second >= 60 || frame >= 75 || sector < lastIndex) { valid = false; break; }
     lastIndex = sector;
     if (audio && audioStart < 0) {
      if (!Set.of("0", "00", "1", "01").contains(index.group(1))) { valid = false; break; }
      audioStart = sector;
     }
    }
   }
   if (valid && data && audioStart > 0) result.put(path, audioStart * 2352);
  }
  repeated.forEach(result::remove);
  return result;
 }
 /** Sources that can be replaced with silence without losing disc data. */
 public static Set<String> audioOnlySources(CdrdaoToc.Layout layout) {
  Set<String> audio=new HashSet<>(),data=new HashSet<>();
  for(var track:layout.tracks()) {
   String source=MediaManifest.path(track.source());
   (track.cueMode().equals("AUDIO")?audio:data).add(source);
  }
  audio.removeAll(data);
  return audio;
 }
 public record FileRef(String path,String type) {}
 public interface FileConverter { FileRef convert(String reference,boolean bigEndian)throws IOException; }
 public static String rewrite(String text,Converter converter)throws IOException {
  return rewriteFiles(text,(ref,be)->new FileRef(converter.convert(ref,be),"WAVE"));
 }
 public static String rewriteFiles(String text,FileConverter converter)throws IOException {
  return rewriteFiles(text,converter,null);
 }
 public static String rewriteFiles(String text,FileConverter converter,FileConverter binaryConverter)throws IOException {
  MediaManifest.references("disc.cue",text);
  String[] lines=text.replace("\ufeff","").split("\\R",-1);
  for(int i=0;i<lines.length;i++) {
   Matcher file=FILE.matcher(lines[i]);if(!file.matches())continue;
   String ref=MediaManifest.path(file.group(1)!=null?file.group(1):file.group(2));
   String type=file.group(3).toUpperCase(Locale.ROOT);
   if(type.equals("BINARY")) {
    if(binaryConverter!=null) {FileRef mapped=binaryConverter.convert(ref,false);lines[i]="FILE \""+MediaManifest.path(mapped.path())+"\" "+mapped.type();}
    continue;
   } // Interleaved raw data/audio tracks stay byte exact.
   int tracks=0;
   for(int j=i+1;j<lines.length && !FILE.matcher(lines[j]).matches();j++) {
    Matcher track=TRACK.matcher(lines[j]);
    if(track.matches()) {tracks++;if(!track.group(1).equalsIgnoreCase("AUDIO"))throw new IOException("Encoded or MOTOROLA CUE files must contain audio tracks only: "+ref);}
   }
   if(tracks==0)throw new IOException("CUE FILE has no audio tracks: "+ref);
   FileRef result=converter.convert(ref,type.equals("MOTOROLA"));
   String output=MediaManifest.path(result.path());
   if(!Set.of("WAVE","OGG","BINARY").contains(result.type()))throw new IOException("Invalid prepared audio FILE type");
   lines[i]="FILE \""+output+"\" "+result.type();
  }
  return String.join("\n",lines);
 }
}
