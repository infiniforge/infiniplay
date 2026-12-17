package com.infiniplay.core;
import java.util.*;
import java.io.IOException;
import org.infiniforge.vault.disc.CdrdaoToc;

/** Stable entry selection; descriptor companions are never mistaken for separate games. */
public final class ArchiveMedia {
 private ArchiveMedia() {}
 public static boolean playable(String path) {
  if(MediaSystem.fromFilename(path,null)!=null)return true;
  String ext=path.substring(path.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
  return Set.of("bin","rom","iso","cue","toc","ccd","m3u","chd","pbp","nrg","exe","elf","img","dsk","atr","adf","3do","opera").contains(ext);
 }
 public static String find(Collection<String> paths,String parent,String reference) {
  String prefix=parent.contains("/")?parent.substring(0,parent.lastIndexOf('/')+1):"";
  String wanted=MediaManifest.path(prefix+MediaManifest.path(reference));
  if(paths.contains(wanted))return wanted;
  List<String> matches=new ArrayList<>();
  for(String path:paths)if(path.equalsIgnoreCase(wanted))matches.add(path);
  if(matches.isEmpty())return null;
  if(matches.size()!=1)throw new IllegalArgumentException("Ambiguous archive member: "+wanted);
  return matches.get(0);
 }
 public static String resolve(Collection<String> paths,String parent,String reference) {
  String result=find(paths,parent,reference);
  if(result==null)throw new IllegalArgumentException("Missing archive member: "+reference);
  return result;
 }
 public static String first(Collection<String> paths,Map<String,String> descriptors) {
  return first(paths,descriptors,false);
 }
 public static String first(Collection<String> paths,Map<String,String> descriptors,boolean optionalAudio) {
  Set<String> companions=new HashSet<>();
  for(var descriptor:descriptors.entrySet()) {
   String name=descriptor.getKey(),text=descriptor.getValue();
   List<String> references=MediaManifest.references(name,text);
   Set<String> audio=Set.of();
   String ext=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
   if(optionalAudio && Set.of("cue","toc").contains(ext)) {
    try {
     audio=CdrdaoToc.recognizes(text)?CueAudio.audioOnlySources(CdrdaoToc.parse(text)):CueAudio.audioOnlySectors(text).keySet();
    } catch(IOException error) {throw new IllegalArgumentException(error.getMessage(),error);}
   }
   for(String ref:references) {
    String member=audio.contains(ref)?find(paths,name,ref):resolve(paths,name,ref);
    if(member!=null)companions.add(member);
   }
  }
  return paths.stream().filter(ArchiveMedia::playable).filter(p->!companions.contains(p))
   .filter(p->!p.toLowerCase(Locale.ROOT).endsWith(".m3u") ||
       MediaManifest.references(p,descriptors.getOrDefault(p,"")).stream().allMatch(ArchiveMedia::playable))
   .sorted(String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder())).findFirst()
   .orElseThrow(()->new IllegalArgumentException("Archive contains no supported ROM or disc image"));
 }
}
