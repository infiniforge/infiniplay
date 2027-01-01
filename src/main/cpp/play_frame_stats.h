#pragma once
#include <array>
#include <atomic>
#include <cmath>
#include <cstdint>

// Time advanced by completed core intervals, separate from fresh video callbacks.
class PlayFrameStats {
    std::atomic<uint64_t> rendered{0}, duplicates{0}, elapsed{0}, calls{0}, audioElapsed{0}, audioFrames{0};
    std::atomic<double> rate{60}, sampleRate{44100};
    std::atomic<bool> changed{false};
    std::atomic<unsigned> timingEvents{0};
public:
    void reset() {
        rendered=0;duplicates=0;elapsed=0;calls=0;audioElapsed=0;audioFrames=0;rate=60;sampleRate=44100;changed=false;timingEvents=0;
    }
    void setRate(double fps) {
        if (!std::isfinite(fps) || fps<=0 || fps>1000) return;
        if (std::abs(rate.exchange(fps)-fps)>0.000001) changed=true;
    }
    void setSampleRate(double hz) {
        if(std::isfinite(hz) && hz>0 && hz<=384000)sampleRate=hz;
    }
    void audio(uint64_t frames) {
        audioElapsed.fetch_add(static_cast<uint64_t>(std::llround(frames*1e9/sampleRate.load())),std::memory_order_relaxed);
        audioFrames.fetch_add(frames,std::memory_order_relaxed);
    }
    void geometryChanged() { timingEvents.fetch_or(1, std::memory_order_relaxed); }
    void timingProvided() { timingEvents.fetch_or(2, std::memory_order_relaxed); }
    bool takeTimingRefresh() {
        const auto events=timingEvents.exchange(0, std::memory_order_relaxed);
        // Explicit AV timing is authoritative, even if geometry follows it.
        return (events&1) && !(events&2);
    }
    double getRate() const {return rate.load();}
    bool consumeRateChange() {return changed.exchange(false);}
    void completed() {
        elapsed.fetch_add(static_cast<uint64_t>(std::llround(1e9/rate.load())),std::memory_order_relaxed);
        calls.fetch_add(1,std::memory_order_relaxed);
    }
    void video(bool fresh) {
        (fresh?rendered:duplicates).fetch_add(1,std::memory_order_relaxed);
    }
    std::array<int64_t,7> snapshot() const {
        return {static_cast<int64_t>(rendered.load()),static_cast<int64_t>(duplicates.load()),
            static_cast<int64_t>(elapsed.load()),static_cast<int64_t>(calls.load()),
            static_cast<int64_t>(std::llround(rate.load()*1000)),static_cast<int64_t>(audioElapsed.load()),static_cast<int64_t>(audioFrames.load())};
    }
};
extern PlayFrameStats playFrameStats;
