package com.infiniplay.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.infiniplay.core.MediaRegion.Region.*;

/** Small private-file header probes. Unknown data stays unknown; cores keep their own databases. */
final class CartridgeRegion {
 private CartridgeRegion() {}
 private static byte[] read(File file,long offset,int length)throws IOException {
  try(var in=new RandomAccessFile(file,"r")) {
   if(offset<0 || offset>in.length()-length)return new byte[0];
   in.seek(offset);byte[] bytes=new byte[length];in.readFully(bytes);return bytes;
  }
 }
 private static String ascii(byte[] b,int at,int size){return new String(b,at,size,StandardCharsets.US_ASCII);}
 private static MediaRegion.Detection found(MediaRegion.Region region,String detail){return new MediaRegion.Detection(region,detail);}
 static MediaRegion.Detection inspect(Console system,File file)throws IOException {
  String name=file.getName().toLowerCase(Locale.ROOT);
  if(system==Console.FDS)return found(JAPAN,"Famicom Disk System NTSC hardware");
  if(system==Console.NES && name.endsWith(".nes")) {
   byte[] h=read(file,0,16);
   if(h.length==16 && ascii(h,0,4).equals("NES\u001a")) {
    boolean nes2=(h[7]&12)==8;
    if(!nes2 && (h[12]!=0 || h[13]!=0 || h[14]!=0 || h[15]!=0))
     return found(null,"Archaic/dirty iNES header; core database detection retained");
    int timing=nes2?h[12]&3:h[9]&1;
    return found(switch(timing){case 0->USA;case 1->EUROPE;case 3->DENDY;default->null;},
      (nes2?"NES 2.0":"iNES")+" timing field: "+timing+" (NTSC does not distinguish Japan/USA)");
   }
  }
  if((system==Console.MEGADRIVE || system==Console.SEGA32X) && !name.endsWith(".chd")) {
   byte[] h=read(file,0,512);
   if(name.endsWith(".smd") && file.length()%16384==512) {
    byte[] block=read(file,512,16384);
    if(block.length==16384)for(int i=0;i<256;i++){h[2*i]=block[8192+i];h[2*i+1]=block[i];}
   }
   if(h.length==512) {
    if(ascii(h,0x100,4).equals("ESAG"))for(int i=0;i<h.length;i+=2){byte b=h[i];h[i]=h[i+1];h[i+1]=b;}
    if(ascii(h,0x100,4).equals("SEGA")) {
     String text=ascii(h,0x1f0,16),upper=text.toUpperCase(Locale.ROOT);int mask=0;
     if(upper.startsWith("EUR"))mask=8;else if(upper.startsWith("JAP"))mask=1;else if(upper.startsWith("USA"))mask=4;
     else for(char c:upper.substring(0,4).toCharArray()) {
      if(c=='U')mask|=4;else if(c=='J'||c=='K')mask|=1;else if(c=='E')mask|=8;
      else if(Character.digit(c,16)>=0)mask|=Character.digit(c,16);
     }
     return found((mask&4)!=0?USA:(mask&1)!=0?JAPAN:(mask&8)!=0?EUROPE:(mask&2)!=0?JAPAN_PAL:null,"Sega country header: "+text.strip());
    }
   }
  }
  if(system==Console.MASTERSYSTEM || system==Console.GAMEGEAR) {
   long copier=file.length()%16384==512?512:0;
   for(long offset:new long[]{0x7ff0,0x3ff0,0x1ff0}) {
    byte[] h=read(file,copier+offset,16);
    if(h.length==16 && ascii(h,0,8).equals("TMR SEGA")) {
     int region=(h[15]>>>4)&15;
     return found(region==3||region==5?JAPAN:null,"Sega 8-bit region nibble: "+region+" (export/world does not identify one TV region)");
    }
   }
  }
  if(system==Console.SNES) {
   long copier=file.length()%0x8000==512?512:0;MediaRegion.Region result=null;
   for(int base:new int[]{0x7fc0,0xffc0,0x407fc0,0x40ffc0}) {
    byte[] h=read(file,copier+base,64);if(h.length!=64)continue;
    int complement=(h[28]&255)|((h[29]&255)<<8),sum=(h[30]&255)|((h[31]&255)<<8);
    int map=h[21]&0x2f;
    if(sum==0 || (sum^complement)!=0xffff || !Set.of(0x20,0x21,0x22,0x23,0x25).contains(map) || (h[61]&0x80)==0)continue;
    int country=h[25]&255;
    MediaRegion.Region next=country==0?JAPAN:country>=2&&country<=12?EUROPE:country==1?USA:null;
    if(next==null)return found(null,"Unknown SNES country code: "+country);
    if(result!=null && result!=next)return found(null,"Conflicting SNES header regions; core auto detection retained");
    result=next;
   }
   if(result!=null)return found(result,"SNES validated internal header timing");
  }
  return found(null,"No unambiguous private media header; native auto detection or manual choice required");
 }
}
