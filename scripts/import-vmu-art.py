#!/usr/bin/env python3
"""Trace the inspected public-domain VMU reference with the controller catalog helpers."""
import argparse,hashlib,json,importlib.util
from pathlib import Path
from PIL import Image,ImageChops
ROOT=Path(__file__).resolve().parents[1]
def module(name,path):
 s=importlib.util.spec_from_file_location(name,path);m=importlib.util.module_from_spec(s);s.loader.exec_module(m);return m
p=argparse.ArgumentParser(description=__doc__);p.add_argument('catalog',type=Path);a=p.parse_args()
h=module('vmu_catalog',a.catalog/'generate_control_art.py')
d=module('decorations',ROOT/'scripts/import-controller-decorations.py')
ref=ROOT/'artwork/controller-references/vmu/reference.jpg';source=h.load_reference(ref)
# Measured in the inspected 650-pixel preview, converted to catalog width=1000 units.
measure={'dpad':([124,558,123,120],'polygon'),'A':([303,642,54,54],'ellipse'),'B':([391,634,62,60],'ellipse')}
controls={};decor={};out=ROOT/'src/main/assets/controllers'
for name,(bounds,shape) in measure.items():
 bounds=[v*1000/650 for v in bounds];x,y,w,ht=bounds
 c={'name':name,'notes':'Measured from the credited VMU photograph.','id':name,'bounds':bounds,'shape':shape,'type':'dpad' if name=='dpad' else 'button',
 'points':[[.34,0],[.66,0],[.66,.32],[1,.32],[1,.68],[.66,.68],[.66,1],[.34,1],[.34,.68],[0,.68],[0,.32],[.34,.32]]}
 target=out/'vmu'/f'{name}.svg';target.parent.mkdir(parents=True,exist_ok=True);h.surface_svg(source,c,target)
 controls[name]={'svg':f'vmu/{name}.svg','x':x,'y':y,'width':w,'height':ht,'rotation':0,'zIndex':1}
 k=source.width/1000;mask=Image.new('L',source.size);box=d.crop_box(bounds,k)
 mask.paste(h.mask_for(c,(box[2]-box[0],box[3]-box[1])),box[:2]);trim=ImageChops.subtract(d.expanded(mask,round(4*k)),mask)
 legends=Image.new('L',source.size)
 if name in ('A','B'):
  label=([311,704,29,32] if name=='A' else [401,697,30,32]);b=d.crop_box([v*1000/650 for v in label],k)
  ink=source.crop(b).convert('L').point(lambda v:255 if v<160 else 0);legends.paste(ink,b[:2]);trim=ImageChops.lighter(trim,legends)
 b=d.trace_colours(source,trim,'VMU '+name+' bezel and legend',out/'decorations/vmu'/f'{name}.svg',h,legends)
 decor[name]={'svg':f'decorations/vmu/{name}.svg','x':b[0]*1000/source.width,'y':b[1]*1000/source.width,'width':(b[2]-b[0])*1000/source.width,'height':(b[3]-b[1])*1000/source.width,'rotation':0,'zIndex':1}
credit='Evan-Amos, Sega-Dreamcast-VMU.jpg, public domain; https://commons.wikimedia.org/wiki/File:Sega-Dreamcast-VMU.jpg'
metadata={'profile':{'model':'Sega Dreamcast Visual Memory Unit HKT-7000','source':'app-owned measured VMU reference','sourceLayoutSha256':hashlib.sha256(json.dumps(measure).encode()).hexdigest(),'referenceCredit':credit,'controls':controls},'decoration':{'reference':'artwork/controller-references/vmu/reference.jpg','referenceSha256':hashlib.sha256(ref.read_bytes()).hexdigest(),'referenceCredit':credit,'controls':decor}}
(ROOT/'artwork/controller-references/vmu/assets.json').write_text(json.dumps(metadata,indent=2)+'\n')
for filename,key in [('layouts.json','profile'),('decorations.json','decoration')]:
 file=out/filename;data=json.loads(file.read_text());data['profiles']['vmu']=metadata[key]
 if key=='profile':data['consoles']['VMU']='vmu'
 file.write_text(json.dumps(data,ensure_ascii=False,indent=2)+'\n')
print('VMU: 3 traced controls and 3 bezel/label layers')
