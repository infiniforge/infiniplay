#!/usr/bin/env python3
"""Native counter regression: video draws, emulation time, speed and rate changes."""
from pathlib import Path
import subprocess
root=Path(__file__).resolve().parents[1]
out=root/'build/frame-stats-test';out.mkdir(exist_ok=True)
source=out/'probe.cpp'
source.write_text(r'''#include "play_frame_stats.h"
#include <cassert>
#include <limits>
#include <iostream>
int main() {
 PlayFrameStats stats;
 for(int i=0;i<600;i++){stats.completed();stats.video(i%2==0);}
 auto s=stats.snapshot();
 assert(s[0]==300 && s[1]==300 && s[3]==600);
 assert(std::abs(s[2]-10000000000LL)<1000); // 30 video FPS can still mean 100% speed.
 stats.reset();
 for(int i=0;i<300;i++)stats.completed();
 stats.setRate(50);assert(stats.consumeRateChange());assert(!stats.consumeRateChange());
 for(int i=0;i<250;i++)stats.completed();
 s=stats.snapshot();assert(std::abs(s[2]-10000000000LL)<1000 && s[4]==50000);
 stats.setRate(0);stats.setRate(std::numeric_limits<double>::quiet_NaN());
 assert(stats.getRate()==50);
 stats.reset();for(int i=0;i<120;i++)stats.completed();
 assert(std::abs(stats.snapshot()[2]-2000000000LL)<1000); // Two emulated seconds in a wall second = 200%.
 stats.reset();stats.audio(44100);stats.setSampleRate(22050);stats.audio(22050);
 s=stats.snapshot();assert(s[5]==2000000000LL && s[6]==66150);
 stats.completed();stats.video(false);assert(stats.snapshot()[5]==s[5]); // No guest audio progress during a stalled interval.
 stats.reset();s=stats.snapshot();assert(s[5]==0 && s[6]==0);assert(s[0]==0 && s[1]==0 && s[2]==0 && s[3]==0 && s[4]==60000);
 std::cout << "PASS frame counters: fresh/duplicate frames, normal and fast emulation time, runtime rates, invalid timing and reset\n";
}
''')
subprocess.run(['clang++','-std=c++17','-I'+str(root/'src/main/cpp'),str(source),'-o',str(out/'probe')],check=True)
subprocess.run([str(out/'probe')],check=True)
