package com.infiniplay.core;

import java.util.*;

/** Uniform transforms per logical cluster retain each controller's local geometry. */
public final class ControllerPlacement {
  private ControllerPlacement() {}
  public record Bounds(double x,double y,double width,double height) {
    public double right(){return x+width;} public double bottom(){return y+height;}
    public double centerX(){return x+width/2;} public double centerY(){return y+height/2;}
  }
  public static String cluster(PadLayout.Control c, boolean keypadOnly) {
    String id=c.id().toUpperCase(Locale.ROOT);
    if(id.equals("VMU-SCREEN")) return "accessory";
    if(keypadOnly) return "keypad";
    if(id.matches("START|SELECT|RESET|PAUSE|OPTION.*|MODE|RUN|ROTATE|P") || c.key()==108 || c.key()==109) return "options";
    if(c.key()>=2000) return "keypad";
    if(c.kind()==PadLayout.Kind.DPAD || c.kind()==PadLayout.Kind.STICK) return "direction:"+c.id();
    if(id.startsWith("C") && c.key()>=1001 && c.key()<=1004) return "direction:C";
    if(id.matches("[XY][1-4]")) return "direction:"+id.charAt(0);
    if(id.matches("L[12]?|ZL|Z") && (c.kind()==PadLayout.Kind.PILL || id.startsWith("L"))) return "left shoulder";
    if(id.matches("R[12]?|ZR")) return "right shoulder";
    if(c.key()==108 || c.key()==109 || id.equals("RESET")) return "options";
    return "face";
  }
  public static double footerHeight(double width,double height,boolean portrait) {
    return Math.min(portrait?.55*height:.42*height,portrait?.95*width:.68*height);
  }
  public static List<PadLayout.Control> fit(List<PadLayout.Control> controls,Map<String,Bounds> surfaces,
      double width,double height,boolean portrait,boolean dual) {
    return fit(controls,surfaces,width,height,portrait,dual,dual?height-footerHeight(width,height,portrait):height*.55);
  }
  public static List<PadLayout.Control> fit(List<PadLayout.Control> controls,Map<String,Bounds> surfaces,
      double width,double height,boolean portrait,boolean dual,double displayBottom) {
    return fit(controls,surfaces,width,height,portrait,dual,displayBottom,Map.of());
  }
  public static List<PadLayout.Control> fit(List<PadLayout.Control> controls,Map<String,Bounds> surfaces,
      double width,double height,boolean portrait,boolean dual,double displayBottom,Map<String,Bounds> decorations) {
    if(width<=0 || height<=0) return controls;
    double shortEdge=Math.min(width,height), pad=shortEdge*.025, gap=shortEdge*.035;
    boolean keypadOnly=controls.size()==16 && controls.stream().allMatch(c->c.kind()==PadLayout.Kind.BUTTON);
    Map<String,List<PadLayout.Control>> groups=new LinkedHashMap<>();
    for(var c:controls) groups.computeIfAbsent(cluster(c,keypadOnly),ignored->new ArrayList<>()).add(c);
    double top=portrait?Math.min(height*.58,Math.max(height*.36,displayBottom+gap)):height*.13;
    if(dual && portrait)top=height-footerHeight(width,height,portrait);
    double available=height-top-pad;
    double optionH=groups.containsKey("options")?Math.min(shortEdge*.16,available*.18):0;
    var options=groups.getOrDefault("options",List.of());
    if(options.size()>1 && options.stream().allMatch(c->surfaces.containsKey(c.id()))) {
      double minY=options.stream().mapToDouble(c->surfaces.get(c.id()).y()).min().orElse(0);
      double maxY=options.stream().mapToDouble(c->surfaces.get(c.id()).bottom()).max().orElse(1);
      double smallest=options.stream().mapToDouble(c->Math.max(surfaces.get(c.id()).width(),surfaces.get(c.id()).height())).min().orElse(1);
      optionH=Math.max(optionH,Math.min(available*.30,(maxY-minY)/smallest*48));
    }
    double keypadH=groups.containsKey("keypad") && !keypadOnly?(portrait?available*.46:available-optionH-gap):0;
    Map<String,Bounds> areas=new HashMap<>();
    if(groups.containsKey("options")) areas.put("options",new Bounds(width*.15,height-pad-optionH,width*.70,optionH));
    if(groups.containsKey("keypad"))areas.put("keypad",keypadOnly?
        new Bounds(pad,top,width-2*pad,available):new Bounds(width*(portrait?.24:.37),top,width*(portrait?.52:.26),keypadH));
    if(groups.containsKey("accessory"))areas.put("accessory",new Bounds(width*.37,top+available*.20,width*.26,Math.min(shortEdge*.23,available*.30)));
    var left=new ArrayList<String>(); var right=new ArrayList<String>();
    for(var e:groups.entrySet()) {
      String k=e.getKey(); if(k.equals("options")||k.equals("keypad")||k.equals("accessory"))continue;
      double mean=e.getValue().stream().mapToDouble(PadLayout.Control::x).average().orElse(.5);
      if(k.equals("left shoulder") || (k.startsWith("direction:") && mean<.5))left.add(k);else right.add(k);
    }
    Comparator<String> order=Comparator.<String>comparingInt(k->k.contains("shoulder")?0:1)
        .thenComparingDouble(k->groups.get(k).stream().mapToDouble(PadLayout.Control::y).average().orElse(.5));
    left.sort(order);right.sort(order);
    double sideTop=top+(portrait?keypadH+(keypadH>0?gap:0):0);
    double sideH=height-pad-optionH-gap-sideTop;
    for(int side=0;side<2;side++) {
      var list=side==0?left:right;
      double colWidth=width*(portrait?.46:.29)-pad;
      double totalWeight=list.stream().mapToDouble(k->k.contains("shoulder")?.65:1).sum();
      double y=sideTop;
      for(String k:list) {
        double h=(sideH-gap*Math.max(0,list.size()-1))*(k.contains("shoulder")?.65:1)/Math.max(1,totalWeight);
        areas.put(k,new Bounds(side==0?pad:width-pad-colWidth,y,colWidth,Math.max(1,h)));
        y+=h+gap;
      }
    }
    // A single left/right trigger pair shares a row even when the two sides
    // contain different numbers of directional and face clusters.
    if(groups.getOrDefault("left shoulder",List.of()).size()==1 &&
        groups.getOrDefault("right shoulder",List.of()).size()==1) {
      var l=areas.get("left shoulder");var r=areas.get("right shoulder");
      double h=Math.min(l.height(),r.height());
      areas.put("left shoulder",new Bounds(l.x(),l.y(),l.width(),h));
      areas.put("right shoulder",new Bounds(r.x(),l.y(),r.width(),h));
    }
    Map<String,PadLayout.Control> placed=new HashMap<>();
    for(var e:groups.entrySet()) {
      var list=e.getValue();var area=areas.get(e.getKey());
      if(e.getKey().startsWith("direction:")) area=new Bounds(area.x(),area.y(),Math.max(1,area.width()-52),area.height());
      boolean measured=list.stream().allMatch(c->surfaces.containsKey(c.id()));
      Map<String,Bounds> boxes=new HashMap<>();
      for(var c:list) {
        double size=c.size()*shortEdge;
        var surface=surfaces.get(c.id());
        double bw=surface!=null?size*surface.width()/Math.max(surface.width(),surface.height()):c.kind()==PadLayout.Kind.PILL?size*1.6:size;
        double bh=surface!=null?size*surface.height()/Math.max(surface.width(),surface.height()):c.kind()==PadLayout.Kind.PILL?size*.65:size;
        boxes.put(c.id(),measured?surface:new Bounds(c.x()*width-bw/2,c.y()*height-bh/2,bw,bh));
      }
      // Rear triggers are often overlaid in reference photographs. Keep their
      // hardware order but use a separated shoulder pair in the touch layout.
      if(e.getKey().contains("shoulder") && list.size()>1) {
        var ordered=list.stream().sorted(Comparator.comparingDouble(PadLayout.Control::y)).toList();
        for(int i=0;i<ordered.size();i++) {
          var c=ordered.get(i);var original=boxes.get(c.id());
          double factor=120/Math.max(original.width(),original.height());
          double bw=original.width()*factor,bh=original.height()*factor;
          boxes.put(c.id(),new Bounds(i*144+60-bw/2,60-bh/2,bw,bh));
        }
      }
      var footprints=new ArrayList<Bounds>();
      for(var c:list) {
        var box=boxes.get(c.id());footprints.add(box);
        var source=surfaces.get(c.id());var trim=decorations.get(c.id());
        if(source!=null && trim!=null) {
          double ratio=Math.max(box.width(),box.height())/Math.max(source.width(),source.height());
          footprints.add(new Bounds(box.centerX()+(trim.x()-source.centerX())*ratio,
              box.centerY()+(trim.y()-source.centerY())*ratio,trim.width()*ratio,trim.height()*ratio));
        }
      }
      double l=footprints.stream().mapToDouble(Bounds::x).min().orElse(0),t=footprints.stream().mapToDouble(Bounds::y).min().orElse(0);
      double r=footprints.stream().mapToDouble(Bounds::right).max().orElse(1),b=footprints.stream().mapToDouble(Bounds::bottom).max().orElse(1);
      double scale=Math.min(area.width()/(r-l),area.height()/(b-t));
      // Avoid turning a solitary option button into an enormous full-width control.
      double largest=boxes.values().stream().mapToDouble(v->Math.max(v.width(),v.height())).max().orElse(1);
      scale=Math.min(scale,shortEdge*(e.getKey().startsWith("direction:")?.37:e.getKey().equals("keypad")?.16:.20)/largest);
      double x=area.centerX()-(r-l)*scale/2,y=area.centerY()-(b-t)*scale/2;
      for(var c:list) {var box=boxes.get(c.id());placed.put(c.id(),c.move((x+(box.centerX()-l)*scale)/width,(y+(box.centerY()-t)*scale)/height).withSize(Math.max(box.width(),box.height())*scale/shortEdge/(surfaces.containsKey(c.id())?1:c.kind()==PadLayout.Kind.PILL?1.6:1)));}
    }
    return controls.stream().map(c->placed.get(c.id())).toList();
  }
}
