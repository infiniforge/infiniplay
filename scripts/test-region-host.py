#!/usr/bin/env python3
"""Exercise the actual compiled host's option lifetime across regional sessions."""
from pathlib import Path
import os
import subprocess
ROOT=Path(__file__).resolve().parents[1]
out=ROOT/'build/region-host';out.mkdir(parents=True,exist_ok=True)
source=out/'probe.cpp'
source.write_text(r'''
#include "environment.h"
#include <cassert>
#include <iostream>
int main() {
 auto& env=Environment::getInstance();
 env.initialize("firmware/usa","saves/usa",nullptr);
 env.updateVariable("genesis_plus_gx_region_detect","ntsc-u");
 env.updateVariable("genesis_plus_gx_system_hw","master system");
 assert(env.getVariables().size()==2);
 env.deinitialize();
 env.initialize("firmware/europe","saves/europe",nullptr);
 assert(env.getVariables().empty());
 bool dirty=true;
 assert(env.handle_callback_environment(RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE,&dirty));
 assert(!dirty);
 env.updateVariable("genesis_plus_gx_region_detect","pal");
 retro_variable defaults[]={{"genesis_plus_gx_region_detect","Region; auto|ntsc-u|pal|ntsc-j"},{nullptr,nullptr}};
 assert(env.handle_callback_environment(RETRO_ENVIRONMENT_SET_VARIABLES,defaults));
 retro_variable value={"genesis_plus_gx_region_detect",nullptr};
 assert(env.handle_callback_environment(RETRO_ENVIRONMENT_GET_VARIABLE,&value));
 assert(std::string(value.value)=="pal");
 // A new initialization must also recover cleanly if teardown was interrupted.
 env.initialize("firmware/japan","saves/japan",nullptr);
 assert(env.getVariables().empty());
 env.updateVariable("genesis_plus_gx_region_detect","ntsc-j");
 value={"genesis_plus_gx_region_detect",nullptr};
 assert(env.handle_callback_environment(RETRO_ENVIRONMENT_GET_VARIABLE,&value));
 assert(std::string(value.value)=="ntsc-j");
 env.deinitialize();
 std::cout << "PASS actual host: session options and dirty flags reset; new PAL/Japan overrides survive core defaults\n";
}
''')
libs=Path(os.environ.get('PLAY_TEST_LIBS',ROOT/'build/native/jni/arm64-v8a'))
subprocess.run(['clang++','-std=c++17','-I'+str(ROOT/'third_party/libretrodroid/libretrodroid/src/main/cpp'),'-I'+str(ROOT/'third_party/libretrodroid/libretrodroid/src/main/cpp/libretro/libretro-common/include'),str(source),
 '-L'+str(libs),'-llibretrodroid','-Wl,--allow-shlib-undefined','-o',str(out/'probe')],check=True)
env=os.environ.copy();env['LD_LIBRARY_PATH']=str(libs)+':'+env.get('LD_LIBRARY_PATH','')
subprocess.run([str(out/'probe')],env=env,check=True)
