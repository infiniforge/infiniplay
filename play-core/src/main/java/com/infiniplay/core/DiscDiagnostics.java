package com.infiniplay.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.*;

/** Bounded metadata/header inspection for reports, never a boot or type-selection heuristic. */
public final class DiscDiagnostics {
 private DiscDiagnostics() {}
 private static final Pattern FILE=Pattern.compile("(?i)^FILE\\s+(?:\"([^\"]+)\"|(\\S+))\\s+(\\S+)\\s*$");
 private static final Pattern TRACK=Pattern.compile("(?i)^TRACK\\s+(\\d+)\\s+(\\S+)\\s*$");
 private static final Pattern INDEX=Pattern.compile("(?i)^INDEX\\s+0?1\\s+(\\d+):(\\d+):(\\d+)\\s*$");
 private static File inside(File root,String relative)throws IOException {
  File file=new File(root,MediaManifest.path(relative)).getCanonicalFile();
  File allowed=root.getName().startsWith(".play-cd-")?root.getParentFile():root;
  if(!file.toPath().startsWith(allowed.getCanonicalFile().toPath()))throw new IOException("Reference escapes working directory");
  return file;
 }
 public static String describe(File entry)throws IOException {
  StringBuilder out=new StringBuilder();
  out.append("Entry: ").append(entry.getName()).append("; bytes=").append(entry.length()).append("; path characters=").append(entry.getAbsolutePath().length()).append('\n');
  if(!entry.isFile())return out.append("MISSING entry\n").toString();
  if(!entry.getName().toLowerCase(Locale.ROOT).endsWith(".cue")) {
   if(entry.getName().toLowerCase(Locale.ROOT).endsWith(".m3u")) {
    if(entry.length()>1024*1024)return out.append("Manifest exceeds 1 MiB\n").toString();
    for(String ref:MediaManifest.references(entry.getName(),new String(Files.readAllBytes(entry.toPath()),StandardCharsets.UTF_8))) {
     File file=inside(entry.getParentFile(),ref);out.append("Disc reference: ").append(ref).append("; exists=").append(file.isFile()).append("; bytes=").append(file.length()).append('\n');
     if(out.length()>24000)break;
    }
   } else out.append(probe(entry,0,0));
   return DiagnosticText.clean(out.toString(),32768);
  }
  if(entry.length()>1024*1024)return out.append("CUE exceeds 1 MiB\n").toString();
  String text=new String(Files.readAllBytes(entry.toPath()),StandardCharsets.UTF_8);
  File file=null;String type="";int sector=0;int tracks=0,data=0;boolean inspected=false;
  for(String raw:text.replace("\ufeff","").split("\\R")) {
   String line=raw.trim();Matcher f=FILE.matcher(line),t=TRACK.matcher(line),i=INDEX.matcher(line);
   if(f.matches()) {
    String ref=MediaManifest.path(f.group(1)!=null?f.group(1):f.group(2));file=inside(entry.getParentFile(),ref);type=f.group(3);
    out.append("FILE ").append(ref).append(' ').append(type).append("; exists=").append(file.isFile()).append("; bytes=").append(file.length()).append("; path characters=").append(file.getAbsolutePath().length()).append('\n');
    if(line.length()>=126)out.append("WARNING: FILE line exceeds legacy 128-byte CD parser buffer\n");
    if(file.getAbsolutePath().length()>=255)out.append("WARNING: path exceeds legacy 256-byte CD parser buffer\n");
   } else if(t.matches()) {
    tracks++;inspected=false;String mode=t.group(2).toUpperCase(Locale.ROOT);
    sector=mode.equals("AUDIO")?2352:mode.endsWith("/2048")?2048:mode.endsWith("/2336")?2336:2352;
    if(!mode.equals("AUDIO"))data++;
    out.append(line).append('\n');
   } else if(i.matches()) {
    out.append(line).append('\n');
    if(file!=null && file.isFile() && !inspected && tracks<=99) {
     inspected=true;
     try {
      long minute=Long.parseLong(i.group(1)),second=Long.parseLong(i.group(2)),frame=Long.parseLong(i.group(3));
      if(minute>999 || second>=60 || frame>=75)throw new IOException("Invalid CUE time");
      long offset=(minute*4500+second*75+frame)*sector;
      if(type.equalsIgnoreCase("BINARY") || type.equalsIgnoreCase("MOTOROLA"))out.append(probe(file,offset,sector));
      else out.append("Encoded audio FILE: offset is a decoded timeline, not an encoded byte offset\n");
     } catch(Exception error) {out.append("Probe failed: ").append(error.getMessage()).append('\n');}
    }
   } else if(line.toUpperCase(Locale.ROOT).startsWith("INDEX ") || line.toUpperCase(Locale.ROOT).startsWith("PREGAP "))out.append(line).append('\n');
   if(out.length()>24000) {out.append("[layout truncated]\n");break;}
  }
  out.append("Tracks=").append(tracks).append("; data tracks=").append(data).append('\n');
  if(data==0)out.append("WARNING: CUE declares no data tracks\n");
  return DiagnosticText.clean(out.toString(),32768);
 }
 private static String probe(File file,long offset,int sector)throws IOException {
  if(offset<0 || offset>=file.length())return "WARNING: INDEX 01 byte offset="+offset+" outside file\n";
  byte[] header=new byte[64];int n;
  try(RandomAccessFile in=new RandomAccessFile(file,"r")) {in.seek(offset);n=in.read(header);}
  if(n<0)return "No header bytes\n";
  String text=new String(header,0,n,StandardCharsets.ISO_8859_1);
  boolean sync=n>=16 && header[0]==0 && header[11]==0;
  for(int j=1;j<11 && sync;j++)sync=header[j]==(byte)255;
  boolean zero=true;for(int j=0;j<n;j++)if(header[j]!=0)zero=false;
  StringBuilder out=new StringBuilder("INDEX 01 probe: byte offset=").append(offset).append("; sector bytes=").append(sector).append("; raw CD sync=").append(sync).append("; zero header=").append(zero).append('\n');
  out.append("Sega CD boot signature=").append(text.startsWith("SEGADISCSYSTEM") || (n>=32 && text.substring(16).startsWith("SEGADISCSYSTEM")))
   .append("; Saturn boot signature=").append(text.startsWith("SEGA SEGASATURN") || (n>=32 && text.substring(16).startsWith("SEGA SEGASATURN"))).append('\n');
  if(sync)out.append("Raw sector mode=").append(header[15]&255).append('\n');
  if(sector>0)out.append("File size remainder for declared sector size=").append(file.length()%sector).append('\n');
  return out.toString();
 }
}
