package com.infiniplay.core;
import java.util.*;
import static com.infiniplay.core.PadLayout.Kind.*;
/** Analog console geometry; the common placement engine fits whole clusters. */
final class ModernLayouts {
  private static PadLayout.Control c(String id, String label, PadLayout.Kind kind,int key,int color,double x,double y,double size) {
    return new PadLayout.Control(id,label,kind,key,color,x,y,size);
  }
  static List<PadLayout.Control> create(Console system,boolean portrait) {
    if(system==Console.VMU) return List.of(
      c("dpad","D-pad",DPAD,0,0xff727779,.2,portrait?.79:.55,.28),
      c("A","A",BUTTON,96,0xff727779,.83,portrait?.77:.48,.14),
      c("B","B",BUTTON,97,0xff727779,.66,portrait?.86:.65,.14));
    if(!Set.of(Console.DREAMCAST,Console.GAMECUBE,Console.WII,Console.PS2,Console.XBOX).contains(system))return null;
    var out=new ArrayList<PadLayout.Control>();
    double y=portrait?.75:.55, lower=portrait?.9:.83, shoulder=portrait?.59:.14;
    out.add(c("stick","Analog",STICK,1,0xff888888,.16,y,.23));
    out.add(c("dpad","D-pad",DPAD,0,0xff444444,.16,lower,.20));
    if(system==Console.DREAMCAST)out.add(c("vmu-screen","VMU",BUTTON,-1,0xff879f86,.48,portrait?.72:.55,.20));
    if(system!=Console.DREAMCAST)
      out.add(c("right-stick",system==Console.GAMECUBE?"C":"Right analog",STICK,2,system==Console.GAMECUBE?0xffe6cc45:0xff666666,.72,lower,.20));
    boolean ps2=system==Console.PS2;
    boolean wii=system==Console.WII;
    if(system==Console.GAMECUBE) {
      out.add(c("A","A",BUTTON,96,0xff41b79b,.83,y,.14));
      out.add(c("B","B",BUTTON,97,0xffd94b56,.66,y+.06,.095));
      out.add(c("X","X",PILL,99,0xffbbbbbb,.96,y-.04,.105));
      out.add(c("Y","Y",PILL,100,0xffbbbbbb,.76,y-.12,.105));
      out.add(c("Z","Z",PILL,103,0xff6651a4,.85,shoulder+.09,.13));
    } else {
      String[] labels=system==Console.PS2?new String[]{"×","○","□","△"}:new String[]{"A","B","X","Y"};
      int[] keys=wii?new int[]{96,97,99,100}:new int[]{97,96,100,99}, colors={0xff669cde,0xffdb6672,0xffcf92bf,0xff73b99d};
      double[] xs={.82,.95,.69,.82}, ys={y+.10,y,y,y-.10};
      for(int i=0;i<4;i++)out.add(c(labels[i],labels[i],BUTTON,keys[i],colors[i],xs[i],ys[i],.105));
    }
    if(system==Console.XBOX) {
      out.add(c("white","WHITE",BUTTON,102,0xffeeeeee,.67,y+.17,.07));
      out.add(c("black","BLACK",BUTTON,103,0xff292929,.84,y+.17,.07));
      out.add(c("L3","L3",BUTTON,106,0xff777777,.35,lower,.075));
      out.add(c("R3","R3",BUTTON,107,0xff777777,.92,lower,.075));
      out.add(c("select","BACK",PILL,109,0xff777777,.43,portrait?.96:.93,.10));
    }
    if(wii)
      out.add(c("select","−",PILL,109,0xff777777,.43,portrait?.96:.93,.10));
    out.add(c("L",ps2||wii?"L1":"L",PILL,ps2||wii?102:104,0xff777777,.13,shoulder,.14));
    out.add(c("R",ps2||wii?"R1":"R",PILL,ps2||wii?103:105,0xff777777,.87,shoulder,.14));
    if(ps2) {
      out.add(c("L2","L2",PILL,104,0xff777777,.13,shoulder+.085,.14));
      out.add(c("R2","R2",PILL,105,0xff777777,.87,shoulder+.085,.14));
      out.add(c("L3","L3",BUTTON,106,0xff777777,.35,lower,.075));
      out.add(c("R3","R3",BUTTON,107,0xff777777,.92,lower,.075));
      out.add(c("select","SELECT",PILL,109,0xff777777,.43,portrait?.96:.93,.10));
    } else if(wii) {
      out.add(c("L2","ZL",PILL,104,0xff777777,.13,shoulder+.085,.14));
      out.add(c("R2","ZR",PILL,105,0xff777777,.87,shoulder+.085,.14));
    }
    out.add(c("start","START",PILL,108,0xff777777,.56,portrait?.96:.93,.10));
    return List.copyOf(out);
  }
}
