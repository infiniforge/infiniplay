package com.infiniplay.core;
import java.io.*;
import java.util.*;
import java.util.regex.*;

/** CUE FILE rewrites only. Actual decoding and PCM conversion belong in libinfinisound. */
public final class CueAudio {
 private CueAudio() {}
 public interface Converter { String convert(String reference, boolean bigEndian) throws IOException; }
 private static final Pattern FILE=Pattern.compile("(?i)^\\s*FILE\\s+(?:\"([^\"]+)\"|(\\S+))\\s+(\\S+)\\s*$");
 private static final Pattern TRACK=Pattern.compile("(?i)^\\s*TRACK\\s+\\d+\\s+(\\S+)\\s*$");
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
