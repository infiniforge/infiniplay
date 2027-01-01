#!/usr/bin/env python3
"""Exercise the packaged Dolphin -> Video -> GameVideo/PixelVideo -> portrait screen path on ART."""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
JAVA = r"""package com.infiniplay;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.Arrays;

public final class DolphinArtSmoke {
    static native void start();
    native void draw();
    public void refreshAspectRatio() {}
    public void sendRumbleEvent(int port, float weak, float strong) {}
    static native boolean sample(int texture, boolean fx);
    static native void stop();
    static Method gameVideo;
    static int callbacks, freshFrames, invalid;

    // Forward every argument unchanged to the packaged callback. Count FX failures
    // so a successful fallback to the native quad cannot satisfy this regression.
    public static int render(int texture, int width, int height, int eye, boolean fresh,
                             boolean bottomLeft) throws Exception {
        callbacks++;
        int result = (Integer) gameVideo.invoke(null, texture, width, height, eye, fresh, bottomLeft);
        if (fresh) freshFrames++;
        if (fresh && freshFrames == 10) {
            if (!sample(texture, false)) invalid++;
            if (result > 0 && !sample(result, true)) invalid++;
        }
        if (result <= 0) invalid++;
        return result;
    }

    public static void main(String[] args) throws Exception {
        System.load(args[0] + "/liblibretrodroid.so");
        System.load(args[0] + "/libprobe.so");
        String core = args[0] + "/libdolphin.so";
        Class<?> pixel = Class.forName("com.infiniplay.PixelVideo");
        Class<?> console = Class.forName("com.infiniplay.core.Console");
        Class<?> shader = Class.forName("com.infiniplay.VideoShaderConfig");
        Object settings = Array.newInstance(shader, 1);
        Array.set(settings, 0, shader.getConstructor().newInstance());
        gameVideo = Class.forName("com.infiniplay.GameVideo").getMethod(
            "render", int.class, int.class, int.class, int.class, boolean.class, boolean.class);
        Class<?> host = Class.forName("com.swordfish.libretrodroid.LibretroDroid");
        Class<?> variable = Class.forName("com.swordfish.libretrodroid.Variable");
        Class<?> shaderType = Class.forName("com.swordfish.libretrodroid.GLRetroShader");
        Class<?> immersive = Class.forName("com.swordfish.libretrodroid.ImmersiveMode");
        Object vars = Array.newInstance(variable,2);
        java.lang.reflect.Constructor<?> option = variable.getConstructor(String.class,String.class,String.class);
        Array.set(vars, 0, option.newInstance("dolphin_renderer","Hardware",""));
        Array.set(vars, 1, option.newInstance("dolphin_libretro_vfs_enabled","enabled",""));
        Object defaultShader = shaderType.getConstructor(int.class, java.util.Map.class)
            .newInstance(0, java.util.Collections.emptyMap());
        start();
        host.getMethod("create",int.class,String.class,String.class,String.class,vars.getClass(),
            shaderType,float.class,boolean.class,boolean.class,boolean.class,boolean.class,
            immersive,String.class).invoke(null,3,core,args[1],args[1],vars,defaultShader,
            60f,false,true,false,false,null,"en");
        host.getMethod("loadGameFromPath",String.class).invoke(null,args[2]);
        host.getMethod("onSurfaceCreated").invoke(null);
        host.getMethod("onSurfaceChanged",int.class,int.class).invoke(null,640,1280);
        host.getMethod("setViewport",float.class,float.class,float.class,float.class)
            .invoke(null,0f,0f,1f,1f);
        host.getMethod("resume").invoke(null);
        try {
            pixel.getMethod("newSurface").invoke(null);
            float[] full = {0, 0, 1, 1};
            pixel.getMethod("configure", int.class, int.class, console, float[][].class,
                            float[][].class, settings.getClass()).invoke(
                null, 640, 1280, console.getField("GAMECUBE").get(null),
                new float[][]{ full }, new float[][]{{0, 0, 1, 480f/1280f}}, settings);
            if (args[3].equals("diagnostics")) {
                NativeScreens.debugLog(args[1] + "/video.log");
                NativeScreens.videoDiagnostics(true);
            }
            NativeScreens.stereo(DolphinArtSmoke.class, core, full);
            new DolphinArtSmoke().draw();
            if (freshFrames < 10 || invalid != 0)
                throw new AssertionError("GameVideo fresh=" + freshFrames + " invalid=" + invalid);
            System.out.println("PASS Dolphin ART screen: callbacks=" + callbacks +
                " fresh=" + freshFrames + " FX failures=" + invalid + " stats=" +
                Arrays.toString(NativeScreens.frameStats()));
        } finally {
            NativeScreens.stereo(null, null, null);
            host.getMethod("pause").invoke(null);
            host.getMethod("destroy").invoke(null);
            stop();
        }
    }
}
"""


def run(work, apk, executable, host, diagnostics):
    with zipfile.ZipFile(apk) as packaged, zipfile.ZipFile(work/"runtime.apk", "w") as runtime:
        for name in packaged.namelist():
            if name.startswith("classes") and name.endswith(".dex"):
                runtime.writestr(name, packaged.read(name))
        for name in ("libc++_shared.so", "liblibretrodroid.so", "libdolphin.so"):
            data = (host.read_bytes() if host and name == "liblibretrodroid.so"
                    else packaged.read("lib/arm64-v8a/" + name))
            (work/name).write_bytes(data)
            (work/name).chmod(0o444)
    (work/"runtime.apk").chmod(0o444)
    shutil.copytree(ROOT/"build/generated/core-assets/cores/dolphin/dolphin-emu", work/"dolphin-emu")
    (work/"DolphinArtSmoke.java").write_text(JAVA)
    subprocess.run(["javac", "-d", str(work), str(ROOT/"src/main/java/com/infiniplay/NativeScreens.java"),
                    str(work/"DolphinArtSmoke.java")], check=True)
    sdk = Path(os.environ.get("ANDROID_HOME", Path.home()/"android-sdk"))
    d8 = sorted((sdk/"build-tools").glob("*/d8"))[-1]
    subprocess.run([str(d8), "--output", str(work), str(work/"com/infiniplay/DolphinArtSmoke.class")],
                   check=True)
    (work/"classes.dex").chmod(0o444)
    subprocess.run(["clang++", "-std=c++17", "-shared", "-fPIC",
                    str(ROOT/"scripts/dolphin-art-probe.cpp"), "-L"+str(work), "-llibretrodroid",
                    "-L/system/lib64", "-lEGL", "-lGLESv3", "-Wl,--allow-shlib-undefined",
                    "-Wl,-z,max-page-size=16384", "-o", str(work/"libprobe.so")], check=True)
    (work/"libprobe.so").chmod(0o444)
    env = os.environ.copy()
    env["CLASSPATH"] = str(work/"runtime.apk") + os.pathsep + str(work/"classes.dex")
    env.pop("LD_PRELOAD", None)
    env.pop("LD_LIBRARY_PATH", None)
    subprocess.run(["/system/bin/app_process64", "-Djava.library.path="+str(work), "/system/bin",
                    "com.infiniplay.DolphinArtSmoke", str(work), str(work), str(executable),
                    "diagnostics" if diagnostics else "quiet"], env=env, check=True, timeout=60)
    if diagnostics:
        lines=(work/"video.log").read_text().splitlines()
        samples=[line for line in lines if "video.present stage=" in line]
        for stage in ("core-texture", "effects-texture", "screen"):
            assert any("stage="+stage+" " in line for line in samples), stage+" logging missing"
        assert 3<=len(samples)<=15, "Unbounded framebuffer sampling: "+str(len(samples))
        assert not any("video.gl stage=" in line for line in lines), "Presentation diagnostics introduced GLES errors"
        print("PASS bounded source/effects/screen diagnostics:",len(samples),"sample messages")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("dol", type=Path, help="original GameCube vi-framebuffer-smoke.dol")
    parser.add_argument("--apk", type=Path, default=ROOT/"build/outputs/apk/debug/InfiniPlay-debug.apk")
    parser.add_argument("--host", type=Path, help="substitute a staged liblibretrodroid.so for comparison")
    parser.add_argument("--diagnostics", action="store_true", help="verify bounded native stage logging")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(prefix="dolphin-art-", dir=ROOT/"build") as temp:
        run(Path(temp), args.apk, args.dol.resolve(strict=True), args.host, args.diagnostics)
