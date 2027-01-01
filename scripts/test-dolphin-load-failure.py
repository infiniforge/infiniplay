#!/usr/bin/env python3
"""Exercise rejected Dolphin loads followed by a valid GameCube boot in one process."""
import argparse
import ctypes as C
from importlib import util
from pathlib import Path
import shutil
import struct
import tempfile

ROOT = Path(__file__).resolve().parents[1]
spec = util.spec_from_file_location("modern", ROOT / "scripts/test-modern-cores.py")
modern = util.module_from_spec(spec)
spec.loader.exec_module(modern)
N, E = modern.N, modern.E


def run(root, diagnostic):
    C.CDLL(str(N.LIBS / "libc++_shared.so"), mode=C.RTLD_GLOBAL)
    C.CDLL("/system/lib64/libOpenSLES.so", mode=C.RTLD_GLOBAL)
    shutil.copytree(ROOT / "build/generated/core-assets/cores/dolphin/dolphin-emu",
                    root / "dolphin-emu")
    # A one-instruction, self-branching GameCube DOL and its truncated counterpart.
    data = bytearray(0x120)
    for offset, value in [(0, 0x100), (0x48, 0x80003100), (0x90, 0x20),
                          (0xe0, 0x80003100), (0x100, 0x48000000)]:
        struct.pack_into(">I", data, offset, value)
    valid, short, empty = root / "loop.dol", root / "short.dol", root / "empty.m3u"
    valid.write_bytes(data)
    struct.pack_into(">I", data, 0x90, 0x14)
    short.write_bytes(data[:0x114])
    empty.write_text("#EXTM3U\n")
    hardware = E.Hardware()
    options = {"dolphin_renderer": "Hardware", "dolphin_libretro_vfs_enabled": "disabled"}
    # Dolphin registers the extended disk-control interface. Its first seven
    # callbacks are identical to the basic one exposed by the native test rig.
    env_type = N.ENV

    def disk_environment(callback):
        def handle(command, pointer):
            return callback(13 if command == 58 else command, pointer)
        return env_type(handle)

    N.ENV = disk_environment
    try:
        for path, allow_hw in [(valid, False), (empty, True), (short, True), (short, True)]:
            hardware.render = None
            core = N.Core("dolphin", root, options, hardware if allow_hw else None)
            N.check(not core.load(path), f"unexpected successful load: {path}")
            N.check(bool(hardware.render) == allow_hw, "unexpected renderer negotiation")
            N.check(core.disk and core.disk.count() == 0, "failed load left a disc attached")
            core.close(loaded=False)  # Libretro never unloads a rejected game.
            print("PASS rejected", path.name, "hardware granted:", allow_hw, flush=True)

        hardware.render = None
        core = N.Core("dolphin", root, options, hardware)
        pixels = []
        if diagnostic:
            gl = C.CDLL("/system/lib64/libGLESv3.so")
            gl.glReadPixels.argtypes = [C.c_int] * 4 + [C.c_uint, C.c_uint, C.c_void_p]

            @N.VIDEO
            def capture(frame, width, height, pitch):
                if not frame:
                    return
                row = (C.c_ubyte * (640 * 4))()
                # GLES starts at the bottom. The upper quarter crosses all
                # eight grayscale bars, clear of the marker and checkerboard.
                gl.glReadPixels(0, 360, 640, 1, 0x1908, 0x1401, row)
                pixels.append([tuple(row[x:x+3]) for x in range(40*4, 640*4, 80*4)])

            core.lib.retro_set_video_refresh(capture)
        N.check(core.load(diagnostic or valid), "Dolphin did not recover after failed loads")
        hardware.reset()
        try:
            for _ in range(60 if diagnostic else 10):
                core.lib.retro_run()
            N.check(not core.shutdown, "Dolphin requested shutdown")
            if diagnostic:
                N.check(pixels, "Dolphin returned no fresh video frames")
                N.check(all(abs(channel - 36*i) <= 4
                            for i, rgb in enumerate(pixels[-1]) for channel in rgb),
                        f"expected eight VI grayscale bars, saw {pixels[-1]}")
                print(f"PASS VI readback: {len(pixels)} fresh frames, eight grayscale bars")
        finally:
            hardware.close()
            core.close()
        print("PASS Dolphin recovered, booted a valid DOL and unloaded normally")
    finally:
        N.ENV = env_type
        hardware.release()


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--vi-dol", type=Path, help="optional original 640x480 VI color-bar diagnostic")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(prefix="dolphin-reject-", dir=ROOT / "build") as temp:
        run(Path(temp), args.vi_dol)
