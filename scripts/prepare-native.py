#!/usr/bin/env python3
"""Generate the small documented host patch without modifying pinned library checkouts."""
from pathlib import Path
import re
def write(path,text):
    if not path.is_file() or path.read_text()!=text:
        path.write_text(text)
ROOT=Path(__file__).resolve().parents[1]
out=ROOT/'build/native-source';out.mkdir(parents=True,exist_ok=True)
source=ROOT/'third_party/libretrodroid/libretrodroid/src/main/cpp/video.cpp'
s=source.read_text()
needle='        glDrawArrays(GL_TRIANGLES, 0, 6);'
assert s.count(needle)==1, 'Pinned host draw path changed'
s=s.replace('#include "video.h"','#include "video.h"\n#include "play_screens.h"')
s=s.replace("    isDirty = false;", "    const bool playFreshStereoFrame = isDirty;\n    isDirty = false;", 1)
s=s.replace('    printGLString("Version", GL_VERSION);', '    playStereoActive = false;\n    printGLString("Version", GL_VERSION);', 1)
s=s.replace(needle,'''        if (isLastPass && playStereoDraw(renderer->getTexture(),getTextureWidth(),getTextureHeight(),shader.gvPositionHandle,shader.gvCoordinateHandle,vertices[1]<vertices[3],playFreshStereoFrame)) {
        } else if (isLastPass && playScreenCount==2) {
            playDrawScreens(shader.gvPositionHandle,shader.gvCoordinateHandle,vertices[1]<vertices[3]);
        } else glDrawArrays(GL_TRIANGLES,0,6);''')
write(out/'video.cpp',s)
# Read only the explicit upstream source lists, not every implementation file.
for name,prefix in [('quicknes','.'),('gambatte','libgambatte/src')]:
    root=ROOT/'third_party'/name
    s=(root/'Makefile.common').read_text()
    source_lines=[]
    for match in re.finditer(r'^SOURCES_C(?:XX)?\s*:=\s*\\\n(.*?)(?=\n\s*\n|\Z)',s,re.M|re.S):
        source_lines += re.findall(r'\$\(CORE_DIR\)/[^\s\\]+\.(?:cpp|c)',match.group(1))
    if name=='gambatte':
        source_lines += re.findall(r'\$\(LIBRETRO_COMM_DIR\)/[^\s\\]+\.c',s)
    paths=[]
    for item in source_lines:
        item=item.replace('$(CORE_DIR)',prefix).replace('$(LIBRETRO_COMM_DIR)','libgambatte/libretro-common')
        p=(root/item).resolve();assert p.is_file(), p
        paths.append(str(p))
    write(out/(name+'-sources.cmake'),'set('+name.upper()+'_SOURCES\n'+''.join('  "'+p+'"\n' for p in dict.fromkeys(paths))+')\n')
    assert len(paths)>20, name

# FCEUmm: same explicit base configuration as Makefile.common (no HD/NTSC extras).
root=ROOT/'third_party/fceumm'
s=(root/'Makefile.common').read_text()
base=s[s.index('SOURCES_C +=',s.index('endif',s.index('ifeq ($(HAVE_NTSC)'))):].split('ifeq ($(HAVE_HDPACK)',1)[0]
compat=s.split('ifneq ($(STATIC_LINKING)',1)[1]
paths=list((root/'src/boards').glob('*.c'))+list((root/'src/input').glob('*.c'))
for item in re.findall(r'\$\(CORE_DIR\)/[^\s\\]+\.c',base)+re.findall(r'\$\(LIBRETRO_COMM_DIR\)/[^\s\\]+\.c',compat):
    paths.append(root/item.replace('$(CORE_DIR)','src').replace('$(LIBRETRO_COMM_DIR)','src/drivers/libretro/libretro-common'))
assert all(p.is_file() for p in paths)
# Observe expansion-port OUT1 without replacing controller behavior.
nes_input=root/'src/input.c'
text=nes_input.read_text()
needle4016='static DECLFW(B4016)\n{'
assert needle4016 in text
text=text.replace(needle4016,'static int play_glasses_out1 = 0;\n__attribute__((visibility("default"))) int play_stereo_eye(void) { return play_glasses_out1; }\n'+needle4016+'\n    play_glasses_out1 = (V >> 1) & 1;')
write(out/'stereo-nes-input.c',text)
paths=[out/'stereo-nes-input.c' if p==nes_input else p for p in paths]
write(out/'fceumm-sources.cmake' ,'set(FCEUMM_SOURCES\n'+''.join('  "'+str(p.resolve())+'"\n' for p in paths)+')\n')

import subprocess
subprocess.run(["python3",str(ROOT/"scripts/prepare-extra-cores.py")],check=True)
subprocess.run(["python3",str(ROOT/"scripts/apply-n64-bob.py")],check=True)

source=ROOT/'third_party/libretrodroid/libretrodroid/src/main/cpp/input.cpp'
s=source.read_text().replace('#include "input.h"','#include "input.h"\n#include "play_keyboard.h"\n#include "play_lightgun.h"')
needle='    switch (device) {'
assert s.count(needle)==1
s=s.replace(needle,needle+'\n        case RETRO_DEVICE_KEYBOARD: return id<512 ? playKeyboard[port][id] : 0;')
s=s.replace('    switch (device) {', 'if ((device & RETRO_DEVICE_MASK) == RETRO_DEVICE_LIGHTGUN) {\n        const auto& gun=playLightGuns[port];\n        const bool trigger=gun.pressed || anyPressed(0,RETRO_DEVICE_ID_JOYPAD_A);\n        switch(id) {\n          case RETRO_DEVICE_ID_LIGHTGUN_SCREEN_X: return gun.offscreen ? -32768 : (int16_t)std::lround((gun.x*2-1)*32767);\n          case RETRO_DEVICE_ID_LIGHTGUN_SCREEN_Y: return gun.offscreen ? -32768 : (int16_t)std::lround((gun.y*2-1)*32767);\n          case RETRO_DEVICE_ID_LIGHTGUN_IS_OFFSCREEN: return gun.offscreen;\n          case RETRO_DEVICE_ID_LIGHTGUN_TRIGGER: return trigger;\n          case RETRO_DEVICE_ID_LIGHTGUN_RELOAD: return trigger && gun.offscreen;\n          case RETRO_DEVICE_ID_LIGHTGUN_AUX_A: return anyPressed(0,RETRO_DEVICE_ID_JOYPAD_B);\n          case RETRO_DEVICE_ID_LIGHTGUN_AUX_B: return anyPressed(0,RETRO_DEVICE_ID_JOYPAD_X) || anyPressed(0,RETRO_DEVICE_ID_JOYPAD_Y);\n          case RETRO_DEVICE_ID_LIGHTGUN_START: return anyPressed(0,RETRO_DEVICE_ID_JOYPAD_START);\n          case RETRO_DEVICE_ID_LIGHTGUN_SELECT: return anyPressed(0,RETRO_DEVICE_ID_JOYPAD_SELECT);\n          case RETRO_DEVICE_ID_LIGHTGUN_PAUSE: return anyPressed(0,RETRO_DEVICE_ID_JOYPAD_START);\n                    default: return 0;\n        }\n    }\n    '+'switch (device) {',1)
write(out/'input.cpp',s)

# PCSX consumes a generated version header; keep it out of the pinned checkout.
write(out/'revision.h', '#define REV "InfiniPlay-pinned"\n')

# Capture core messages in bounded app-owned logs, without editing the vendor source.
source=ROOT/'third_party/libretrodroid/libretrodroid/src/main/cpp/environment.cpp'
s=source.read_text()
needle='void Environment::callback_retro_log(enum retro_log_level level, const char *fmt, ...) {'
assert s.count(needle)==1
s='#include "play_diagnostics.h"\n#include "play_private_vfs.h"\n#include <cstdio>\n'+s
# Relocation changes quoted-include lookup: disambiguate the host's VFS class
# from libretro-common's header with the same suffix.
s=s.replace('#include "vfs/vfs.h"','#include "'+str(ROOT/'third_party/libretrodroid/libretrodroid/src/main/cpp/vfs/vfs.h')+'"')
needle='    if (!useVirtualFileSystem) {'
assert s.count(needle)==1
s=s.replace(needle,'''    if (playHasPrivateFiles()) {
        if (vfsInterfaceInfo->required_interface_version > 3) return false;
        vfsInterfaceInfo->required_interface_version = 3;
        static auto fallback = libretrodroid::VFS::getInterface();
        vfsInterfaceInfo->iface = playPrivateVfsInterface(fallback);
        return true;
    }
    if (!useVirtualFileSystem || vfsInterfaceInfo->required_interface_version > libretrodroid::VFS::SUPPORTED_VERSION) {''')
needle='    va_start(argptr, fmt);'
assert s.count(needle)==1
s=s.replace(needle,needle+"\n    va_list copy; va_copy(copy,argptr); char message[2048];\n    vsnprintf(message,sizeof(message),fmt,copy); va_end(copy);\n    playDiagnosticCoreLog((int)level,message);")
needle='bool Environment::callback_set_rumble_state'
before,after=s.split(needle,1)
pos=before.rfind('\n}')
before=before[:pos]+'\n    va_end(argptr);'+before[pos:]
s=before+needle+after
write(out/'environment.cpp',s)
