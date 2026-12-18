#!/usr/bin/env python3
"""Export standalone vector composites plus optional raster inspection previews."""
from pathlib import Path
import copy
import json
import subprocess
import xml.etree.ElementTree as ET

root=Path(__file__).resolve().parents[1]
assets=root/'src/main/assets/controllers';out=root/'build/controller-decorations'
out.mkdir(parents=True,exist_ok=True)
art=json.loads((assets/'layouts.json').read_text());decor=json.loads((assets/'decorations.json').read_text())
NS='http://www.w3.org/2000/svg';ET.register_namespace('',NS)
for profile,record in decor['profiles'].items():
    layers=list(record['controls'].values())+list(art['profiles'][profile]['controls'].values())
    unique={tuple(v[k] for k in ('svg','x','y','width','height')):v for v in layers}
    layers=list(unique.values())
    left=min(v['x'] for v in layers);top=min(v['y'] for v in layers)
    right=max(v['x']+v['width'] for v in layers);bottom=max(v['y']+v['height'] for v in layers)
    svg=ET.Element('{'+NS+'}svg',{'viewBox':f'{left-10} {top-10} {right-left+20} {bottom-top+20}','width':str(right-left+20),'height':str(bottom-top+20)})
    for i,v in enumerate(layers):
        node=ET.fromstring((assets/v['svg']).read_bytes());box=list(map(float,node.attrib['viewBox'].split()))
        ids={n.get('id'):f'layer{i}_{n.get("id")}' for n in node.iter() if n.get('id')}
        for n in node.iter():
            for k,value in list(n.attrib.items()):
                if k=='id':n.set(k,ids[value])
                else:
                    for old,new in ids.items():value=value.replace('#'+old,'#'+new)
                    n.set(k,value)
        g=ET.SubElement(svg,'{'+NS+'}g',{'transform':f'translate({v["x"]} {v["y"]}) scale({v["width"]/box[2]} {v["height"]/box[3]})'})
        for child in node:g.append(copy.deepcopy(child))
    path=out/(profile+'-vector.svg');path.write_text(ET.tostring(svg,encoding='unicode'))
    subprocess.run(['rsvg-convert','-w','350','-h','210','--keep-aspect-ratio',str(path),'-o',str(out/(profile+'-vector.png'))],check=True)
from PIL import Image,ImageDraw
profiles=list(decor['profiles']);sheet=Image.new('RGB',(1400,((len(profiles)+3)//4)*250),'#263345');draw=ImageDraw.Draw(sheet)
for i,profile in enumerate(profiles):
    image=Image.open(out/(profile+'-vector.png'));x=(i%4)*350;y=(i//4)*250
    sheet.paste(image,(x,y+28),image);draw.text((x+8,y+8),profile,fill='white')
sheet.save(out/'vector-contact-sheet.png')
print(f'Exported {len(profiles)} self-contained SVG composites and inspection contact sheet to {out}')
