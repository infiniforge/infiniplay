package com.infiniplay.core;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Arrays;
public class VmuMediaTest {
 private static void word(byte[] b,int p,int v){b[p]=(byte)v;b[p+1]=(byte)(v>>8);}
 private static byte[] card(){
  byte[] b=new byte[131072];int root=255*512;
  Arrays.fill(b,root,root+16,(byte)0x55);
  word(b,root+0x46,254);word(b,root+0x4a,253);word(b,root+0x4c,1);
  int p=253*512;b[p]=(byte)0xcc;word(b,p+2,7);word(b,p+0x18,2);
  System.arraycopy("TESTGAME".getBytes(),0,b,p+4,8);
  word(b,254*512+7*2,3);word(b,254*512+3*2,0xfffa);
  Arrays.fill(b,7*512,8*512,(byte)42);Arrays.fill(b,3*512,4*512,(byte)77);
  return b;
 }
 @Test public void fragmentedCardPreservesProgramOrderAndSource(){
  byte[] b=card(),copy=b.clone();var p=VmuMedia.program("card.bin",b);
  assertEquals("TESTGAME",p.name());assertEquals(1024,p.bytes().length);
  assertEquals(42,p.bytes()[511]);assertEquals(77,p.bytes()[512]);assertArrayEquals(copy,b);
 }
 @Test public void dciNormalizesOnlyPayload(){
  byte[] d=new byte[544];for(int i=32;i<d.length;i++)d[i]=(byte)i;
  var p=VmuMedia.program("mini.dci",d);assertEquals(512,p.bytes().length);
  assertEquals(d[35],p.bytes()[0]);assertEquals(d[32],p.bytes()[3]);assertEquals(d[543],p.bytes()[508]);
 }
 @Test public void vmsIsAnIndependentCopy(){byte[] b=new byte[512];var p=VmuMedia.program("mini.vms",b);p.bytes()[0]=4;assertEquals(0,b[0]);}
 @Test public void rejectsInvalidAndEmptyCards(){
  assertThrows(IllegalArgumentException.class,()->VmuMedia.program("bad.vms",new byte[511]));
  assertThrows(IllegalArgumentException.class,()->VmuMedia.program("bad.dci",new byte[545]));
  byte[] b=card();word(b,254*512+7*2,7);assertThrows(IllegalArgumentException.class,()->VmuMedia.program("loop.bin",b));
  byte[] empty=card();empty[253*512]=0;assertThrows(IllegalArgumentException.class,()->VmuMedia.program("empty.vmu",empty));
 }
}
