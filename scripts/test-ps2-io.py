#!/usr/bin/env python3
"""Exercise the PS2 stdio/VFS bridge with short reads and >4 GiB positions."""
from pathlib import Path
import subprocess,ctypes
ROOT=Path(__file__).resolve().parents[1]
out=ROOT/'build/ps2-io-test';out.mkdir(parents=True,exist_ok=True)
(out/'probe.cpp').write_text(r'''
#include "ext/libretro.h"
#include <cstdio>
#include <cstdint>
#include <algorithm>
#include <cstring>
struct File {int64_t pos=0;};
static int opens=0, closes=0, reads=0;
static constexpr int64_t length=8LL*1024*1024*1024;
static retro_vfs_interface api{};
static retro_vfs_file_handle* openFile(const char* path,unsigned mode,unsigned) {
 if(std::strcmp(path,"/virtual/disc.iso") || mode!=RETRO_VFS_FILE_ACCESS_READ)return nullptr;
 ++opens;return reinterpret_cast<retro_vfs_file_handle*>(new File);
}
static int closeFile(retro_vfs_file_handle* f) {++closes;delete reinterpret_cast<File*>(f);return 0;}
static int64_t seek(retro_vfs_file_handle* f,int64_t offset,int origin) {
 auto file=reinterpret_cast<File*>(f);auto p=(origin==0?0:origin==1?file->pos:length)+offset;
 if(p<0)return -1;return file->pos=p;
}
static int64_t readFile(retro_vfs_file_handle* f,void* data,uint64_t count) {
 ++reads;auto file=reinterpret_cast<File*>(f);if(file->pos>=length)return 0;
 auto n=std::min<uint64_t>({count,65536,static_cast<uint64_t>(length-file->pos)});
 for(uint64_t i=0;i<n;++i)static_cast<unsigned char*>(data)[i]=(file->pos+i)%251;
 file->pos+=n;return n;
}
static bool env(unsigned cmd,void* opaque) {
 if(cmd!=RETRO_ENVIRONMENT_GET_VFS_INTERFACE)return false;
 auto info=static_cast<retro_vfs_interface_info*>(opaque);info->iface=&api;return true;
}
extern "C" void play_ps2_set_environment(retro_environment_t) {}
extern "C" int probe() {
 api.open=openFile;api.close=closeFile;api.seek=seek;api.read=readFile;
 retro_set_environment(env);
 FILE *a=fopen("/virtual/disc.iso","rb"),*b=fopen("/virtual/disc.iso","rb");
 if(!a || !b)return 1;
 unsigned char data[96000];
 if(fread(data,1,sizeof(data),a)!=sizeof(data))return 2;
 for(size_t i=0;i<sizeof(data);++i)if(data[i]!=i%251)return 3;
 int64_t at=6LL*1024*1024*1024+123;
 if(fseeko(a,at,SEEK_SET) || ftello(a)!=at || fgetc(a)!=at%251 || ftello(b)!=0 || fgetc(b)!=0)return 4;
 if(fseeko(a,-3,SEEK_END) || fread(data,1,10,a)!=3 || !feof(a))return 5;
 fclose(a);fclose(b);
 return opens==2 && closes==2 && reads>=4?0:6;
}
''')
subprocess.run(['clang++','-std=c++17','-DPLAY_PS2_IO_PROBE','-shared','-fPIC','-Wl,--wrap=fopen','-Wl,-z,max-page-size=16384','-I'+str(ROOT/'third_party/play_ps2/Source/ui_libretro'),str(ROOT/'src/main/cpp/play_ps2_io.cpp'),str(out/'probe.cpp'),'-o',str(out/'probe.so')],check=True)
lib=ctypes.CDLL(str(out/'probe.so'));result=lib.probe();assert result==0,result
print('PS2 VFS stdio bridge passed: 64 KiB short reads, 8 GiB image, independent cursors, 6 GiB seek, EOF and close')
