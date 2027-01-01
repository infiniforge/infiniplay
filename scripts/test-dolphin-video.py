#!/usr/bin/env python3
"""Run the original grayscale VI diagnostic through Dolphin and the compiled Video presenter."""
import argparse
import ctypes as C
from importlib import util
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
spec = util.spec_from_file_location("modern", ROOT / "scripts/test-modern-cores.py")
modern = util.module_from_spec(spec)
spec.loader.exec_module(modern)
N, E = modern.N, modern.E


def presenter(root):
    includes = ROOT / "third_party/libretrodroid/libretrodroid/src/main/cpp"
    library = root / "libhost_probe.so"
    subprocess.run(["clang++", "-std=c++17", "-shared", "-fPIC", "-I" + str(includes),
                    "-I" + str(includes / "libretro/libretro-common/include"),
                    str(ROOT / "scripts/dreamcast-video-host-probe.cpp"),
                    "-L" + str(N.LIBS), "-llibretrodroid", "-lGLESv3",
                    "-Wl,--allow-shlib-undefined", "-o", str(library)], check=True)
    C.CDLL(str(N.LIBS / "libc++_shared.so"), mode=C.RTLD_GLOBAL)
    C.CDLL("/system/lib64/libOpenSLES.so", mode=C.RTLD_GLOBAL)
    C.CDLL(str(N.LIBS / "liblibretrodroid.so"), mode=C.RTLD_GLOBAL)
    host = C.CDLL(str(library))
    host.createVideo.restype = None
    host.framebuffer.restype = C.c_size_t
    host.present.argtypes = [C.c_void_p, C.c_uint, C.c_uint, C.c_size_t]
    host.present.restype = None
    return host


def run(root, dol):
    host = presenter(root)
    shutil.copytree(ROOT / "build/generated/core-assets/cores/dolphin/dolphin-emu",
                    root / "dolphin-emu")
    hw = E.Hardware()
    gl = C.CDLL("/system/lib64/libGLESv3.so")
    gl.glReadPixels.argtypes = [C.c_int] * 4 + [C.c_uint, C.c_uint, C.c_void_p]
    errors, frames = [], []
    sampler = C.c_uint()
    gl.glGenSamplers(1, C.byref(sampler))
    gl.glSamplerParameteri(sampler.value, 0x2801, 0x2700)  # GL_NEAREST_MIPMAP_NEAREST

    def integer(key):
        value = C.c_int()
        gl.glGetIntegerv(key, C.byref(value))
        return value.value

    def check_gl(stage):
        error = gl.glGetError()
        if error:
            errors.append((stage, len(frames), hex(error)))

    host.createVideo()
    check_gl("create")
    hw.framebuffer = E.FRAMEBUFFER(host.framebuffer)
    core = N.Core("dolphin", root,
                  {"dolphin_renderer": "Hardware", "dolphin_libretro_vfs_enabled": "disabled"}, hw)

    @N.VIDEO
    def present(frame, width, height, pitch):
        check_gl("before present")
        # Simulate a hardware core leaving a mipmap sampler, culling and a
        # disabled color mask. None may affect presentation or be lost on return.
        read, draw = integer(0x8CAA), integer(0x8CA6)
        active = integer(0x84E0)
        gl.glActiveTexture(0x84C0)
        previous = integer(0x8919)
        cull = gl.glIsEnabled(0x0B44)
        mask = (C.c_ubyte * 4)()
        gl.glGetBooleanv(0x0C23, mask)
        gl.glBindSampler(0, sampler.value)
        gl.glEnable(0x0B44)
        gl.glColorMask(0, 0, 0, 0)
        host.present(frame, width, height, pitch)
        restored = (C.c_ubyte * 4)()
        gl.glGetBooleanv(0x0C23, restored)
        if (read != integer(0x8CAA) or draw != integer(0x8CA6) or
                integer(0x8919) != sampler.value or not gl.glIsEnabled(0x0B44) or any(restored)):
            errors.append(("core state lost", len(frames)))
        gl.glBindSampler(0, previous)
        if not cull:
            gl.glDisable(0x0B44)
        gl.glColorMask(*mask)
        gl.glActiveTexture(active)
        check_gl("after present")
        if not frame:
            return
        gl.glBindFramebuffer(0x8CA8, 0)  # Read the actual screen, then restore the core FBO.
        row = (C.c_ubyte * (640 * 4))()
        gl.glReadPixels(0, 360, 640, 1, 0x1908, 0x1401, row)
        gl.glBindFramebuffer(0x8CA8, read)
        check_gl("readback")
        frames.append([tuple(row[x:x+3]) for x in range(40*4, 640*4, 80*4)])

    core.lib.retro_set_video_refresh(present)
    loaded = False
    try:
        loaded = core.load(dol)
        N.check(loaded, f"Dolphin rejected {dol}")
        hw.reset()
        check_gl("reset")
        N.check(host.framebuffer(), "Dolphin did not receive an offscreen framebuffer")
        for _ in range(60):
            core.lib.retro_run()
            check_gl("after run")
        N.check(not core.shutdown and frames, "Dolphin did not deliver fresh frames")
        N.check(not errors, f"GLES errors: {errors[:8]}, final bars: {frames[-1]}")
        N.check(all(abs(channel - 36*i) <= 4
                    for i, rgb in enumerate(frames[-1]) for channel in rgb),
                f"expected eight VI grayscale bars on the host screen, saw {frames[-1]}")
        print(f"PASS Dolphin host presentation: {len(frames)} fresh frames in 60 runs, "
              f"screen bars {frames[-1]}, no GLES errors", flush=True)
    finally:
        if loaded:
            hw.close()
        core.close(loaded)
        gl.glDeleteSamplers(1, C.byref(sampler))
        hw.release()


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("dol", type=Path, help="original GameCube vi-framebuffer-smoke.dol")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(prefix="dolphin-video-", dir=ROOT / "build") as temp:
        run(Path(temp), args.dol)
