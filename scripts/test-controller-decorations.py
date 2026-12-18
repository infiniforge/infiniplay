#!/usr/bin/env python3
"""Check packaged trim is standalone vector art with valid source anchors/credits."""
from pathlib import Path
import json
import math
import xml.etree.ElementTree as ET

root=Path(__file__).resolve().parents[1]
assets=root/'src/main/assets/controllers'
art=json.loads((assets/'layouts.json').read_text())
decor=json.loads((assets/'decorations.json').read_text())
assert decor['schemaVersion']==1
paths=set()
for profile,record in decor['profiles'].items():
    assert len(record['referenceSha256'])==64 and record['referenceCredit']
    assert record['controls']
    for control,entry in record['controls'].items():
        assert control in art['profiles'][profile]['controls']
        assert all(math.isfinite(entry[k]) for k in ['x','y','width','height','rotation'])
        assert entry['width']>0 and entry['height']>0
        path=assets/entry['svg'];assert path.is_relative_to(assets/'decorations')
        data=path.read_bytes();assert len(data)<=256*1024,('Oversized decoration',path)
        assert b'<!DOCTYPE' not in data and b'<!ENTITY' not in data
        node=ET.fromstring(data)
        assert node.tag.endswith('svg')
        assert all(e.tag.rsplit('}',1)[-1] in {'svg','title','desc','g','path'} for e in node.iter()),path
        assert any(e.tag.endswith('path') and e.get('d') for e in node.iter()),path
        assert b'data:' not in data and b'<image' not in data and b'<text' not in data,path
        paths.add(path)
def colours(name):
    node=ET.fromstring((assets/'decorations'/name).read_bytes())
    return [tuple(int(n.get('fill')[i:i+2],16) for i in (1,3,5)) for n in node.iter() if n.get('fill','').startswith('#')]
assert any(r>g*1.3 and r>b*1.3 for r,g,b in colours('nes/select.svg')), 'NES shell ink lost its red palette'
assert any(b>r*1.3 and b>g*1.05 for r,g,b in colours('gb/button-a.svg')), 'Game Boy shell ink lost its blue palette'
for key in ('start','select'):
    cap=art['profiles']['gba']['controls'][key]
    trim=decor['profiles']['gba']['controls'][key]
    assert trim['x']<cap['x'] and trim['x']+trim['width']<cap['x']+cap['width']*1.5, 'GBA label must remain left of its cap, outside the screen'
print(f'PASS {len(paths)} standalone vector decorations, {len(decor["profiles"])} credited references, valid control anchors; no raster payloads or font dependency')
