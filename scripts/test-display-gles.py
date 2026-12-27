#!/usr/bin/env python3
"""Probe shipped LCD endpoints and CRT order using a working GLES3 EGL driver.

Consumes the pinned library's test helper and shaders; this does not exercise
Android Activity presentation or establish full on-device visual acceptance.
"""
import importlib.util,sys
from pathlib import Path
sys.dont_write_bytecode=True
lib=Path(__file__).resolve().parents[1]/'libraries/libinfinifx'
spec=importlib.util.spec_from_file_location('fx_gpu',lib/'scripts/test-stereo-gles.py')
m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)
g=m.GPU()
try:
 lcd=g.program('LCD');crt=g.program('CRT')
 image=g.image(2,1,[0,0,0,255,255,255,255,255]);target=g.image(32,16)
 for dark,light in [((.06,.14,.06),(.48,.64,.36)),((.12,.15,.11),(.48,.64,.36)),((.14,.008,.004),(.95,.08,.05)),((.18,.07,.015),(1.,.48,.08)),((0.,0.,0.),(.72,.72,.68))]:
  data=g.draw(lcd,[image],target,{'uLogicalSize':(2.,1.),'uOutputSize':(32.,16.),'uMode':0,'uGrayscaleBits':1,'uColorBits':8,'uGrayscaleDarkColor':dark,'uGrayscaleLightColor':light,'uGrayscaleTint':light,'uSubpixelLayout':0,'uPixelGap':0.,'uPixelGapTone':1,'uOutputColorEncoding':0})
  m.near(m.pixel(data,32,8,8),tuple(round(v*255) for v in dark)+(255,))
  m.near(m.pixel(data,32,24,8),tuple(round(v*255) for v in light)+(255,))
 print('PASS actual GLES: five saved LCD dark/light palettes reach their expected rendered endpoints')
 white=g.image(1,1,[255,255,255,255]);output=g.image(64,16)
 opts={'uOutputSize':(64.,16.),'uMaskStrength':1.,'uMaskPitch':9.,'uMask':1,'uOrientation':0,'uOutputColorEncoding':0}
 rgb=g.draw(crt,[white],output,{**opts,'uBgrOrder':0})
 bgr=g.draw(crt,[white],output,{**opts,'uBgrOrder':1})
 assert rgb!=bgr,'CRT order did not change rendered pixels'
 for p in range(0,len(rgb),4):m.near(tuple(bgr[p:p+4]),(rgb[p+2],rgb[p+1],rgb[p],rgb[p+3]),1)
 print('PASS actual GLES: CRT BGR preserves green and swaps red/blue phosphors')
finally:g.close()
