#!/usr/bin/env python3
"""Execute the real host light-gun JNI/polling adapter on Termux, without games."""
from pathlib import Path
import os, subprocess
ROOT=Path(__file__).resolve().parents[1]
out=ROOT/'build/lightgun';out.mkdir(parents=True,exist_ok=True)
source=out/'host-probe.cpp'
source.write_text(r'''
#include "input.h"
#include <cassert>
#include <cmath>
#include <iostream>
extern "C" void Java_com_infiniplay_NativeScreens_gun(void*,void*,int,float,float,unsigned char);
extern "C" void Java_com_infiniplay_NativeScreens_resetGuns(void*,void*);
int main() {
 libretrodroid::Input input;
 auto poll=[&](unsigned device,unsigned id){return input.getInputState(1,device,0,id);};
 auto aim=[](float x,float y,bool down){Java_com_infiniplay_NativeScreens_gun(nullptr,nullptr,1,x,y,down);};
 Java_com_infiniplay_NativeScreens_resetGuns(nullptr,nullptr);
 assert(poll(4,15)==1 && poll(4,2)==0);
 aim(.25f,.75f,true);
 assert(poll(4,13)==-16384 && poll(4,14)==16384 && poll(4,2)==1 && poll(4,15)==0);
 assert(poll(260,13)==-16384 && poll(516,14)==16384);
 aim(-1,-1,false);
 assert(poll(4,13)==-16384 && poll(4,2)==0 && poll(4,15)==0);
 input.onKeyEvent(0,0,96);assert(poll(4,2)==1);
 input.onKeyEvent(0,1,96);assert(poll(4,2)==0);
 aim(-1,2,true);assert(poll(4,15)==1 && poll(4,16)==1 && poll(4,13)==-32768);
 aim(NAN,0,true);assert(poll(4,15)==1);
 Java_com_infiniplay_NativeScreens_resetGuns(nullptr,nullptr);
 assert(poll(4,15)==1 && poll(4,2)==0);
 assert(input.getInputState(5,4,0,2)==0);
 std::cout << "PASS actual host JNI: coordinates, subclasses, trigger/release, retained cursor, offscreen reload, controller trigger, reset\n";
}
''')
libs=ROOT/'build/native/jni/arm64-v8a'
subprocess.run(['clang++','-std=c++17','-I'+str(ROOT/'third_party/libretrodroid/libretrodroid/src/main/cpp'),str(source),
 '-L'+str(libs),'-llibretrodroid','-Wl,--allow-shlib-undefined','-o',str(out/'host-probe')],check=True)
env=os.environ.copy();env['LD_LIBRARY_PATH']=str(libs)+':'+env.get('LD_LIBRARY_PATH','')
subprocess.run([str(out/'host-probe')],env=env,check=True)
