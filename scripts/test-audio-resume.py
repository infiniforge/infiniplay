#!/usr/bin/env python3
"""Exercise the generated host's resume path with revoked/failed output streams."""
from pathlib import Path
import os
import subprocess

root = Path(__file__).resolve().parents[1]
source = (root / 'build/native-source/audio.cpp').read_text()
start = source.index('void Audio::start() {')
body = source[start:source.index('void Audio::stop()', start)]
out = root / 'build/audio-resume'
out.mkdir(parents=True, exist_ok=True)
probe = out / 'resume.cpp'
probe.write_text(r'''
#include <cassert>
#include <memory>
#define LOGI(...) ((void)0)
namespace oboe { enum class Result { OK, ErrorDisconnected }; }
struct Stream {
    oboe::Result result = oboe::Result::OK;
    int starts = 0, closes = 0;
    oboe::Result requestStart() { ++starts; return result; }
    void close() { ++closes; }
};
struct Audio {
    bool startRequested = false, openSucceeds = true;
    int opens = 0;
    double framesToSubmit = .75, errorIntegral = .5;
    std::shared_ptr<Stream> stream;
    oboe::Result newResult = oboe::Result::OK;
    bool initializeStream() {
        ++opens;
        if (!openSucceeds) return false;
        stream = std::make_shared<Stream>(); stream->result = newResult;
        return true;
    }
    void start();
};
''' + body + r'''
int main() {
    Audio healthy; healthy.stream = std::make_shared<Stream>();
    healthy.start(); assert(healthy.startRequested && healthy.opens == 0 && healthy.stream->starts == 1);
    Audio revoked; auto old = std::make_shared<Stream>();
    old->result = oboe::Result::ErrorDisconnected; revoked.stream = old;
    revoked.start();
    assert(old->closes == 1 && revoked.stream != old && revoked.opens == 1 && revoked.stream->starts == 1);
    assert(revoked.framesToSubmit == 0 && revoked.errorIntegral == 0);
    revoked.start(); assert(revoked.opens == 1 && revoked.stream->starts == 2);
    Audio absent; absent.start(); assert(absent.opens == 1 && absent.stream->starts == 1);
    Audio failed; failed.openSucceeds = false; failed.start(); assert(failed.opens == 1 && !failed.stream);
    failed.openSucceeds = true; failed.start(); assert(failed.opens == 2 && failed.stream->starts == 1);
    Audio stillDisconnected; stillDisconnected.newResult = oboe::Result::ErrorDisconnected;
    stillDisconnected.start(); assert(stillDisconnected.opens == 1 && stillDisconnected.stream->starts == 1);
}
''')
subprocess.run([os.environ.get('CXX', 'clang++'), '-std=c++17', str(probe), '-o', str(out / 'resume')], check=True)
subprocess.run([str(out / 'resume')], check=True)
print('PASS generated audio resume: healthy, revoked, absent, failed open, bounded retry and repeated resume')
