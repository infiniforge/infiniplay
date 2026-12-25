// InfiniPlay-owned Libretro frontend for the unmodified Cadmium RS-M8001 interpreter.
#include "libretro.h"
#include "chip8rsm8k1detail.hpp"
#include <algorithm>
#include <array>
#include <cstring>
#include <cstdlib>
#include <chrono>
#include <memory>
#include <vector>
using namespace emu::rsm8k1detail;
namespace {
retro_environment_t env;
retro_log_printf_t logger=nullptr;
retro_video_refresh_t video;
retro_audio_sample_t sample;
retro_audio_sample_batch_t batch;
retro_input_poll_t poll;
retro_input_state_t input;
constexpr unsigned RATE=44100, FPS=50, SAMPLES=RATE/FPS;
unsigned ips=500000, debt=0;
uint32_t initialSeed() {
 retro_variable v{"infiniplay_mega_seed",nullptr};
 if(env&&env(RETRO_ENVIRONMENT_GET_VARIABLE,&v)&&v.value) {
  char* end=nullptr;auto seed=strtoul(v.value,&end,10);
  if(end&&!*end&&seed&&seed<=UINT32_MAX)return uint32_t(seed);
 }
 auto time=uint64_t(std::chrono::steady_clock::now().time_since_epoch().count());
 auto seed=uint32_t(time)^uint32_t(time>>32);
 return seed?seed:0x6d2b79f5u;
}
// The keypad mapping matches the three existing JAXE profiles.
constexpr unsigned hexorder[16]={0,3,1,2,10,4,8,6,5,7,11,12,9,13,14,15};
struct Host:Platform {
 std::vector<uint8_t> ram=std::vector<uint8_t>(1<<24), rom;
 std::array<uint32_t,256*192> front{};
 uint32_t keys=0, random=0x6d2b79f5u;
 unsigned frequency=0, length=0, offset=0;
 uint64_t phase=0;
 bool looping=false, active=false, failed=false;
 // The adapter owns the 50 Hz clock. Do not let the interpreter's wall-clock
 // polling tie timers to instruction throughput or pause duration.
 uint32_t millis() override {return 0;}
 HostInput pollInput() override {HostInput h;h.chipKeys=keys;return h;}
 uint32_t pollKeycode() override {return keys?1:0;}
 void setDisplaySize(int,int) override {}
 void drawPixel(int x,int y,uint32_t color) override {
  if(x>=0&&x<256&&y>=0&&y<192) front[y*256+x]=color&0xffffff;
 }
 void present() override {}
 void playMegaChipSound(uint16_t hz,uint32_t n,std::span<const uint8_t> bytes) override {
  active=hz&&n;frequency=hz;length=n;phase=0;
  offset=n?unsigned(bytes.data()-ram.data()):0;
 }
 void stopMegaChipSound() override {active=false;}
 int16_t audio() {
  if(!active)return 0;
  uint64_t index=phase/RATE;
  if(index>=length) {
   if(!looping){active=false;return 0;}
   phase%=uint64_t(length)*RATE;index=phase/RATE;
  }
  int16_t value=(int(ram.at(offset+index))-128)*128;
  phase+=frequency;return value;
 }
};
std::unique_ptr<Host> host;
std::unique_ptr<Interpreter> cpu;
void options() {
 retro_variable v{"infiniplay_mega_ips",nullptr};
 if(env&&env(RETRO_ENVIRONMENT_GET_VARIABLE,&v)&&v.value) {
  char* end=nullptr;auto parsed=strtoul(v.value,&end,10);
  if(end&&!*end)ips=std::clamp<unsigned long>(parsed,60,500000);
 }
}
void restart() {
 auto saved=host->rom;
 host=std::make_unique<Host>();host->rom=std::move(saved);
 cpu=std::make_unique<Interpreter>(*host);cpu->state().memory=host->ram;
 cpu->loadRom(host->rom);cpu->state().emulationMode=0;host->random=initialSeed();debt=0;
}
}
extern "C" {
RETRO_API unsigned retro_api_version(){return RETRO_API_VERSION;}
RETRO_API void retro_set_environment(retro_environment_t cb){env=cb;}
RETRO_API void retro_set_video_refresh(retro_video_refresh_t cb){video=cb;}
RETRO_API void retro_set_audio_sample(retro_audio_sample_t cb){sample=cb;}
RETRO_API void retro_set_audio_sample_batch(retro_audio_sample_batch_t cb){batch=cb;}
RETRO_API void retro_set_input_poll(retro_input_poll_t cb){poll=cb;}
RETRO_API void retro_set_input_state(retro_input_state_t cb){input=cb;}
RETRO_API void retro_set_controller_port_device(unsigned,unsigned){}
RETRO_API void retro_init(){
 ips=500000;debt=0;
 retro_log_callback logging{};logger=env(RETRO_ENVIRONMENT_GET_LOG_INTERFACE,&logging)?logging.log:nullptr;
 static const retro_variable vars[]={{"infiniplay_mega_ips","Instructions per second; 500000|250000|100000|50000|10000|1000|60"},{"infiniplay_mega_seed","Random seed; auto"},{nullptr,nullptr}};
 env(RETRO_ENVIRONMENT_SET_VARIABLES,const_cast<retro_variable*>(vars));
 auto format=RETRO_PIXEL_FORMAT_XRGB8888;env(RETRO_ENVIRONMENT_SET_PIXEL_FORMAT,&format);
 options();
}
RETRO_API void retro_deinit(){cpu.reset();host.reset();}
RETRO_API void retro_get_system_info(retro_system_info* info){
 *info={"Cadmium Mega-Chip","77fe529-adapter2","ch8|mc8",false,false};
}
RETRO_API void retro_get_system_av_info(retro_system_av_info* info){
 *info={{256,192,256,192,4.f/3},{FPS,RATE}};
}
RETRO_API bool retro_load_game(const retro_game_info* game){
 if(!game||!game->data||!game->size||game->size>(1<<24)-512)return false;
 try {
  host=std::make_unique<Host>();auto bytes=static_cast<const uint8_t*>(game->data);
  host->rom.assign(bytes,bytes+game->size);restart();options();return true;
 } catch(...) {cpu.reset();host.reset();return false;}
}
RETRO_API bool retro_load_game_special(unsigned,const retro_game_info*,size_t){return false;}
RETRO_API void retro_unload_game(){cpu.reset();host.reset();}
RETRO_API void retro_reset(){if(host)restart();}
RETRO_API void retro_run(){
 if(!host||!cpu||host->failed)return;
 bool changed=false;if(env(RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE,&changed)&&changed)options();
 if(poll)poll();host->keys=0;
 for(unsigned k=0;k<16;k++)if(input&&input(0,RETRO_DEVICE_JOYPAD,0,hexorder[k]))host->keys|=1u<<k;
 // Key opcodes poll through Platform. Preserve the interpreter's latched key
 // while Fx0A waits for release; polling here would erase it on that frame.
 unsigned budget=(ips+debt)/FPS;debt=(ips+debt)%FPS;
 std::array<int16_t,SAMPLES*2> pcm{};unsigned written=0;
 auto render=[&](unsigned until){while(written<until){auto value=host->audio();pcm[written*2]=pcm[written*2+1]=value;++written;}};
 try {
  for(unsigned step=0;step<budget&&!cpu->state().exit;step++) {
   // Advance PCM to the instruction boundary, then let an opcode start/stop it.
   render(uint64_t(step)*SAMPLES/budget);
   auto pc=cpu->state().programCounter;
   const auto opcode=(unsigned(cpu->readByte(pc))<<8)|cpu->readByte(pc+1);
   if((opcode&0xff00)==0x0600)host->looping=(opcode&255)==0;
   const bool presented=opcode==0x00e0 && cpu->state().megaChipEnabled;
   cpu->runCpu(1.f);
   if((opcode&0xf000)==0xc000) {
    // CxNN specifies a random byte AND NN, not the historical 256-byte table.
    // That table correlates rejection sampling with the following birth roll:
    // its only accepted values for one worker (00/03) are followed by 11/BA,
    // which never pass &3==0. A full-period source avoids that permanent lock.
    auto& rng=host->random;rng^=rng<<13;rng^=rng>>17;rng^=rng<<5;
    cpu->state().vreg[(opcode>>8)&15]=uint8_t(rng>>24)&uint8_t(opcode);
   }
   // Mega CLS is a presentation boundary, matching the native outer loop.
   // A guest yield or key wait idles the CPU, not the timers or PCM clock.
   if(presented||cpu->waiting())break;
  }
  render(SAMPLES);
  // Timers keep their native cadence even at one instruction per frame.
  auto& state=cpu->state();if(state.delayTimer)--state.delayTimer;
  if(state.soundTimer)--state.soundTimer;
 } catch(const std::exception& error) {
  if(logger)logger(RETRO_LOG_ERROR,"Mega-Chip stopped at PC 0x%x: %s\n",cpu->state().programCounter+512,error.what());
  host->failed=true;host->active=false;env(RETRO_ENVIRONMENT_SHUTDOWN,nullptr);
 } catch(...) {
  if(logger)logger(RETRO_LOG_ERROR,"Mega-Chip interpreter failed\n");
  host->failed=true;host->active=false;env(RETRO_ENVIRONMENT_SHUTDOWN,nullptr);
 }
 if(batch)batch(pcm.data(),SAMPLES);else if(sample)for(unsigned i=0;i<SAMPLES;i++)sample(pcm[2*i],pcm[2*i+1]);
 if(video)video(host->front.data(),256,192,256*sizeof(uint32_t));
 if(cpu->state().exit)env(RETRO_ENVIRONMENT_SHUTDOWN,nullptr);
}
// The upstream interpreter has private key-wait state with no snapshot API.
// Decline states rather than writing incomplete snapshots containing host pointers.
RETRO_API size_t retro_serialize_size(){return 0;}
RETRO_API bool retro_serialize(void*,size_t){return false;}
RETRO_API bool retro_unserialize(const void*,size_t){return false;}
RETRO_API unsigned retro_get_region(){return RETRO_REGION_PAL;}
RETRO_API void retro_cheat_reset(){}
RETRO_API void retro_cheat_set(unsigned,bool,const char*){}
RETRO_API void* retro_get_memory_data(unsigned id){return host&&id==RETRO_MEMORY_SYSTEM_RAM?host->ram.data():nullptr;}
RETRO_API size_t retro_get_memory_size(unsigned id){return host&&id==RETRO_MEMORY_SYSTEM_RAM?host->ram.size():0;}
}
