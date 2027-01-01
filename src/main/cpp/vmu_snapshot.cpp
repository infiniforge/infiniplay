#include <algorithm>
#include <cstdint>
#include <cstring>
#include <limits>
#include <type_traits>
#include <vector>
#include "vmu.h"

namespace {
constexpr uint32_t kMagic = 0x31534d56; // VMS1
constexpr uint32_t kVersion = 1;

struct SnapshotHeader { uint32_t magic; uint32_t version; uint32_t queueCount; };
struct MachineState {
    int ccount; long cycle_count; long time_reg; long frame_skip; double CPS;
    byte prescaler; int pcount; int oldPRR; int OSC; int OCR_old;
    bool threadReady; bool inSleepState; bool BIOSExists; bool enableSound; bool useT1ELD;
    int cycles_left;
};
struct CpuState {
    int state; int EXTOld; int EXTNew; bool P3_taken;
    size_t PC; double frequency; int interruptLevel; int currentInterrupt;
    bool interruptsMasked; int instructionCount; bool IsHLE;
};
struct RamState { byte T1LC_Temp, T1HC_Temp, T1RL_data, T1RH_data; };
struct Timer0State { int TRLStarted, TRHStarted; double TRL_data, TRH_data; };
struct Timer1State { int TRLStarted, TRHStarted; };
struct BaseTimerState { double BTR; };
struct InterruptState {
    byte Reset, INT0, INT1, INT2, INT3, T0HOV, T1HLOV, SIO0, SIO1, RFB, P3_data;
    bool P3_Taken;
};
struct AudioState { int T1LR_reg, T1LC_reg; bool IsEnabled; int T1LR_old; double frequency; };
static_assert(std::is_trivially_copyable_v<MachineState> && std::is_trivially_copyable_v<CpuState>);

class Writer {
public:
    Writer(void* data, size_t size) : bytes(static_cast<uint8_t*>(data)), size(size) {}
    template<class T> bool put(const T& value) { return raw(&value, sizeof(value)); }
    bool raw(const void* data, size_t count) {
        if (count > size - offset) return false;
        std::memcpy(bytes + offset, data, count); offset += count; return true;
    }
    size_t offset = 0;
private: uint8_t* bytes; size_t size;
};
class Reader {
public:
    Reader(const void* data, size_t size) : bytes(static_cast<const uint8_t*>(data)), size(size) {}
    template<class T> bool get(T& value) { return raw(&value, sizeof(value)); }
    bool raw(void* data, size_t count) {
        if (count > size - offset) return false;
        std::memcpy(data, bytes + offset, count); offset += count; return true;
    }
    size_t offset = 0;
private: const uint8_t* bytes; size_t size;
};
constexpr size_t kMemorySize = 1024 + 512 + 3 * 0x7c + 0x19000 + 0x1a00 + 2 * 0x200 + 0x20000 + SCREEN_WIDTH * SCREEN_HEIGHT * sizeof(uint16_t);
constexpr size_t kFixedSize = sizeof(SnapshotHeader) + sizeof(MachineState) + sizeof(CpuState) + sizeof(RamState)
    + sizeof(Timer0State) + sizeof(Timer1State) + sizeof(BaseTimerState) + sizeof(InterruptState) + sizeof(AudioState) + kMemorySize;
}

size_t VMU::snapshotSize() const {
    if (!cpu || cpu->interruptQueue.size() > 4096) return 0;
    return kFixedSize + cpu->interruptQueue.size() * sizeof(int);
}

bool VMU::serializeState(void* output, size_t size) const {
    const size_t expected = snapshotSize();
    if (!output || expected == 0 || size != expected) return false;
    Writer out(output, size);
    SnapshotHeader header{kMagic, kVersion, static_cast<uint32_t>(cpu->interruptQueue.size())};
    MachineState machine{ccount, cycle_count, time_reg, frame_skip, CPS, prescaler, pcount, oldPRR, OSC, OCR_old,
        threadReady, inSleepState, BIOSExists, enableSound, useT1ELD, cycles_left};
    CpuState cpuState{cpu->state, cpu->EXTOld, cpu->EXTNew, cpu->P3_taken, cpu->PC, cpu->frequency,
        cpu->interruptLevel, cpu->currentInterrupt, cpu->interruptsMasked, cpu->instructionCount, cpu->IsHLE};
    RamState ramState{ram->T1LC_Temp, ram->T1HC_Temp, ram->T1RL_data, ram->T1RH_data};
    Timer0State t0State{t0->TRLStarted, t0->TRHStarted, t0->TRL_data, t0->TRH_data};
    Timer1State t1State{t1->TRLStarted, t1->TRHStarted};
    BaseTimerState baseState{baseTimer->BTR};
    InterruptState interruptState{intHandler->Reset, intHandler->INT0, intHandler->INT1, intHandler->INT2, intHandler->INT3,
        intHandler->T0HOV, intHandler->T1HLOV, intHandler->SIO0, intHandler->SIO1, intHandler->RFB, intHandler->P3_data,
        intHandler->P3_Taken};
    AudioState audioState{audio->T1LR_reg, audio->T1LC_reg, audio->IsEnabled, audio->T1LR_old, audio->frequency};
    if (!out.put(header) || !out.put(machine) || !out.put(cpuState) || !out.put(ramState)
        || !out.put(t0State) || !out.put(t1State) || !out.put(baseState) || !out.put(interruptState) || !out.put(audioState)) return false;
    if (!out.raw(ram->data, 1024) || !out.raw(ram->wram, 512) || !out.raw(ram->xram0, 0x7c)
        || !out.raw(ram->xram1, 0x7c) || !out.raw(ram->xram2, 0x7c)
        || !out.raw(flash->userData, 0x19000) || !out.raw(flash->directory, 0x1a00)
        || !out.raw(flash->FAT, 0x200) || !out.raw(flash->rootBlock, 0x200) || !out.raw(flash->data, 0x20000)) return false;
    if (!cpu->interruptQueue.empty() && !out.raw(cpu->interruptQueue.data(), cpu->interruptQueue.size() * sizeof(int))) return false;
    return out.raw(frameBuffer, SCREEN_WIDTH * SCREEN_HEIGHT * sizeof(uint16_t)) && out.offset == size;
}

bool VMU::unserializeState(const void* input, size_t size) {
    if (!input || size < kFixedSize || !ram || !cpu || !flash || !frameBuffer) return false;
    Reader in(input, size);
    SnapshotHeader header{};
    MachineState machine{}; CpuState cpuState{}; RamState ramState{}; Timer0State t0State{};
    Timer1State t1State{}; BaseTimerState baseState{}; InterruptState interruptState{}; AudioState audioState{};
    if (!in.get(header) || header.magic != kMagic || header.version != kVersion || header.queueCount > 4096
        || size != kFixedSize + static_cast<size_t>(header.queueCount) * sizeof(int)
        || !in.get(machine) || !in.get(cpuState) || !in.get(ramState) || !in.get(t0State) || !in.get(t1State)
        || !in.get(baseState) || !in.get(interruptState) || !in.get(audioState)) return false;
    std::vector<int> queue(header.queueCount);
    if (!in.raw(ram->data, 1024) || !in.raw(ram->wram, 512) || !in.raw(ram->xram0, 0x7c)
        || !in.raw(ram->xram1, 0x7c) || !in.raw(ram->xram2, 0x7c)
        || !in.raw(flash->userData, 0x19000) || !in.raw(flash->directory, 0x1a00)
        || !in.raw(flash->FAT, 0x200) || !in.raw(flash->rootBlock, 0x200) || !in.raw(flash->data, 0x20000)
        || (!queue.empty() && !in.raw(queue.data(), queue.size() * sizeof(int)))
        || !in.raw(frameBuffer, SCREEN_WIDTH * SCREEN_HEIGHT * sizeof(uint16_t)) || in.offset != size) return false;
    ccount=machine.ccount; cycle_count=machine.cycle_count; time_reg=machine.time_reg; frame_skip=machine.frame_skip; CPS=machine.CPS;
    prescaler=machine.prescaler; pcount=machine.pcount; oldPRR=machine.oldPRR; OSC=machine.OSC; OCR_old=machine.OCR_old;
    threadReady=machine.threadReady; inSleepState=machine.inSleepState; BIOSExists=machine.BIOSExists;
    enableSound=machine.enableSound; useT1ELD=machine.useT1ELD; cycles_left=machine.cycles_left;
    cpu->state=cpuState.state; cpu->EXTOld=cpuState.EXTOld; cpu->EXTNew=cpuState.EXTNew; cpu->P3_taken=cpuState.P3_taken;
    cpu->PC=cpuState.PC; cpu->frequency=cpuState.frequency; cpu->interruptLevel=cpuState.interruptLevel;
    cpu->currentInterrupt=cpuState.currentInterrupt; cpu->interruptsMasked=cpuState.interruptsMasked;
    cpu->instructionCount=cpuState.instructionCount; cpu->IsHLE=cpuState.IsHLE; cpu->interruptQueue.swap(queue);
    ram->T1LC_Temp=ramState.T1LC_Temp; ram->T1HC_Temp=ramState.T1HC_Temp; ram->T1RL_data=ramState.T1RL_data; ram->T1RH_data=ramState.T1RH_data;
    t0->TRLStarted=t0State.TRLStarted; t0->TRHStarted=t0State.TRHStarted; t0->TRL_data=t0State.TRL_data; t0->TRH_data=t0State.TRH_data;
    t1->TRLStarted=t1State.TRLStarted; t1->TRHStarted=t1State.TRHStarted; baseTimer->BTR=baseState.BTR;
    intHandler->Reset=interruptState.Reset; intHandler->INT0=interruptState.INT0; intHandler->INT1=interruptState.INT1;
    intHandler->INT2=interruptState.INT2; intHandler->INT3=interruptState.INT3; intHandler->T0HOV=interruptState.T0HOV;
    intHandler->T1HLOV=interruptState.T1HLOV; intHandler->SIO0=interruptState.SIO0; intHandler->SIO1=interruptState.SIO1;
    intHandler->RFB=interruptState.RFB; intHandler->P3_data=interruptState.P3_data; intHandler->P3_Taken=interruptState.P3_Taken;
    audio->T1LR_reg=audioState.T1LR_reg; audio->T1LC_reg=audioState.T1LC_reg; audio->IsEnabled=audioState.IsEnabled;
    audio->T1LR_old=audioState.T1LR_old; audio->frequency=audioState.frequency;
    return true;
}
