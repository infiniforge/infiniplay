#!/usr/bin/env python3
"""Exercise actual cluster transforms against every packaged artwork profile and export a gallery."""
from pathlib import Path
import collections
import html
import json
import subprocess

root=Path(__file__).resolve().parents[1]
out=root/'build/controller-layouts';out.mkdir(parents=True,exist_ok=True)
art=json.loads((root/'src/main/assets/controllers/layouts.json').read_text())
decor=json.loads((root/'src/main/assets/controllers/decorations.json').read_text())
probe=out/'LayoutProbe.java'
probe.write_text('''import com.infiniplay.core.*;
import java.util.*;
public class LayoutProbe {
 public static void main(String[] args) {
  var scanner=new Scanner(System.in);var surfaces=new HashMap<String,Map<String,ControllerPlacement.Bounds>>();var decorations=new HashMap<String,Map<String,ControllerPlacement.Bounds>>();
  while(scanner.hasNextLine()) {
   var f=scanner.nextLine().split("\\t");
   if(f[0].equals("S") || f[0].equals("T")) {(f[0].equals("S")?surfaces:decorations).computeIfAbsent(f[1],k->new HashMap<>()).put(f[2],new ControllerPlacement.Bounds(Double.parseDouble(f[3]),Double.parseDouble(f[4]),Double.parseDouble(f[5]),Double.parseDouble(f[6])));continue;}
   var system=Console.valueOf(f[1]);double w=Double.parseDouble(f[2]),h=Double.parseDouble(f[3]);boolean p=w<h;
   var defaults=PadLayout.defaults(system,p);
   double bottom=ScreenLayout.fit(system,w,h,p,system.defaultGap).get(system.dual()?1:0).destination().bottom();
   var fit=ControllerPlacement.fit(defaults,surfaces.getOrDefault(system.name(),Map.of()),w,h,p,system.dual(),bottom,decorations.getOrDefault(system.name(),Map.of()));
   boolean keypad=defaults.size()==16;
   for(var c:fit)System.out.println(String.join("\\t",system.name(),f[2],f[3],c.id(),""+c.x(),""+c.y(),""+c.size(),ControllerPlacement.cluster(c,keypad),c.kind().name()));
  }
 }
}''')
# Read enum names from its owning Java source; artwork aliases are not the system registry.
import re
systems=re.findall(r'^  ([A-Z0-9]+)\(', (root/'play-core/src/main/java/com/infiniplay/core/Console.java').read_text(),re.M)
rows=[]
for system in systems:
    profile=art['profiles'].get(art['consoles'].get(system,''),{})
    for name,c in profile.get('controls',{}).items():
        rows.append('\t'.join(map(str,('S',system,name,c['x'],c['y'],c['width'],c['height']))))
for system in systems:
    profile=decor['profiles'].get(art['consoles'].get(system,''),{})
    for name,c in profile.get('controls',{}).items():
        rows.append('\t'.join(map(str,('T',system,name,c['x'],c['y'],c['width'],c['height']))))
sizes=[(320,568),(360,800),(412,915),(600,960),(800,1280)]
sizes += [(h,w) for w,h in sizes]
for system in systems:
    for w,h in sizes:rows.append(f'L\t{system}\t{w}\t{h}')
result=subprocess.run(['java','--class-path',str(root/'play-core/build/classes/java/main'),str(probe)],input='\n'.join(rows)+'\n',text=True,capture_output=True,check=True)
layouts=collections.defaultdict(list)
for line in result.stdout.splitlines():
    system,w,h,name,x,y,size,cluster,kind=line.split('\t')
    w,h=int(w),int(h);x,y,size=map(float,(x,y,size))
    surface=art['profiles'].get(art['consoles'].get(system,''),{}).get('controls',{}).get(name)
    r=size*min(w,h)
    bw=r*(surface['width']/max(surface['width'],surface['height'])) if surface else r*(1.6 if kind=='PILL' else 1)
    bh=r*(surface['height']/max(surface['width'],surface['height'])) if surface else r*(.65 if kind=='PILL' else 1)
    box=(x*w-bw/2,y*h-bh/2,bw,bh)
    assert all(v==v for v in box), (system,name,box)
    assert box[0]>=-.01 and box[1]>=-.01 and box[0]+bw<=w+.01 and box[1]+bh<=h+.01,(system,w,h,name,box)
    trim=decor['profiles'].get(art['consoles'].get(system,''),{}).get('controls',{}).get(name)
    if trim and surface:
        scale=bw/surface['width']
        dx=x*w+(trim['x']-surface['x']-surface['width']/2)*scale
        dy=y*h+(trim['y']-surface['y']-surface['height']/2)*scale
        dw,dh=trim['width']*scale,trim['height']*scale
        assert dx>=-.01 and dy>=-.01 and dx+dw<=w+.01 and dy+dh<=h+.01,(system,w,h,name,'decoration outside safe view',(dx,dy,dw,dh))
    layouts[system,w,h].append((name,box,cluster))
for (system,w,h),controls in layouts.items():
    by_group=collections.defaultdict(list)
    for c in controls:by_group[c[2]].append(c)
    surfaces=art['profiles'].get(art['consoles'].get(system,''),{}).get('controls',{})
    for group,members in by_group.items():
        if 'shoulder' in group or not all(n in surfaces for n,b,g in members):continue
        n0,b0,g0=members[0];a0=surfaces[n0]
        factor=b0[2]/a0['width']
        for n,b,g in members:
            a=surfaces[n]
            assert abs(b[2]/a['width']-factor)<1e-5,(system,group,'nonuniform width')
            assert abs(b[3]/a['height']-factor)<1e-5,(system,group,'nonuniform height')
            assert abs((b[0]+b[2]/2-b0[0]-b0[2]/2)-((a['x']+a['width']/2-a0['x']-a0['width']/2)*factor))<1e-4,(system,group,'x geometry')
            assert abs((b[1]+b[3]/2-b0[1]-b0[3]/2)-((a['y']+a['height']/2-a0['y']-a0['height']/2)*factor))<1e-4,(system,group,'y geometry')
colors=['#65ceba','#db9695','#80b6e3','#e5d277','#ba9ce2','#acd88e']
pages=['<!doctype html><meta charset="utf-8"><title>InfiniPlay controller layouts</title><style>body{background:#111922;color:white;font:16px sans-serif}section{display:flex;flex-wrap:wrap;gap:12px}article{border:1px solid #456;padding:8px}svg{max-width:100%;background:#0b1118}h2{margin-bottom:6px}</style><h1>Recommended controller layouts</h1><p>Actual shared layout output and packaged artwork bounds. Outlines show 48dp minimum touch targets; nearby targets use nearest-center ownership. Use browser zoom for detail.</p>']
for system in systems:
    pages.append(f'<h2>{system}</h2><section>')
    for w,h in [(360,800),(800,360),(600,960),(960,600)]:
        controls=layouts[system,w,h]
        groups=list(dict.fromkeys(c[2] for c in controls))
        pages.append(f'<article>{w} × {h}<br><svg width="{w*.6}" height="{h*.6}" viewBox="0 0 {w} {h}">')
        for name,(x,y,bw,bh),group in controls:
            color=colors[groups.index(group)%len(colors)]
            tx=x+(bw-max(48,bw))/2;ty=y+(bh-max(48,bh))/2
            pages.append(f'<rect x="{tx}" y="{ty}" width="{max(48,bw)}" height="{max(48,bh)}" fill="none" stroke="{color}" stroke-dasharray="3 4" opacity=".35"/>')
            pages.append(f'<rect x="{x}" y="{y}" width="{bw}" height="{bh}" rx="5" fill="{color}" fill-opacity=".20" stroke="{color}"/><text x="{x+bw/2}" y="{y+bh/2+4}" fill="white" text-anchor="middle" font-size="12">{html.escape(name)}</text>')
        pages.append('</svg></article>')
    pages.append('</section>')
(out/'index.html').write_text(''.join(pages))
(out/'bounds.json').write_text(json.dumps([{'system':s,'width':w,'height':h,'controls':v} for (s,w,h),v in layouts.items()],indent=2))
print(f'PASS {len(systems)} controller profiles × {len(sizes)} viewports: complete, finite, in-bounds layouts; gallery: {out}/index.html')
