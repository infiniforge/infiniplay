package com.infiniplay.core;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Bounded VMU media metadata; no storage access or emulator implementation. */
public final class VmuMedia {
  public record Program(String name,byte[] bytes) {}
  private static int word(byte[] b,int p){return (b[p]&255)|((b[p+1]&255)<<8);}
  public static Program program(String name,byte[] data) {
    String ext=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
    if(ext.equals("dci")) {
      if(data.length<=32 || (data.length-32)%4!=0)throw new IllegalArgumentException("Invalid VMU DCI size");
      byte[] decoded=new byte[data.length-32];
      for(int i=0;i<decoded.length;i+=4)for(int j=0;j<4;j++)decoded[i+j]=data[32+i+3-j];
      return program(name+".vms",decoded);
    }
    if(ext.equals("vms")) {
      if(data.length<512 || data.length>200*512)throw new IllegalArgumentException("VMU program must be between 512 bytes and 100 KiB");
      return new Program(name,data.clone());
    }
    if(!Set.of("bin","vmu").contains(ext) || data.length!=128*1024)
      throw new IllegalArgumentException("Select a VMU .vms/.dci program or a 128 KiB .bin/.vmu memory card");
    int root=255*512;
    for(int i=0;i<16;i++)if(data[root+i]!=(byte)0x55)throw new IllegalArgumentException("Not a formatted VMU memory card");
    int fat=word(data,root+0x46),directory=word(data,root+0x4a),blocks=word(data,root+0x4c);
    if(fat>=255 || blocks<1 || blocks>13 || directory>=255)throw new IllegalArgumentException("Invalid VMU directory");
    List<Program> games=new ArrayList<>();Set<Integer> visited=new HashSet<>();
    for(int d=0;d<blocks;d++) {
      if(directory<200 || directory>=255 || !visited.add(directory))throw new IllegalArgumentException("Invalid VMU directory chain");
      for(int p=directory*512;p<(directory+1)*512;p+=32) {
        if((data[p]&255)!=0xcc)continue;
        int block=word(data,p+2),count=word(data,p+0x18);
        if(count<1 || count>200)throw new IllegalArgumentException("Invalid VMU program length");
        byte[] payload=new byte[count*512];Set<Integer> chain=new HashSet<>();
        for(int i=0;i<count;i++) {
          if(block>=200 || !chain.add(block))throw new IllegalArgumentException("Invalid VMU program chain");
          System.arraycopy(data,block*512,payload,i*512,512);
          block=word(data,fat*512+block*2);
        }
        if(block!=0xfffa)throw new IllegalArgumentException("VMU program chain has an invalid ending");
        String title=new String(data,p+4,12,StandardCharsets.US_ASCII).trim();
        games.add(new Program(title.isBlank()?"VMU game":title,payload));
      }
      directory=word(data,fat*512+directory*2);
    }
    if(games.isEmpty())throw new IllegalArgumentException("This VMU has no standalone game. Open a VMU mini-game (.vms/.dci) instead.");
    if(games.size()!=1)throw new IllegalArgumentException("This VMU contains multiple games; open the desired game's .vms file");
    return games.get(0);
  }
}
