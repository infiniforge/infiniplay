package com.infiniplay.core;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.infiniforge.vault.disc.NrgImage;

/** Normalize staged NRG media only. Source resolution and grants stay in InfiniSelect. */
public final class NrgMedia {
 private NrgMedia() {}
 public record Prepared(String entry,long extraBytes) {}
 private static String readManifest(Path file)throws IOException {
  if(Files.size(file)>1024*1024)throw new IOException("Media manifest is too large");
  return new String(Files.readAllBytes(file),StandardCharsets.UTF_8);
 }
 private static boolean nrg(String path) {return path.toLowerCase(Locale.ROOT).endsWith(".nrg");}
 public static boolean needsPreparation(File directory,String entry)throws IOException {
  entry=MediaManifest.path(entry);
  if(nrg(entry))return true;
  if(!entry.toLowerCase(Locale.ROOT).endsWith(".m3u"))return false;
  for(String ref:MediaManifest.references(entry,readManifest(directory.toPath().resolve(entry))))if(nrg(ref))return true;
  return false;
 }
 public static Prepared prepare(File directory,String entry,Console system,long budget)throws IOException {
  Path root=directory.toPath().toAbsolutePath().normalize();
  entry=MediaManifest.path(entry);
  List<Path> files;
  try(var paths=Files.walk(root)) {
   files=paths.filter(p->Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)).collect(java.util.stream.Collectors.toList());
  }
  if(files.size()>MediaManifest.MAX_FILES)throw new IOException("Too many staged media files");
  Set<String> candidates=new LinkedHashSet<>();List<Path> playlists=new ArrayList<>();
  if(nrg(entry))candidates.add(entry);
  for(Path path:files)if(path.toString().toLowerCase(Locale.ROOT).endsWith(".m3u")) {
   playlists.add(path);
   for(String ref:MediaManifest.references(path.getFileName().toString(),readManifest(path)))if(nrg(ref)) {
    candidates.add(MediaManifest.path(root.relativize(path.getParent().resolve(ref).normalize()).toString()));
   }
  }
  if(candidates.isEmpty())return new Prepared(entry,0);
  if(!EnumSet.of(Console.PSX,Console.SATURN,Console.SEGACD,Console.PCECD,Console.THREEDO).contains(system))
   throw new IOException("NRG import requires a supported CD system (PlayStation, Saturn, Sega CD, PC Engine CD or 3DO)");
  Map<String,String> replacements=new HashMap<>();long used=0;int count=files.size();
  for(String relative:candidates) {
   Path input=root.resolve(relative);
   var layout=NrgImage.inspect(input.toFile());
   count+=layout.tracks().size()+1;
   if(count>MediaManifest.MAX_FILES)throw new IOException("Too many normalized track files");
   String result=MediaManifest.path(relative+".tracks/disc.cue");
   File cue=NrgImage.normalize(input.toFile(),root.resolve(result).getParent().toFile(),budget-used);
   for(var track:layout.tracks())used=Math.addExact(used,track.bytes());
   used=Math.addExact(used,cue.length());
   if(used>budget)throw new IOException("Normalized media set exceeds 8 GiB");
   replacements.put(relative,result);
  }
  for(Path playlist:playlists) {
   StringBuilder out=new StringBuilder();
   for(String raw:readManifest(playlist).replace("\ufeff","").split("\\R",-1)) {
    String line=raw.trim();
    if(!line.isEmpty() && !line.startsWith("#")) {
     String key=MediaManifest.path(root.relativize(playlist.getParent().resolve(MediaManifest.path(line)).normalize()).toString());
     String replacement=replacements.get(key);
     if(replacement!=null)raw=MediaManifest.path(playlist.getParent().relativize(root.resolve(replacement)).toString());
    }
    out.append(raw).append('\n');
   }
   Files.write(playlist,out.toString().getBytes(StandardCharsets.UTF_8));
  }
  return new Prepared(replacements.getOrDefault(entry,entry),used);
 }
}
