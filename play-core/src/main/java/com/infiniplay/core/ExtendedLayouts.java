package com.infiniplay.core;
import java.util.*;
import static com.infiniplay.core.PadLayout.Kind.*;
/** Frontend controls for keypad interpreters and the later console batch. */
final class ExtendedLayouts {
 static PadLayout.Control button(String name,int key,double x,double y,double size,int color) {
  return new PadLayout.Control(name,name,BUTTON,key,color,x,y,size);
 }
 static List<PadLayout.Control> create(Console s,boolean portrait) {
  var out=new ArrayList<PadLayout.Control>();
  if(s==Console.VECTREX) {
   out.add(new PadLayout.Control("stick","Joystick",STICK,1,0xff444444,.16,portrait?.78:.68,.24));
   int[] codes={97,96,99,100};
   for(int i=0;i<4;i++) out.add(button(""+(i+1),codes[i],.51+.135*i,portrait?.84:.78,.10,0xffeeeeee));
   return List.copyOf(out);
  }
  if(EnumSet.of(Console.CHIP8,Console.SUPERCHIP,Console.XOCHIP,Console.MEGACHIP).contains(s)) {
   String keys="123C456D789EA0BF";
   int[] codes={97,108,100,109,102,19,96,21,20,22,103,104,99,105,106,107};
   for(int i=0;i<16;i++) {
    int digit=Character.digit(keys.charAt(i),16);
    out.add(button(""+keys.charAt(i),codes[digit],.23+(i%4)*.18,
        (portrait?.60:.40)+(i/4)*(portrait?.10:.16),.09,0xff46594d));
   }
   return List.copyOf(out);
  }
  if(!EnumSet.of(Console.JAGUAR,Console.THREEDO,Console.SATURN).contains(s)) return null;
  double y=portrait?.76:.65;
  out.add(new PadLayout.Control("dpad","D-pad",DPAD,0,0xff34383e,.15,y,.24));
  String[] names={"A","B","C"};
  int[] codes=s==Console.SATURN?new int[]{97,96,103}:s==Console.THREEDO?new int[]{100,97,96}:new int[]{96,97,100};
  for(int i=0;i<3;i++) out.add(button(names[i],codes[i],.66+.13*i,y+.06-.05*i,.105,0xff6b6e76));
  if(s==Console.SATURN) {
   int[] upper={100,99,102};
   for(int i=0;i<3;i++) out.add(button(new String[]{"X","Y","Z"}[i],upper[i],.66+.13*i,y-.10-.05*i,.095,0xff9da4b0));
   out.add(button("L",104,.12,portrait?.58:.15,.12,0xff6b6e76));
   out.add(button("R",105,.88,portrait?.58:.15,.12,0xff6b6e76));
  }
  if(s==Console.THREEDO) {
   out.add(button("L",102,.12,portrait?.58:.15,.12,0xff6b6e76));
   out.add(button("R",103,.88,portrait?.58:.15,.12,0xff6b6e76));
  }
  if(s==Console.JAGUAR) {
   String keys="123456789*0#";
   for(int i=0;i<12;i++) {
    char key=keys.charAt(i);int code=key=='*'?45:key=='#'?61:key;
    out.add(button(""+key,2000+code,.40+(i%3)*.10,(portrait?.63:.40)+(i/3)*.08,.065,0xff34383e));
   }
  }
  out.add(button(s==Console.JAGUAR?"OPTION":s==Console.THREEDO?"P":"START",108,.58,.94,.10,0xff6b6e76));
  if(s!=Console.SATURN) out.add(button(s==Console.JAGUAR?"PAUSE":"X",109,.42,.94,.10,0xff6b6e76));
  return List.copyOf(out);
 }
}
