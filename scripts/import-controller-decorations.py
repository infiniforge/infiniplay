#!/usr/bin/env python3
"""Trace fixed controller trim/legends using the catalog's existing Potrace helpers.

Requires the curated controls checkout, Pillow, NumPy, Potrace and its generator.
The resulting packaged assets are standalone; no build/runtime catalog dependency.
"""
import argparse
import hashlib
import importlib.util
import json
from pathlib import Path
import xml.etree.ElementTree as ET
import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageChops

ROOT=Path(__file__).resolve().parents[1]
SVG='http://www.w3.org/2000/svg'
ET.register_namespace('',SVG)

def module(name,path):
    spec=importlib.util.spec_from_file_location(name,path)
    value=importlib.util.module_from_spec(spec);spec.loader.exec_module(value);return value

def crop_box(bounds,k):
    x,y,w,h=bounds
    return tuple(round(n*k) for n in (x,y,x+w,y+h))

def put_shape(target,bounds,shape,k,helper,radius=.12):
    box=crop_box(bounds,k)
    mask=helper.mask_for({'shape':shape,'radius':radius},(max(1,box[2]-box[0]),max(1,box[3]-box[1])))
    target.paste(mask,box[:2])

def expanded(mask,radius):
    # Binary dilation with separable running sums avoids a large square kernel
    # over the whole photograph for every small button.
    box=mask.getbbox()
    out=Image.new('L',mask.size)
    if box is None:return out
    box=(max(0,box[0]-radius),max(0,box[1]-radius),min(mask.width,box[2]+radius),min(mask.height,box[3]+radius))
    a=np.asarray(mask.crop(box))>127
    for axis in (1,0):
        padding=[(0,0),(0,0)];padding[axis]=(radius,radius)
        a=np.pad(a.astype(np.int32),padding)
        zero_shape=list(a.shape);zero_shape[axis]=1
        sums=np.concatenate([np.zeros(zero_shape,dtype=np.int64),np.cumsum(a,axis=axis)],axis=axis)
        high=[slice(None),slice(None)];low=[slice(None),slice(None)]
        high[axis]=slice(2*radius+1,None);low[axis]=slice(None,-2*radius-1)
        a=(sums[tuple(high)]-sums[tuple(low)])>0
    out.paste(Image.fromarray(np.where(a,255,0).astype('uint8')),box[:2])
    return out

def trace_colours(image,mask,title,target,helper,legends):
    box=mask.getbbox()
    if box is None:return None
    pixels=image.crop(box)
    node=ET.Element('{'+SVG+'}svg',{'viewBox':f'0 0 {pixels.width} {pixels.height}','width':str(pixels.width),'height':str(pixels.height)})
    ET.SubElement(node,'{'+SVG+'}title').text=title
    ET.SubElement(node,'{'+SVG+'}desc').text='Fixed bezel and printed legends traced from the credited controller photograph; moving input surfaces are excluded.'
    ink=ImageChops.darker(mask,legends)
    # Give shell ink its own palette, so a large neutral plate cannot replace
    # tiny red/blue legends with the surrounding plastic's gray shades.
    for layer,colours,reduction in [(ImageChops.subtract(mask,ink),4,2),(ink,4,1)]:
        size=(max(1,round(pixels.width/reduction)),max(1,round(pixels.height/reduction)))
        material_pixels=pixels.resize(size,Image.Resampling.LANCZOS).filter(ImageFilter.GaussianBlur(.75 if reduction>1 else .4))
        inside=np.asarray(layer.crop(box).resize(size,Image.Resampling.NEAREST))>127
        if not np.any(inside):continue
        samples=np.asarray(material_pixels)[inside]
        palette_image=Image.fromarray(samples.reshape(1,-1,3)).quantize(colors=colours,method=Image.Quantize.MEDIANCUT)
        material=material_pixels.quantize(palette=palette_image,dither=Image.Dither.NONE)
        indices=np.asarray(material);palette=palette_image.getpalette()
        group=ET.SubElement(node,'{'+SVG+'}g',{'transform':f'scale({pixels.width/size[0]} {pixels.height/size[1]})'})
        for i in np.unique(indices[inside]):
            selection=(indices==i)&inside
            if np.count_nonzero(selection)<3:continue
            bitmap=Image.fromarray(np.where(selection,0,255).astype('uint8'))
            for part in helper.trace(bitmap):
                part.set('fill','#%02x%02x%02x'%tuple(palette[int(i)*3:int(i)*3+3]))
                group.append(part)
    target.parent.mkdir(parents=True,exist_ok=True)
    target.write_text(ET.tostring(node,encoding='unicode')+'\n')
    return box

def import_decorations(catalog):
    helper=module('catalog_art',catalog/'generate_control_art.py')
    importer=module('play_art',ROOT/'scripts/import-controller-art.py')
    specs={json.loads(p.read_text())['id']:json.loads(p.read_text()) for p in (catalog/'measurements').glob('*.json')}
    curated=json.loads((ROOT/'scripts/controller-decoration-regions.json').read_text())
    layout=json.loads((ROOT/'src/main/assets/controllers/layouts.json').read_text())
    dest=ROOT/'src/main/assets/controllers/decorations'
    result={'schemaVersion':1,'profiles':{}}
    preview_dir=ROOT/'build/controller-decorations';preview_dir.mkdir(parents=True,exist_ok=True)
    total=0
    for profile,(source_name,names,pairs) in importer.PADS.items():
        if profile=='sc3000-keyboard' or curated.get(profile,{}).get('disabled',False):continue
        platform,_,variant=source_name.partition(':')
        spec=specs[platform+':'+(variant or 'standard')]
        reference=catalog/spec['reference']
        digest=hashlib.sha256(reference.read_bytes()).hexdigest()
        assert digest==spec['referenceSha256'],f'Changed reference: {profile}'
        source=helper.load_reference(reference)
        k=2.0
        source=source.resize((2000,round(source.height*2000/source.width)),Image.Resampling.LANCZOS)
        components={c['id']:c for c in spec['components']}
        mappings=importer.control_ids(profile,components,pairs)
        masks={}
        holes=Image.new('L',source.size)
        for name,c in components.items():
            box=crop_box(c['bounds'],k)
            mask=Image.new('L',source.size)
            mask.paste(helper.mask_for(c,(max(1,box[2]-box[0]),max(1,box[3]-box[1]))),box[:2])
            masks[name]=mask;holes=ImageChops.lighter(holes,mask)
        active={name:Image.new('L',source.size) for name in mappings}
        legends={name:Image.new('L',source.size) for name in mappings}
        options=curated.get(profile,{})
        for name in mappings:
            c=components[name]
            radius=round(max(c['bounds'][2:])*options.get('ring',.12)*k)
            if radius<=0:continue
            radius=max(2,min(65,radius))
            ring=expanded(masks[name],radius)
            active[name]=ring
        # Fixed shared plates are partitioned by nearest anchor. Reassembled at a
        # uniform cluster transform they reconstruct the original bezel exactly.
        for region in options.get('plates',[]):
            ids=[n for n in region['controls'] if n in mappings]
            mask=Image.new('L',source.size)
            put_shape(mask,region['bounds'],region.get('shape','ellipse'),k,helper,region.get('radius',.12))
            box=mask.getbbox()
            if box is None:continue
            yy,xx=np.mgrid[box[1]:box[3],box[0]:box[2]]
            distances=[]
            for n in ids:
                x,y,w,h=components[n]['bounds'];distances.append((xx-(x+w/2)*k)**2+(yy-(y+h/2)*k)**2)
            owners=np.argmin(distances,axis=0)
            for i,n in enumerate(ids):
                part=Image.new('L',source.size)
                part.paste(Image.fromarray(np.where(owners==i,np.asarray(mask.crop(box)),0).astype('uint8')),box[:2])
                active[n]=ImageChops.lighter(active[n],part)
        label_regions={name:list(regions) for name,regions in options.get('labels',{}).items()}
        if options.get('autoInk'):
            for name in mappings:
                if name not in options.get('autoInkControls',mappings):continue
                if components[name]['type'] in ('dpad','analog-stick','analog-joystick','digital-joystick','directional-disc'):continue
                x,y,w,h=components[name]['bounds'];margin=max(w,h)*.50
                label_regions.setdefault(name,[]).append([max(0,x-margin),max(0,y-margin),w+2*margin,h+2*margin,options['autoInk'],True])
        for name,regions in label_regions.items():
            if name not in active:continue
            for region in regions:
                bounds,ink=region[:4],region[4]
                box=crop_box(bounds,k);rgb=np.asarray(source.crop(box)).astype(float)
                r,g,b=rgb[:,:,0],rgb[:,:,1],rgb[:,:,2]
                automatic=len(region)>5 and region[5]
                available=np.asarray(holes.crop(box))<128
                luminance=(r+g+b)/3
                background=float(np.median(luminance[available])) if np.any(available) else 128
                if ink=='red':selected=(r>70)&(r>g*1.3)&(r>b*1.3)
                elif ink=='blue':selected=(b>r*1.3)&(b>g*1.05)&(b<160)
                elif ink=='midlight':selected=(luminance>max(90,background+20) if automatic else luminance>90)&(luminance<210)
                elif ink=='light':selected=(luminance>max(150,background+25) if automatic else luminance>150)&(np.maximum.reduce([r,g,b])-np.minimum.reduce([r,g,b])<90)
                else:selected=luminance<(min(110,background-25) if automatic else 110)
                glyph=Image.fromarray(np.where(selected&available,255,0).astype('uint8'))
                if automatic:
                    # Reject case/background blobs cut by the search window;
                    # curated legend boxes intentionally retain their exact edges.
                    border=[(x,0) for x in range(glyph.width)]+[(x,glyph.height-1) for x in range(glyph.width)]+[(0,y) for y in range(glyph.height)]+[(glyph.width-1,y) for y in range(glyph.height)]
                    for point in border:
                        if glyph.getpixel(point)==255:ImageDraw.floodfill(glyph,point,0)
                part=Image.new('L',source.size);part.paste(glyph,box[:2])
                active[name]=ImageChops.lighter(active[name],part)
                legends[name]=ImageChops.lighter(legends[name],part)
        records={};composite=source.copy().convert('RGBA');composite.putalpha(0)
        for name,control in mappings.items():
            mask=ImageChops.subtract(active[name],holes)
            file=dest/profile/(name+'.svg')
            box=trace_colours(source,mask,profile+' · '+name+' trim',file,helper,legends[name])
            if box is None:continue
            # Derive the transform from the existing imported surface: it already
            # includes the catalog's cropped controller frame / isotropic scale.
            anchor=layout['profiles'][profile]['controls'][control]
            c=components[name]['bounds'];sx=anchor['width']/c[2];sy=anchor['height']/c[3]
            records[control]={'svg':f'decorations/{profile}/{name}.svg',
                'x':anchor['x']+(box[0]/k-c[0])*sx,'y':anchor['y']+(box[1]/k-c[1])*sy,
                'width':(box[2]-box[0])/k*sx,'height':(box[3]-box[1])/k*sy,
                'rotation':anchor['rotation'],'zIndex':anchor['zIndex']}
            layer=source.copy().convert('RGBA');layer.putalpha(mask);composite=Image.alpha_composite(composite,layer)
            total+=1
        # Alias that shares the three-button Genesis reference.
        if profile=='genesis' and 'start' in records:records['START']=records['start']
        result['profiles'][profile]={'reference':spec['reference'],'referenceSha256':digest,
            'referenceCredit':layout['profiles'][profile]['referenceCredit'],'controls':records}
        composite.thumbnail((700,700));composite.save(preview_dir/(profile+'-trim.png'))
        print(profile,len(records),flush=True)
    vmu=ROOT/'artwork/controller-references/vmu/assets.json'
    if vmu.exists():result['profiles']['vmu']=json.loads(vmu.read_text())['decoration']
    (dest.parent/'decorations.json').write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n')
    print(f'Imported {total} traced bezel/legend layers across {len(result["profiles"])} controller references')

if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('catalog',type=Path)
    import_decorations(parser.parse_args().catalog)
