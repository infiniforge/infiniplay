package com.infiniplay.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/** Private CD filenames for legacy core parsers with short line/path buffers. */
public final class CdBootMedia {
 private CdBootMedia() {}
 public record Prepared(String entry,long copiedBytes,int links,int files) {}
 private static final Pattern FILE=Pattern.compile("(?i)^FILE\\s+(?:\"([^\"]+)\"|(\\S+))\\s+(\\S+)\\s*$");
 /** Repair only app-generated aliases whose old staging UUID matches their relocated media directory. */
 public static int repairRelocatedLinks(File gameDirectory)throws IOException {
  if(!gameDirectory.isDirectory())return 0;
  Path game=gameDirectory.toPath().toRealPath();int fixed=0;
  try(var children=Files.list(game)) {
   for(Path media:children.collect(java.util.stream.Collectors.toList())) {
    String name=media.getFileName().toString();
    if(!name.startsWith("media-import-") || !Files.isDirectory(media,LinkOption.NOFOLLOW_LINKS))continue;
    String id=name.substring("media-import-".length());
    try {if(!UUID.fromString(id).toString().equals(id))continue;}catch(IllegalArgumentException invalid){continue;}
    Path previous=game.getParent().resolve(id),current=media.toRealPath();
    try(var bootDirectories=Files.list(current)) {
     for(Path boot:bootDirectories.filter(p->p.getFileName().toString().startsWith(".play-cd-") && Files.isDirectory(p,LinkOption.NOFOLLOW_LINKS)).collect(java.util.stream.Collectors.toList())) {
      try(var aliases=Files.list(boot)) {
       for(Path alias:aliases.collect(java.util.stream.Collectors.toList())) {
        if(!Files.isSymbolicLink(alias))continue;
        Path stored=Files.readSymbolicLink(alias);if(!stored.isAbsolute())continue;
        stored=stored.toFile().getCanonicalFile().toPath();
        if(!stored.startsWith(previous))continue;
        Path candidate=current.resolve(previous.relativize(stored)).toRealPath();
        if(!candidate.startsWith(current) || !Files.isRegularFile(candidate))throw new IOException("Missing or unsafe relocated CD track: "+alias.getFileName());
        Path temp=boot.resolve(".link-"+UUID.randomUUID());
        try {
         Files.createSymbolicLink(temp,boot.relativize(candidate));
         Files.move(temp,alias,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);fixed++;
        } finally {Files.deleteIfExists(temp);}
       }
      }
     }
    }
   }
  }
  return fixed;
 }
 public static Prepared prepare(File directory,String entry,long copyBudget)throws IOException {
  return prepare(directory,entry,copyBudget,false);
 }
 public static Prepared prepare(File directory,String entry,long copyBudget,boolean restoreLegacyAudio)throws IOException {
  entry=MediaManifest.path(entry);
  if(!entry.toLowerCase(Locale.ROOT).endsWith(".cue") && !entry.toLowerCase(Locale.ROOT).endsWith(".m3u"))return new Prepared(entry,0,0,0);
  Path root=directory.toPath().toRealPath();
  Path output=Files.createDirectory(root.resolve(".play-cd-"+UUID.randomUUID().toString().substring(0,8)));
  class Builder {
   final Map<Path,String> names=new HashMap<>();long copied;int links,count;
   Path safe(Path base,String ref)throws IOException {
    Path p=base.resolve(MediaManifest.path(ref)).normalize().toRealPath();
    if(!p.startsWith(root.toRealPath()) || !Files.isRegularFile(p))throw new IOException("Missing or unsafe CD reference: "+ref);
    return p;
   }
   String add(Path input)throws IOException {
    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("CD preparation cancelled");
    input=input.toRealPath();if(names.containsKey(input))return names.get(input);
    if(++count>MediaManifest.MAX_FILES)throw new IOException("Too many CD boot files");
    String filename=input.getFileName().toString(),ext=filename.substring(filename.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
    boolean manifest=ext.equals("cue") || ext.equals("m3u");
    String name=String.format(Locale.ROOT,manifest?"disc%04d.%s":"track%04d.%s",count,ext.matches("[a-z0-9]{1,8}")?ext:"bin");
    names.put(input,name);Path target=output.resolve(name);
    if(!manifest) {
     try {Files.createSymbolicLink(target,output.relativize(input));links++;}
     catch(IOException | UnsupportedOperationException unsupported) {
      long size=Files.size(input);
      if(size>copyBudget-copied || directory.getUsableSpace()<size+16*1024*1024L)throw new IOException("Not enough space to prepare short CD filenames",unsupported);
      try(InputStream in=Files.newInputStream(input);OutputStream out=Files.newOutputStream(target,StandardOpenOption.CREATE_NEW)) {
       byte[] buffer=new byte[128*1024];long written=0;
       for(int n;(n=in.read(buffer))!=-1;) {
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("CD preparation cancelled");
        if(n==0)throw new IOException("CD source made no progress");written+=n;
        if(written>size || written>copyBudget-copied)throw new IOException("CD source changed or exceeds copy budget");
        out.write(buffer,0,n);
       }
       if(written!=size)throw new IOException("CD source changed during preparation");
      }
      copied+=size;
     }
     return name;
    }
    if(Files.size(input)>1024*1024)throw new IOException("CD manifest exceeds 1 MiB");
    String text=new String(Files.readAllBytes(input),StandardCharsets.UTF_8);
    StringBuilder result=new StringBuilder();List<String> labels=new ArrayList<>();
    for(String raw:text.replace("\ufeff","").split("\\R")) {
     String line=raw.trim();
     if(ext.equals("m3u")) {
      if(line.isEmpty() || line.startsWith("#"))result.append(line);
      else {result.append(add(safe(input.getParent(),line)));labels.add(line.substring(line.lastIndexOf('/')+1));}
     } else {
      Matcher file=FILE.matcher(line);
      if(file.matches()) {
       String ref=file.group(1)!=null?file.group(1):file.group(2);
       if(restoreLegacyAudio && ref.endsWith(".cdda/track.wav")) {
        String original=ref.substring(0,ref.length()-".cdda/track.wav".length());
        if(Files.isRegularFile(input.getParent().resolve(original)))ref=original;
       }
       result.append("FILE \"").append(add(safe(input.getParent(),ref))).append("\" ").append(file.group(3).toUpperCase(Locale.ROOT));
      } else if(!line.isEmpty()) {
       String[] parts=line.split("\\s+",3);String command=parts[0].toUpperCase(Locale.ROOT);
       if(Set.of("TRACK","INDEX").contains(command) && parts.length==3) {
        result.append(command).append(' ');
        try {result.append(String.format(Locale.ROOT,"%02d",Integer.parseInt(parts[1])));}catch(NumberFormatException error){throw new IOException("Invalid CD track/index",error);}
        result.append(' ').append(parts[2].toUpperCase(Locale.ROOT));
       } else if(Set.of("PREGAP","POSTGAP","FLAGS").contains(command))result.append(line.replaceAll("\\s+"," ").toUpperCase(Locale.ROOT));
       else result.append(line);
      }
     }
     result.append('\n');
    }
    if(ext.equals("cue"))MediaManifest.references(name,result.toString());
    Files.write(target,result.toString().getBytes(StandardCharsets.UTF_8),StandardOpenOption.CREATE_NEW);
    if(!labels.isEmpty())Files.write(output.resolve(name+".labels"),String.join("\n",labels).getBytes(StandardCharsets.UTF_8),StandardOpenOption.CREATE_NEW);
    return name;
   }
  }
  try {
   Builder b=new Builder();String prepared=b.add(b.safe(root,entry));
   return new Prepared(root.relativize(output.resolve(prepared)).toString(),b.copied,b.links,b.count);
  } catch(Exception error) {
   try(var files=Files.walk(output)) {for(Path p:files.sorted(Comparator.reverseOrder()).collect(java.util.stream.Collectors.toList()))Files.deleteIfExists(p);}
   throw error;
  }
 }
}
