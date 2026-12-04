package com.infiniplay.core;
import java.io.*;
import java.nio.file.*;
/** Generated data only: expose the legacy CUE filename failure and its private alias fix. */
public final class CdBootSmoke {
 public static void main(String[] args)throws Exception {
  File root=new File(args[0]);root.mkdirs();
  String name="data track with a filename longer than the core CUE line buffer "+"x".repeat(90)+".bin";
  File data=new File(root,name);
  try(var out=new RandomAccessFile(data,"rw")){out.setLength(2048*300);out.writeBytes("SEGADISCSYSTEM");}
  File cue=new File(root,"original.cue");
  Files.write(cue.toPath(),("FILE \""+name+"\" BINARY\n TRACK 01 MODE1/2048\n INDEX 01 00:00:00\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
  var result=CdBootMedia.prepare(root,cue.getName(),data.length());
  System.out.println(cue.getAbsolutePath());System.out.println(new File(root,result.entry()).getAbsolutePath());
  String toc="CD_ROM\nTRACK MODE1\nDATAFILE \""+name+"\" 00:04:00\nTRACK AUDIO\nSILENCE 00:02:00\nFILE \""+name+"\" 0 00:00:01\nSTART 00:02:00\n";
  File normalized=org.infiniforge.vault.disc.CdrdaoToc.normalize(toc,root,new File(root,"toc-normalized"),2*1024*1024);
  var normalizedBoot=CdBootMedia.prepare(root,root.toPath().relativize(normalized.toPath()).toString(),data.length());
  System.out.println(new File(root,normalizedBoot.entry()).getAbsolutePath());
 }
}
