// Platform callback adapter for the pinned Flycast core; no emulation or file I/O.
#include "types.h"
#include "hw/maple/maple_if.h"
#include <array>
#include <mutex>
#include <cstring>
namespace {std::mutex lock;std::array<unsigned char,48*32> pixels{};}
extern "C" void __real__Z15push_vmu_screeniiPh(int,int,unsigned char*);
extern "C" void __wrap__Z15push_vmu_screeniiPh(int bus,int port,unsigned char* data) {
    if(bus==0 && port==0 && data){std::lock_guard<std::mutex> guard(lock);for(size_t i=0;i<pixels.size();++i)pixels[i]=data[i]==0?1:0;}
    __real__Z15push_vmu_screeniiPh(bus,port,data);
}
extern "C" __attribute__((visibility("default"))) void play_vmu_clear_lcd(){std::lock_guard<std::mutex> guard(lock);pixels.fill(0);}
extern "C" __attribute__((visibility("default"))) int play_vmu_lcd(unsigned char* target,size_t size) {
    if(!target || size!=pixels.size())return 0;
    std::lock_guard<std::mutex> guard(lock);std::memcpy(target,pixels.data(),size);return 1;
}
// Read the current card through Flycast's existing Maple protocol implementation,
// including writes not yet flushed to disk. Call only while the core is suspended.
extern "C" __attribute__((visibility("default"))) int play_vmu_card(unsigned char* target,size_t size) {
    if(!target || size!=128*1024)return 0;
    auto device=MapleDevices[0][0];if(!device)return 0;
    for(unsigned block=0;block<256;block++) {
        u32 request[]={0x0200010b,MFID_1_Storage,__builtin_bswap32(block)},reply[256]{};
        auto count=device->RawDma(request,sizeof(request),reply);
        if(count!=524 || (reply[0]&255)!=MDRS_DataTransfer || reply[1]!=MFID_1_Storage)return 0;
        std::memcpy(target+block*512,reply+3,512);
    }
    return 1;
}
