#!/usr/bin/env python3
from pathlib import Path
import subprocess,ctypes
root=Path(__file__).resolve().parents[1];out=root/'build/vulkan-host-test';out.mkdir(parents=True,exist_ok=True)
subprocess.run(['clang++','-std=c++17','-fPIC','-shared','-Isrc/main/cpp','-Ithird_party/xemu/ui','-Ithird_party/citra/externals/vulkan-headers/include','src/main/cpp/play_vulkan.cpp','scripts/vulkan-host-probe.cpp','-L/system/lib64','-lvulkan','-Wl,-z,max-page-size=16384','-Wl,--no-undefined','-o',str(out/'probe.so')],cwd=root,check=True)
assert ctypes.CDLL(str(out/'probe.so')).probe()==0
print('Vulkan host passed: device negotiation, semaphore synchronization, two image copies, color order, buffer reuse and teardown')
