package com.infiniplay.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.*;

/** Region policy and bounded inspection of private, already-imported media. */
public final class MediaRegion {
 private MediaRegion() {}
 public enum Region {
  JAPAN("Japan"), USA("North America"), EUROPE("Europe"), KOREA("South Korea"),
  ASIA_NTSC("Asia (NTSC)"), ASIA_PAL("Asia (PAL)"), BRAZIL("Brazil"), LATIN_AMERICA("Latin America"), JAPAN_PAL("Japan PAL"),
  DENDY("Dendy"), AUSTRALIA("Australia"), CHINA("China"), TAIWAN("Taiwan");
  public final String title;
  Region(String title){this.title=title;}
 }
 public record Detection(Region region,String detail) {}
 /** Systems with a frontend region policy; other cores retain their native region handling. */
 public static boolean supported(Console system){return switch(system) {
  case SEGACD,SATURN,PSX,MEGADRIVE,SEGA32X,MASTERSYSTEM,GAMEGEAR,SG1000,NES,FDS,SNES,JAGUAR,THREEDO,NEOGEO,THREEDS -> true;
  default -> false;
 };}
 public static boolean requiresChoice(Console system){return switch(system) {
  case SEGACD,SATURN,PSX,THREEDO,NEOGEO -> true;default -> false;
 };}
 public static List<Region> choices(Console system) {
  return switch(system) {
   case SATURN -> List.of(Region.JAPAN,Region.USA,Region.EUROPE,Region.KOREA,Region.ASIA_NTSC,Region.ASIA_PAL,Region.BRAZIL,Region.LATIN_AMERICA);
   case THREEDS -> List.of(Region.JAPAN,Region.USA,Region.EUROPE,Region.AUSTRALIA,Region.CHINA,Region.KOREA,Region.TAIWAN);
   case NES -> List.of(Region.JAPAN,Region.USA,Region.EUROPE,Region.DENDY);
   case SEGA32X -> List.of(Region.JAPAN,Region.USA,Region.EUROPE,Region.JAPAN_PAL);
   case NEOGEO -> List.of(Region.JAPAN,Region.USA,Region.EUROPE,Region.ASIA_NTSC);
   case JAGUAR -> List.of(Region.USA,Region.EUROPE);
   case FDS -> List.of(Region.JAPAN);
   default -> List.of(Region.JAPAN,Region.USA,Region.EUROPE);
  };
 }
 public static String core(String selected,Region region) {
  if(selected.startsWith("segacd_") && region!=null)return switch(region) {
   case JAPAN -> "segacd_jp";case EUROPE -> "segacd_eu";default -> "segacd_us";
  };
  // QuickNES does not implement PAL/Dendy timing; use the bundled compatible core.
  if(selected.equals("quicknes") && (region==Region.EUROPE || region==Region.DENDY))return "fceumm";
  return selected;
 }
 public static boolean pal(Region region) {
  return region==Region.EUROPE || region==Region.AUSTRALIA || region==Region.ASIA_PAL || region==Region.JAPAN_PAL;
 }
 /** Only option keys and values advertised by the pinned cores are used. */
 public static Map<String,String> options(String core,Region region) {
  if(core.equals("beetle_saturn"))return region==null?Map.of():Map.of("beetle_saturn_region",region.title);
  if(core.startsWith("segacd_") && region==null)return Map.of(); // Keep the regional BIOS profile's default.
  if(core.startsWith("segacd_") || Set.of("genesis_plus_gx","sms","gg","sg1000").contains(core))
   return Map.of("genesis_plus_gx_region_detect",region==null||region==Region.JAPAN_PAL?"auto":pal(region)?"pal":region==Region.JAPAN?"ntsc-j":"ntsc-u");
  if(core.equals("picodrive_32x"))return Map.of("picodrive_region",region==null?"Auto":region==Region.JAPAN_PAL?"Japan PAL":pal(region)?"Europe":region==Region.JAPAN?"Japan NTSC":"US");
  if(core.equals("fceumm") || core.equals("fceumm_fds"))return Map.of("fceumm_region",region==null?"Auto":region==Region.DENDY?"Dendy":pal(region)?"PAL":"NTSC");
  if(core.equals("snes9x2010"))return Map.of("snes9x_2010_region",region==null?"auto":pal(region)?"pal":"ntsc");
  if(core.equals("pcsx_rearmed"))return Map.of("pcsx_rearmed_region",region==null?"auto":pal(region)?"PAL":"NTSC");
  if(core.equals("virtualjaguar"))return region==null?Map.of("virtualjaguar_pertitle_defaults","enabled"):
   Map.of("virtualjaguar_pal",pal(region)?"enabled":"disabled","virtualjaguar_pertitle_defaults","disabled");
  if(core.equals("opera"))return Map.of("opera_region",pal(region)?"pal1":"ntsc");
  if(core.equals("geolith_aes") || core.equals("geolith_mvs"))return Map.of("geolith_region",region==Region.JAPAN?"jp":region==Region.EUROPE?"eu":region==Region.ASIA_NTSC?"as":"us");
  if(core.equals("citra"))return Map.of("citra_region_value",region==null?"Auto":region==Region.USA?"USA":region==Region.KOREA?"Korea":region.title);
  return Map.of();
 }
 private static final Pattern FILE=Pattern.compile("(?i)^FILE\\s+(?:\"([^\"]+)\"|(\\S+))\\s+(\\S+)\\s*$");
 private static final Pattern TRACK=Pattern.compile("(?i)^TRACK\\s+\\d+\\s+(\\S+)\\s*$");
 private static final Pattern INDEX=Pattern.compile("(?i)^INDEX\\s+0?1\\s+(\\d+):(\\d+):(\\d+)\\s*$");
 private record Data(File file,long start,int sector,int payload) {}
 private static File inside(File root,File file)throws IOException {
  File value=file.getCanonicalFile();
  if(!value.toPath().startsWith(root.getCanonicalFile().toPath()) || !value.isFile())throw new IOException("Missing or unsafe region-probe file");
  return value;
 }
 private static String text(File file)throws IOException {
  if(file.length()>1024*1024)throw new IOException("Region descriptor exceeds 1 MiB");
  return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8).replace("\ufeff","");
 }
 public interface DiscReads {void readFully(File file,long offset,byte[] bytes)throws IOException;}
 private static void fileRead(File file,long offset,byte[] bytes)throws IOException {
  try(var input=new RandomAccessFile(file,"r")){input.seek(offset);input.readFully(bytes);}
 }
 public static Detection inspect(Console system,File gameDirectory,File entry) {
  return inspect(system,gameDirectory,entry,MediaRegion::fileRead);
 }
 public static Detection inspect(Console system,File gameDirectory,File entry,DiscReads reads) {
  if(!supported(system))return new Detection(null,"No regional BIOS policy for this system");
  try {
   File file=inside(gameDirectory,entry);
   if(system==Console.SEGACD || system==Console.SATURN || system==Console.PSX)return inspectDisc(system,gameDirectory,file,0,reads);
   return CartridgeRegion.inspect(system,file);
  }
  catch(IOException|IllegalArgumentException error){return new Detection(null,"Region unavailable: "+error.getMessage());}
 }
 private static Detection inspectDisc(Console system,File root,File entry,int depth,DiscReads reads)throws IOException {
  if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Region inspection cancelled");
  String ext=entry.getName().substring(entry.getName().lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
  if(ext.equals("m3u")) {
   if(depth!=0)throw new IOException("Nested region playlist");
   Detection found=null;
   for(String ref:MediaManifest.references(entry.getName(),text(entry))) {
    Detection next=inspectDisc(system,root,inside(root,new File(entry.getParentFile(),ref)),depth+1,reads);
    if(next.region()==null)return next;
    if(found!=null && found.region()!=next.region())return new Detection(null,"Playlist contains different media regions");
    found=next;
   }
   return found==null?new Detection(null,"Empty playlist"):found;
  }
  Data data=null;
  if(ext.equals("cue")) {
   File file=null;String type="",mode="";
   for(String raw:text(entry).split("\\R")) {
    String line=raw.trim();Matcher f=FILE.matcher(line),t=TRACK.matcher(line),i=INDEX.matcher(line);
    if(f.matches()){file=new File(entry.getParentFile(),MediaManifest.path(f.group(1)!=null?f.group(1):f.group(2)));type=f.group(3);mode="";}
    else if(t.matches())mode=t.group(1).toUpperCase(Locale.ROOT);
    else if(i.matches() && !mode.isEmpty() && !mode.equals("AUDIO")) {
     if(file==null || !type.equalsIgnoreCase("BINARY"))throw new IOException("Unsupported data FILE type");
     int sector,payload;
     switch(mode) {
      case "MODE1/2048","MODE2/2048" -> {sector=2048;payload=0;}
      case "MODE1/2352" -> {sector=2352;payload=16;}
      case "MODE2/2352" -> {sector=2352;payload=24;}
      case "MODE2/2336" -> {sector=2336;payload=8;}
      default -> throw new IOException("Unsupported data track mode");
     }
     long minute=Long.parseLong(i.group(1)),second=Long.parseLong(i.group(2)),frame=Long.parseLong(i.group(3));
     if(minute>999 || second>=60 || frame>=75)throw new IOException("Invalid data track time");
     data=new Data(inside(root,file),(minute*4500+second*75+frame)*sector,sector,payload);break;
    }
   }
  } else if(Set.of("iso","bin","img").contains(ext)) {
   byte[] head=new byte[16];if(entry.length()<16)return new Detection(null,"Short disc header");reads.readFully(entry,0,head);
   boolean sync=head[0]==0 && head[11]==0;for(int j=1;j<11 && sync;j++)sync=head[j]==(byte)255;
   if(sync && head[15]!=1 && head[15]!=2)return new Detection(null,"Unrecognized raw sector mode");
   data=new Data(entry,0,sync?2352:2048,sync?(head[15]==1?16:24):0);
  }
  if(data==null)return new Detection(null,"Media region is not readable from this format");
  byte[] boot=sector(data,0,reads);
  if(system==Console.SEGACD && starts(boot,"SEGADISCSYSTEM")) {
   int marker=boot[0x20b]&255;
   // Security-code byte used by the pinned Genesis Plus GX region detector.
   Region region=marker==0x64?Region.EUROPE:marker==0xa1?Region.JAPAN:Region.USA;
   return new Detection(region,"Sega CD security header");
  }
  if(system==Console.SATURN && starts(boot,"SEGA SEGASATURN")) {
   String areas=new String(boot,0x40,16,StandardCharsets.US_ASCII);
   // Same priority as the pinned core for multi-region discs.
   String codes="UJKEBTAL";
   Region[] regions={Region.USA,Region.JAPAN,Region.KOREA,Region.EUROPE,Region.BRAZIL,Region.ASIA_NTSC,Region.ASIA_PAL,Region.LATIN_AMERICA};
   for(int i=0;i<codes.length();i++)if(areas.indexOf(codes.charAt(i))>=0)return new Detection(regions[i],"Saturn area header: "+areas.trim());
  }
  if(system==Console.PSX) {
   String license=new String(sector(data,4,reads),StandardCharsets.US_ASCII);
   if(license.startsWith("          Licensed  by          Sony Computer Entertainment")) {
    String territory=license.substring(60,80);
    Region region=territory.startsWith("of America") || territory.startsWith("Amer  ica")?Region.USA:
      territory.startsWith("Euro pe")?Region.EUROPE:territory.startsWith("Inc.")?Region.JAPAN:null;
    return new Detection(region,"PlayStation license sector");
   }
  }
  return new Detection(null,"No recognized regional media header");
 }
 private static boolean starts(byte[] data,String prefix){return new String(data,0,prefix.length(),StandardCharsets.US_ASCII).equals(prefix);}
 private static byte[] sector(Data data,int lba,DiscReads reads)throws IOException {
  long at=data.start()+lba*(long)data.sector()+data.payload();byte[] result=new byte[2048];
  if(at<0 || at>data.file().length()-result.length)throw new IOException("Region header outside data track");
  reads.readFully(data.file(),at,result);
  return result;
 }
}
