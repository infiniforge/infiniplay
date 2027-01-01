// InfiniPlay-owned Libretro frontend for the unmodified Cadmium RS-M8001 interpreter.
#include "libretro.h"
#include "chip8rsm8k1detail.hpp"
#include <algorithm>
#include <array>
#include <cstring>
#include <cstdlib>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <string>
#include <memory>
#include <type_traits>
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
unsigned ips=500000, debt=0, timerPhase=0;
bool automatic=true;
struct AutoGovernor {
 bool active=false, sampled=false, waitCondition=false;
 uint32_t waitPc=0, conditionPc=0, busyEnd=0;
 unsigned waitReg=0, ticks=0, productive=0, samples[8]{}, sampleCount=0, next=0, frames=0;
 std::string statusPath;
} governor;
std::unique_ptr<Interpreter> cpu;
void publishRate() {
 if(governor.statusPath.empty() && env) {
  const char* directory=nullptr;
  if(env(RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY,&directory)&&directory&&*directory)
   governor.statusPath=std::string(directory)+"/chip8-auto-ips.txt";
 }
 if(!governor.statusPath.empty()) {FILE* f=fopen(governor.statusPath.c_str(),"w");if(f){fprintf(f,"%u\n",ips);fclose(f);}}
}
bool timerCondition(uint16_t op,unsigned reg) {
 unsigned x=(op>>8)&15,y=(op>>4)&15;
 switch(op>>12){case 3:case 4:return x==reg&&(op&255)==0;case 5:case 9:return (op&15)==0&&(x==reg||y==reg);default:return false;}
}
bool isBusy(uint32_t pc) {return governor.busyEnd>governor.waitPc&&pc>=governor.waitPc&&pc<governor.busyEnd;}
void observe(uint32_t pc,uint16_t op) {
 if(!automatic)return;
 const auto& state=cpu->state();
 const bool busy=isBusy(pc);
 if(governor.active&&!busy&&governor.productive<10000000)++governor.productive;
 if((op&0xf0ff)==0xf007){governor.waitPc=pc;governor.waitReg=(op>>8)&15;governor.waitCondition=false;}
 else if(governor.waitPc&&timerCondition(op,governor.waitReg)){governor.conditionPc=pc;governor.waitCondition=true;}
 else if((op&0xf000)==0x1000&&governor.waitCondition&&(op&0x0fff)>=0x200&&((op&0x0fff)-0x200)==governor.waitPc){
  governor.busyEnd=pc+2;if(governor.active&&governor.productive>=3)governor.productive-=3;
 }
 if((op&0xf0ff)==0xf015){governor.ticks=state.vreg[(op>>8)&15];governor.active=governor.ticks>0;governor.sampled=false;governor.productive=0;}
 if(governor.active&&governor.busyEnd&&pc==governor.conditionPc&&state.delayTimer==0&&!governor.sampled&&governor.ticks&&governor.productive){
  unsigned candidate=unsigned(std::clamp(double(governor.productive)*60.0/governor.ticks*1.20,60.0,500000.0)+0.5);
  governor.samples[governor.next++%8]=candidate;if(governor.sampleCount<8)++governor.sampleCount;governor.sampled=true;
  if(governor.sampleCount>=3){
   auto values=std::vector<unsigned>(governor.samples,governor.samples+governor.sampleCount);std::sort(values.begin(),values.end());
   unsigned median=values[values.size()/2];std::vector<unsigned> deviations;for(auto value:values)deviations.push_back(value>median?value-median:median-value);std::sort(deviations.begin(),deviations.end());
   double confidence=std::min(1.0,governor.sampleCount/6.0)*(1.0-(median?double(deviations[deviations.size()/2])/median:1.0));
   if(confidence>=.35){double blend=.35*confidence;unsigned next=unsigned(ips*(1.0-blend)+median*blend+.5);if(next<60)next=60;if(next>500000)next=500000;if(std::abs(double(next)-ips)/ips>=.08){ips=next;publishRate();}}
  }
 }
}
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

constexpr uint32_t SNAPSHOT_MAGIC=0x4d435053;
constexpr uint32_t SNAPSHOT_VERSION=1;
struct SnapshotCursor {
 uint8_t* output=nullptr;
 const uint8_t* input=nullptr;
 size_t capacity=0, position=0;
 bool reading=false, valid=true;
 void transfer(void* value,size_t count) {
  if(!valid)return;
  if(reading) {
   if(position>capacity||count>capacity-position){valid=false;return;}
   std::memcpy(value,input+position,count);
  } else if(output) {
   if(position>capacity||count>capacity-position){valid=false;return;}
   std::memcpy(output+position,value,count);
  }
  position+=count;
 }
 template<class T> void value(T& item) {
  static_assert(std::is_trivially_copyable_v<T>);
  transfer(&item,sizeof(T));
 }
 template<class T,size_t N> void value(std::array<T,N>& items) {
  static_assert(std::is_trivially_copyable_v<T>);
  transfer(items.data(),sizeof(T)*N);
 }
};
void snapshotState(SnapshotCursor& c,State& s) {
 c.value(s.vreg);c.value(s.iregister);c.value(s.programCounter);c.value(s.stack);c.value(s.currentStack);
 c.value(s.rom);c.value(s.romSize);c.value(s.screen);c.value(s.tempScreen);c.value(s.megaChipBuffer);c.value(s.megaChipPalette);
 c.value(s.keys);c.value(s.keyPressed);c.value(s.lastKey);c.value(s.keyMapOffset);
 c.value(s.delayTimer);c.value(s.soundTimer);c.value(s.currentTick);c.value(s.ticksPerFrame);c.value(s.chipTime);
 c.value(s.screenWidth);c.value(s.screenHeight);c.value(s.charset);c.value(s.exit);c.value(s.randomCount);
 c.value(s.extendedMode);c.value(s.megaChipEnabled);c.value(s.emulationMode);c.value(s.debugMode);c.value(s.colorScheme);c.value(s.noKey);
 c.value(s.megaChipSpriteWidth);c.value(s.megaChipSpriteHeight);c.value(s.megaChipAlpha);c.value(s.megaChipBlendMode);c.value(s.megaChipCollisionColor);
 c.value(s.megaChipSound.sampleLength);c.value(s.megaChipSound.remaining);c.value(s.megaChipSound.frequency);c.value(s.megaChipSound.step);c.value(s.megaChipSound.cursor);c.value(s.megaChipSound.dataOffset);
 c.value(s.offsets);c.value(s.ramPos);c.value(s.iregAddr);c.value(s.foregroundColor);c.value(s.backgroundColor);
 c.value(s.currentFrame);c.value(s.drawnPixels);c.value(s.collisionPixels);
}
uint64_t romSignature(const Host& h) {
 uint64_t hash=1469598103934665603ull;
 for(uint8_t b:h.rom){hash^=b;hash*=1099511628211ull;}
 return hash;
}
void snapshotPayload(SnapshotCursor& c,State& state,Host& h,uint32_t& savedIps,uint32_t& savedDebt,uint32_t& savedTimerPhase,
                    bool& waitingKey,bool& waitingRelease,uint8_t& waitingRegister) {
 uint32_t magic=SNAPSHOT_MAGIC,version=SNAPSHOT_VERSION,ramSize=uint32_t(h.ram.size());uint64_t signature=romSignature(h);
 c.value(magic);c.value(version);c.value(signature);c.value(ramSize);c.value(savedIps);c.value(savedDebt);c.value(savedTimerPhase);
 snapshotState(c,state);c.transfer(h.ram.data(),h.ram.size());c.value(h.front);
 c.value(h.random);c.value(h.frequency);c.value(h.length);c.value(h.offset);c.value(h.phase);c.value(h.looping);c.value(h.active);
 c.value(waitingKey);c.value(waitingRelease);c.value(waitingRegister);
 if(c.reading && (magic!=SNAPSHOT_MAGIC||version!=SNAPSHOT_VERSION||signature!=romSignature(h)||ramSize!=h.ram.size()))c.valid=false;
}
size_t snapshotSize() {
 if(!cpu||!host)return 0;
 SnapshotCursor c;State& state=cpu->state();uint32_t savedIps=0,savedDebt=0,savedTimerPhase=0;bool waitingKey=false,waitingRelease=false;uint8_t waitingRegister=0;
 snapshotPayload(c,state,*host,savedIps,savedDebt,savedTimerPhase,waitingKey,waitingRelease,waitingRegister);
 return c.position;
}
void options() {
 retro_variable v{"infiniplay_mega_ips",nullptr};
 if(env&&env(RETRO_ENVIRONMENT_GET_VARIABLE,&v)&&v.value) {
  char* end=nullptr;auto parsed=strtoul(v.value,&end,10);
  if(end&&!*end)ips=std::clamp<unsigned long>(parsed,60,500000);
 }
 retro_variable mode{"infiniplay_mega_auto",nullptr};
 automatic=env&&env(RETRO_ENVIRONMENT_GET_VARIABLE,&mode)&&mode.value&&std::strcmp(mode.value,"enabled")==0;
 governor.active=false;governor.sampled=false;governor.waitCondition=false;governor.waitPc=0;governor.conditionPc=0;governor.busyEnd=0;governor.productive=0;governor.sampleCount=0;governor.next=0;
}
void restart() {
 auto saved=host->rom;
 host=std::make_unique<Host>();host->rom=std::move(saved);
 cpu=std::make_unique<Interpreter>(*host);cpu->state().memory=host->ram;
 cpu->loadRom(host->rom);cpu->state().emulationMode=0;host->random=initialSeed();debt=0;timerPhase=0;
 governor.active=false;governor.sampled=false;governor.waitCondition=false;governor.waitPc=0;governor.busyEnd=0;governor.productive=0;governor.sampleCount=0;governor.frames=0;governor.statusPath.clear();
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
 static const retro_variable vars[]={{"infiniplay_mega_ips","Instructions per second; 500000|250000|100000|50000|10000|1000|60"},{"infiniplay_mega_auto","Automatic speed; enabled|disabled"},{"infiniplay_mega_seed","Random seed; auto"},{nullptr,nullptr}};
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
   if(automatic&&governor.busyEnd&&pc==governor.waitPc&&cpu->state().delayTimer>0)break;
   if((opcode&0xff00)==0x0600)host->looping=(opcode&255)==0;
   const bool presented=opcode==0x00e0 && cpu->state().megaChipEnabled;
   cpu->runCpu(1.f);
   observe(pc,uint16_t(opcode));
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
  // Mega presents at 50 Hz, but CHIP-8 delay and sound timers tick at 60 Hz.
  auto& state=cpu->state();timerPhase+=60;
  while(timerPhase>=FPS){timerPhase-=FPS;if(state.delayTimer)--state.delayTimer;if(state.soundTimer)--state.soundTimer;}
  if(automatic&&++governor.frames%120==0)publishRate();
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
RETRO_API size_t retro_serialize_size(){return snapshotSize();}
RETRO_API bool retro_serialize(void* data,size_t size){
 const size_t required=snapshotSize();if(!required||!data||size<required)return false;
 bool waitingKey=false,waitingRelease=false;uint8_t waitingRegister=0;cpu->snapshotWaitState(waitingKey,waitingRelease,waitingRegister);
 SnapshotCursor c{static_cast<uint8_t*>(data),nullptr,size,0,false,true};State& state=cpu->state();uint32_t savedIps=ips,savedDebt=debt,savedTimerPhase=timerPhase;
 snapshotPayload(c,state,*host,savedIps,savedDebt,savedTimerPhase,waitingKey,waitingRelease,waitingRegister);
 return c.valid&&c.position==required;
}
RETRO_API bool retro_unserialize(const void* data,size_t size){
 const size_t required=snapshotSize();if(!required||!data||size!=required)return false;
 SnapshotCursor c{nullptr,static_cast<const uint8_t*>(data),size,0,true,true};State restored{};Host restoredHost;restoredHost.rom=host->rom;
 uint32_t restoredIps=0,restoredDebt=0,restoredTimerPhase=0;bool waitingKey=false,waitingRelease=false;uint8_t waitingRegister=0;
 snapshotPayload(c,restored,restoredHost,restoredIps,restoredDebt,restoredTimerPhase,waitingKey,waitingRelease,waitingRegister);
 if(!c.valid||c.position!=required||restoredIps<60||restoredIps>500000||restoredDebt>=FPS||restoredTimerPhase>=FPS||
    restored.programCounter>=restoredHost.ram.size()||restored.romSize>restoredHost.ram.size()||restored.currentStack>restored.stack.size()||(restored.currentStack&1u)||
    restoredHost.offset>restoredHost.ram.size()||restoredHost.length>restoredHost.ram.size()-restoredHost.offset||
    (restoredHost.active&&restoredHost.length==0)||restored.megaChipSound.dataOffset>restoredHost.ram.size()||
    restored.megaChipSound.sampleLength>restoredHost.ram.size()-restored.megaChipSound.dataOffset)return false;
 host->ram=std::move(restoredHost.ram);host->front=restoredHost.front;host->random=restoredHost.random;host->frequency=restoredHost.frequency;
 host->length=restoredHost.length;host->offset=restoredHost.offset;host->phase=restoredHost.phase;host->looping=restoredHost.looping;host->active=restoredHost.active;
 host->keys=0;host->failed=false;cpu->state()=restored;cpu->state().memory=host->ram;ips=restoredIps;debt=restoredDebt;timerPhase=restoredTimerPhase;
 cpu->restoreWaitState(waitingKey,waitingRelease,waitingRegister);
 governor.active=false;governor.sampled=false;governor.waitCondition=false;governor.waitPc=0;governor.conditionPc=0;governor.busyEnd=0;governor.productive=0;governor.sampleCount=0;governor.next=0;
 return true;
}
RETRO_API unsigned retro_get_region(){return RETRO_REGION_PAL;}
RETRO_API void retro_cheat_reset(){}
RETRO_API void retro_cheat_set(unsigned,bool,const char*){}
RETRO_API void* retro_get_memory_data(unsigned id){return host&&id==RETRO_MEMORY_SYSTEM_RAM?host->ram.data():nullptr;}
RETRO_API size_t retro_get_memory_size(unsigned id){return host&&id==RETRO_MEMORY_SYSTEM_RAM?host->ram.size():0;}
}
