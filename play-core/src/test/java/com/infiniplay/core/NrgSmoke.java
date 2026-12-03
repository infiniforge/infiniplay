package com.infiniplay.core;
import java.io.*;
/** Original blank CD wrapper for the actual native-core import probe; no game/BIOS data. */
public final class NrgSmoke {
 public static void main(String[] args)throws Exception {
  File root=new File(args[0]),source=new File(root,"original.nrg");int length=2048*512;
  try(var out=new DataOutputStream(new FileOutputStream(source))) {
   out.write(new byte[length]);out.writeBytes("ETNF");out.writeInt(20);
   out.writeInt(0);out.writeInt(length);out.writeInt(0);out.writeInt(0);out.writeInt(0);
   out.writeBytes("END!");out.writeInt(0);out.writeBytes("NERO");out.writeInt(length);
  }
  System.out.println(new File(root,NrgMedia.prepare(root,"original.nrg",Console.THREEDO,4L*1024*1024).entry()).getPath());
 }
}
