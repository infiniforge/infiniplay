#!/usr/bin/env python3
"""Evaluate pinned upstream build manifests, then generate out-of-tree CMake sources/flags."""
from pathlib import Path
import subprocess,shlex,re
from importlib import util
def write(path,text):
    if not path.is_file() or path.read_text()!=text:
        path.write_text(text)
ROOT=Path(__file__).resolve().parents[1];OUT=ROOT/'build/native-source';OUT.mkdir(parents=True,exist_ok=True)
view_spec=util.spec_from_file_location("source_view",Path(__file__).with_name("source-view.py"))
view_module=util.module_from_spec(view_spec);view_spec.loader.exec_module(view_module)
CORES={'vemulator':'Makefile','vecx':'Makefile.libretro','jaguar':'Makefile','opera':'Makefile','saturn':'Makefile','jaxe':'Makefile.libretro','genesis':'Makefile.libretro','picodrive':'Makefile.libretro','pce':'Makefile','handy':'Makefile','stella':'Makefile','atari800':'Makefile','prosystem':'Makefile','snes9x':'Makefile.libretro','vb':'Makefile','geolith':'libretro/Makefile','ngp':'Makefile','wswan':'Makefile','pcsx':'Makefile.libretro','desmume':'desmume/src/frontend/libretro/Makefile.libretro','mupen64plus':'Makefile'}
cmake=[]
for name,makefile in CORES.items():
 root=ROOT/'third_party'/name
 if name=='snes9x':root=view_module.source_view(root,OUT/'snes9x-complete')
 makepath=root/makefile;root=makepath.parent;makefile=makepath.name
 capture=OUT/(name+'.variables')
 probe=OUT/(name+'.mk')
 probe.write_text('''.PHONY: play-manifest
play-manifest:
\t$(file >CAPTURE,sources=$(SOURCES_C) $(SOURCES_CXX) $(SOURCES) $(OBJS) $(SOURCES_ASM) $(SOURCES_LIBCHDR))
\t$(file >>CAPTURE,flags=$(CFLAGS) $(CXXFLAGS) $(INCFLAGS) $(INCDIRS) $(LIBRETRO_CFLAGS) $(CPPFLAGS) $(FLAGS) $(INCLUDES) $(LIBCHDR_CFLAGS))
\t@:
'''.replace('CAPTURE',str(capture)))
 args=['make','--no-print-directory','-s','-f',makefile,'-f',str(probe),'play-manifest','platform=unix','ARCH=arm64','CC=clang','CXX=clang++','NO_ARM_ASM=1','use_sh2drc=0','use_svpdrc=0','PLATFORM_TREMOR=1','PLATFORM_ZLIB=1']
 if name=='vecx':args += ['HAS_GPU=0']
 if name=='pcsx':args += ['DYNAREC=ari64','BUILTIN_GPU=neon','HAVE_PHYSICAL_CDROM=0','USE_ASYNC_CDROM=0','USE_ASYNC_GPU=0','USE_ASYNC_SPU=0','NDRC_THREAD=0']
 if name=='desmume':args += ['DESMUME_OPENGL=0','DESMUME_OPENGL_CORE=0','DESMUME_JIT=0','DESMUME_JIT_ARM=0','HAVE_LIBFAT=1']
 if name=='mupen64plus':args += ['FORCE_GLES3=1','WITH_DYNAREC=aarch64','HAVE_PARALLEL_RDP=0','HAVE_PARALLEL_RSP=0','HAVE_THR_AL=0']
 result=subprocess.run(args,cwd=root,text=True,stdout=subprocess.PIPE,stderr=subprocess.PIPE)
 if result.returncode:raise RuntimeError(name+': '+result.stderr)
 data=dict(line.split('=',1)for line in capture.read_text().splitlines())
 sources=[]
 for item in shlex.split(data['sources']):
    p=root/item
    if p.suffix=='.o':
        candidates=[p.with_suffix(ext) for ext in ('.c','.cpp','.cxx','.S','.s')];p=next((x for x in candidates if x.is_file()),p)
    if p.suffix not in ('.c','.cpp','.cxx','.S','.s'):continue
    assert p.is_file(), (name,p)
    sources.append(p.resolve())
 assert len(sources)>=2,(name,sources)
 flags=[]
 tokens=shlex.split(data['flags']);i=0
 while i<len(tokens):
    token=tokens[i];i+=1
    if token=='-I':token+=tokens[i];i+=1
    if token.startswith('-I'):token='-I'+str((root/token[2:]).resolve())
    elif not(token.startswith('-D')or token in ('-fno-strict-aliasing','-fwrapv','-fno-common','-fsigned-char','-funsigned-char','-fno-strict-overflow')):continue
    if 'GIT_VERSION' in token:continue
    if name=='desmume' and token=='-DHAVE_OPENGL':continue
    flags.append(token)
 if name=='picodrive':
    # The generated SC-3000 adapter lives outside PicoDrive’s libretro source
    # directory, so preserve that directory as an include root for its headers.
    flags.append('-I'+str((root / 'platform/libretro').resolve()))
 if name=='snes9x':
    patched=[]
    for source in sources:
        if source.name=='libretro.c' and source.parent.name=='libretro':
            text=source.read_text()
            for state,device in [('retro_scope_state','RETRO_DEVICE_LIGHTGUN_SUPER_SCOPE'),('retro_justifier_state[0]','RETRO_DEVICE_LIGHTGUN_JUSTIFIER')]:
                for axis,size in [(0,256),(1,224)]:
                    letter='X' if axis==0 else 'Y'
                    old=f'input_vars.{state}[{axis}] += input_cb(port, {device}, 0, RETRO_DEVICE_ID_LIGHTGUN_{letter});'
                    assert old in text,old
                    extent='255' if axis==0 else '(PPU.ScreenHeight - 1)'
                    new=f'input_vars.{state}[{axis}] = input_cb(port, {device}, 0, RETRO_DEVICE_ID_LIGHTGUN_IS_OFFSCREEN) ? -1 : ((int32_t)input_cb(port, {device}, 0, RETRO_DEVICE_ID_LIGHTGUN_SCREEN_{letter}) + 32767) * {extent} / 65534;'
                    text=text.replace(old,new)
            text=text.replace('MAKE_BUTTON(2, RETRO_DEVICE_ID_JOYPAD_START), \"Justifier1 Start\"', 'MAKE_BUTTON(2, RETRO_DEVICE_ID_LIGHTGUN_START), \"Justifier1 Start\"')
            for kind in ('CTL_SUPERSCOPE','CTL_JUSTIFIER'):
                # This older frontend does not clear its joypad fast-path flag when switching devices.
                import re
                text=re.sub(r'(S9xSetController\(port, '+kind+r', [^;]+;)',r'\1\n            Settings.NormalControls = 0;',text)
            text=text.replace('retro_devices[port] = RETRO_DEVICE_LIGHTGUN_JUSTIFIER;',
                'retro_devices[port] = RETRO_DEVICE_LIGHTGUN_JUSTIFIER;\n            S9xMapPointer(BTN_POINTER, S9xGetCommandT("Pointer Justifier1"));')
            text+='\n#include "'+str(ROOT/'src/main/cpp/play_snes_guns.h')+'"\n'
            text+='\n__attribute__((visibility("default"))) int play_detect_lightgun(void) { int device=playSnesGun(Memory.ROMCRC32, Memory.ROMName, Settings.CurrentROMisSuperScopeCompatible); return device ? (1 << 16) | device : 0; }\n'
            generated=OUT/'lightgun-snes-libretro.c';write(generated,text);patched.append(generated.resolve())
        else:patched.append(source)
    sources=patched
 if name=='picodrive':
    patched=[]
    for source in sources:
        if source.name=='libretro.c' and source.parent.name=='libretro':
            text=source.read_text()
            keyboard=r"""
static unsigned picodrive_sc3000_key(unsigned id) {
    switch (id) {
        case RETROK_1: return PEVB_KBD_1;
        case RETROK_2: return PEVB_KBD_2;
        case RETROK_3: return PEVB_KBD_3;
        case RETROK_4: return PEVB_KBD_4;
        case RETROK_5: return PEVB_KBD_5;
        case RETROK_6: return PEVB_KBD_6;
        case RETROK_7: return PEVB_KBD_7;
        case RETROK_8: return PEVB_KBD_8;
        case RETROK_9: return PEVB_KBD_9;
        case RETROK_0: return PEVB_KBD_0;
        case RETROK_MINUS: return PEVB_KBD_MINUS;
        case RETROK_EQUALS: return PEVB_KBD_CARET;
        case RETROK_BACKQUOTE: return PEVB_KBD_YEN;
        case RETROK_q: return PEVB_KBD_q;
        case RETROK_w: return PEVB_KBD_w;
        case RETROK_e: return PEVB_KBD_e;
        case RETROK_r: return PEVB_KBD_r;
        case RETROK_t: return PEVB_KBD_t;
        case RETROK_y: return PEVB_KBD_y;
        case RETROK_u: return PEVB_KBD_u;
        case RETROK_i: return PEVB_KBD_i;
        case RETROK_o: return PEVB_KBD_o;
        case RETROK_p: return PEVB_KBD_p;
        case RETROK_BACKSLASH: return PEVB_KBD_AT;
        case RETROK_LEFTBRACKET: return PEVB_KBD_LEFTBRACKET;
        case RETROK_a: return PEVB_KBD_a;
        case RETROK_s: return PEVB_KBD_s;
        case RETROK_d: return PEVB_KBD_d;
        case RETROK_f: return PEVB_KBD_f;
        case RETROK_g: return PEVB_KBD_g;
        case RETROK_h: return PEVB_KBD_h;
        case RETROK_j: return PEVB_KBD_j;
        case RETROK_k: return PEVB_KBD_k;
        case RETROK_l: return PEVB_KBD_l;
        case RETROK_SEMICOLON: return PEVB_KBD_SEMICOLON;
        case RETROK_QUOTE: return PEVB_KBD_COLON;
        case RETROK_RIGHTBRACKET: return PEVB_KBD_RIGHTBRACKET;
        case RETROK_RETURN: return PEVB_KBD_RETURN;
        case RETROK_UP: return PEVB_KBD_UP;
        case RETROK_z: return PEVB_KBD_z;
        case RETROK_x: return PEVB_KBD_x;
        case RETROK_c: return PEVB_KBD_c;
        case RETROK_v: return PEVB_KBD_v;
        case RETROK_b: return PEVB_KBD_b;
        case RETROK_n: return PEVB_KBD_n;
        case RETROK_m: return PEVB_KBD_m;
        case RETROK_COMMA: return PEVB_KBD_COMMA;
        case RETROK_PERIOD: return PEVB_KBD_PERIOD;
        case RETROK_SLASH: return PEVB_KBD_SLASH;
        case RETROK_DOWN: return PEVB_KBD_DOWN;
        case RETROK_LEFT: return PEVB_KBD_LEFT;
        case RETROK_RIGHT: return PEVB_KBD_RIGHT;
        case RETROK_SPACE: return PEVB_KBD_SPACE;
        case RETROK_ESCAPE: return PEVB_KBD_ESCAPE;
        case RETROK_BACKSPACE: return PEVB_KBD_BACKSPACE;
        case RETROK_HOME: return PEVB_KBD_HOME;
        case RETROK_END: return PEVB_KBD_SOUND;
        case RETROK_PAGEUP: return PEVB_KBD_CJK;
        case RETROK_CAPSLOCK: return PEVB_KBD_CAPSLOCK;
        default: return 0;
    }
}
static unsigned picodrive_sc3000_modifier(unsigned id) {
    switch (id) {
        case RETROK_LSHIFT: return PEVB_KBD_LSHIFT;
        case RETROK_RSHIFT: return PEVB_KBD_RSHIFT;
        case RETROK_LCTRL:
        case RETROK_RCTRL: return PEVB_KBD_CTRL;
        case RETROK_LALT:
        case RETROK_RALT: return PEVB_KBD_FUNC;
        default: return 0;
    }
}
static void picodrive_sc3000_poll_keyboard(void) {
    unsigned key = 0, modifier = 0, id;
    if (!input_state_cb) {
        PicoIn.kbd = 0;
        return;
    }
    for (id = 0; id < RETROK_LAST; id++) {
        if (!input_state_cb(4, RETRO_DEVICE_KEYBOARD, 0, id))
            continue;
        if (!modifier)
            modifier = picodrive_sc3000_modifier(id);
        if (!key)
            key = picodrive_sc3000_key(id);
    }
    PicoIn.kbd = (modifier << 8) | key;
}
"""
            marker='void retro_run(void)\n{'
            assert text.count(marker)==1, 'PicoDrive frame entry changed'
            text=text.replace(marker,keyboard+'\n'+marker)
            needle='   input_poll_cb();'
            assert text.count(needle)==1
            text=text.replace(needle,needle+'\n   if (PicoIn.hwSelect == PHWS_SC) picodrive_sc3000_poll_keyboard();\n   else PicoIn.kbd = 0;')
            generated=OUT/'picodrive-sc3000-libretro.c';write(generated,text);patched.append(generated.resolve())
        else:patched.append(source)
    sources=patched
 if name=='genesis':
    patched=[]
    for source in sources:
        if source.name=='libretro.c' and source.parent.name=='libretro':
            # Capture the core's own header/CRC detection before frontend overrides.
            text='#define retro_load_game play_upstream_gun_load_game\n'+source.read_text()
            text+='\n#undef retro_load_game\n#include \"'+str(ROOT/'src/main/cpp/play_genesis_diagnostics.h')+'\"\nstatic int playDetectedGun=0;\n'
            text+='__attribute__((visibility("default"))) int play_detect_lightgun(void) { return playDetectedGun; }\n'
            text+='''bool retro_load_game(const struct retro_game_info* info) {
  playDetectedGun=0;
  // The core retains the previous active peripheral across content unloads.
  // Begin detection from neutral joypads so Auto never inherits another game.
  input.system[0]=input.system[1]=SYSTEM_GAMEPAD;
  old_system[0]=old_system[1]=-1;
  // The core caches a BIOS by region alone across unload/init. A new launch
  // must read the selected firmware file even when its region has not changed.
  playCdBiosCrc=0;
  system_bios &= ~0x10;
  bool loaded=play_upstream_gun_load_game(info);
  if(loaded && system_hw==SYSTEM_MCD) playLogCdMachine();
  if(loaded) for(int port=0;port<2;port++) {
    int device=input.system[port]==SYSTEM_LIGHTPHASER ? RETRO_DEVICE_PHASER :
      input.system[port]==SYSTEM_MENACER ? RETRO_DEVICE_MENACER :
      input.system[port]==SYSTEM_JUSTIFIER ? RETRO_DEVICE_JUSTIFIERS : 0;
    if(device) { playDetectedGun=(port << 16) | device; break; }
  }
  return loaded;
}
'''
            generated=OUT/'lightgun-genesis-libretro.c';write(generated,text);patched.append(generated.resolve())
        elif source.name=='loadrom.c':
            # Capture the actual loaded file before the core swaps bytes and
            # initializes vectors in its in-memory copy.
            text=source.read_text()
            needle="        if (size > 0)\n        {\n          /* auto-detect CD hardware model */"
            assert text.count(needle)==1, 'Pinned CD BIOS load path changed'
            text=text.replace(needle,"        if (size > 0)\n        {\n          play_capture_cd_bios(scd.bootrom,(unsigned)size);\n          /* auto-detect CD hardware model */")
            # An explicit video standard selects both CD video timing and its master clock.
            clock = '  /* force PAL/NTSC master clock if requested */'
            assert text.count(clock) == 1, 'Pinned CD clock setup changed'
            text = text.replace(clock,
                '  if ((system_hw == SYSTEM_MCD) && config.vdp_mode)\n'
                '    system_clock = vdp_pal ? MCLOCK_PAL : MCLOCK_NTSC;\n\n' + clock)
            text='extern void play_capture_cd_bios(const unsigned char*,unsigned);\n'+text
            generated=OUT/'bios-loadrom.c';write(generated,text);patched.append(generated.resolve())
        elif source.name in ('system.c','vdp_ctrl.c'):
            text=source.read_text()
            original='(work_ram[0x1ffb] & cart.special & HW_3D_GLASSES)'
            assert original in text
            text=text.replace(original,'0 /* InfiniPlay captures both shutter eyes */')
            if source.name=='system.c':
                text+='\n__attribute__((visibility("default"))) int play_stereo_eye(void) { return (cart.special & HW_3D_GLASSES) ? ((work_ram[0x1ffb]&1) ? 0 : 1) : -1; }\n'
            generated=OUT/('stereo-'+source.name);write(generated,text);patched.append(generated.resolve())
        else:patched.append(source)
    sources=patched
 if name=='saturn':
    patched=[]
    for source in sources:
        if source.name=='CDAccess_CHD.c':
            text=source.read_text()
            needle='if (strcmp(subtype, "NONE"))'
            assert text.count(needle)==1
            text=text.replace(needle,'if (strcmp(subtype, "NONE") && strcmp(subtype, "RW") && strcmp(subtype, "RW_RAW"))')
            needle='self->Tracks[self->NumTracks].SubchannelMode = 0;'
            assert text.count(needle)==1
            text=text.replace(needle,'self->Tracks[self->NumTracks].SubchannelMode = !strcmp(subtype, "RW") ? 1 : !strcmp(subtype, "RW_RAW") ? 2 : 0;')
            needle='    switch(ct->DIFormat)'
            assert text.count(needle)==1
            text=text.replace(needle,'''    if (ct->SubchannelMode == 2)
      memcpy(buf + 2352, self->hunkmem + hunkofs + 2352, 96);
    else if (ct->SubchannelMode == 1) {
      const uint8_t *sub = self->hunkmem + hunkofs + 2352;
      memset(buf + 2352, 0, 96);
      for (int channel = 0; channel < 8; channel++)
        for (int bit = 0; bit < 96; bit++)
          buf[2352 + bit] |= ((sub[channel * 12 + bit / 8] >> (7 - bit % 8)) & 1) << (7 - channel);
    }

'''+needle)
            def local_include(match):
                header=source.parent/match.group(1)
                return '#include "'+str(header.resolve())+'"' if header.is_file() else match.group(0)
            text=re.sub(r'#include "([^"]+)"',local_include,text)
            generated=OUT/'saturn-chd-subchannels.c';write(generated,text);patched.append(generated.resolve())
        else:patched.append(source)
    sources=patched
 if name=='vecx':
    patched=[]
    for source in sources:
        if source.name=='libretro.c':
            text=source.read_text()
            start=text.index('#define STANDARD_BIOS')
            end=text.index('static int WIDTH',start)
            text=text[:start]+text[end:]
            text=text.replace('memcpy(rom, bios_data, bios_data_size);',"""const char *directory = NULL;
   char bios_path[4096];
   if (!environ_cb(RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY, &directory) || !directory)
      return false;
   if (snprintf(bios_path, sizeof(bios_path), "%s/vecx.bin", directory) >= sizeof(bios_path))
      return false;
   FILE *bios = fopen(bios_path, "rb");
   if (!bios) return false;
   size_t count = fread(rom, 1, sizeof(rom), bios);
   int trailing = fgetc(bios);
   fclose(bios);
   if (count != sizeof(rom) || trailing != EOF) return false;""")
            generated=OUT/'vecx-libretro.c';write(generated,text);patched.append(generated.resolve())
        else:patched.append(source)
    sources=patched
 if name=='vemulator':
    patched=[]
    for source in sources:
        if source.name not in ('main.cpp','flash.cpp','ram.cpp'):patched.append(source);continue
        text=source.read_text()
        if source.name=='main.cpp':
            assert text.count("strchr(path, '.')")==1
            text=text.replace("strchr(path, '.')","strrchr(path, '.')")
            assert text.count('info->geometry.aspect_ratio = 0;')==1
            # Libretro defines zero as "derive from base size", but the pinned
            # host passes zero through to its video layout. This collapses the
            # standalone VMU frame to zero width.
            text=text.replace('info->geometry.aspect_ratio = 0;', 'info->geometry.aspect_ratio = (float)SCREEN_WIDTH / SCREEN_HEIGHT;')
            text=text.replace('RETRO_API void retro_run(void)', '''static int16_t play_vmu_pcm[1094];
static size_t play_vmu_frames;
static void play_vmu_sample(int16_t l,int16_t r) {
 if(play_vmu_frames<547) {play_vmu_pcm[2*play_vmu_frames]=l;play_vmu_pcm[2*play_vmu_frames+1]=r;++play_vmu_frames;}
}
RETRO_API void retro_run(void)''')
            text=text.replace('vmu->audio->generateSignal(audio_cb);', '''play_vmu_frames=0;
 retro_audio_sample_t collect=play_vmu_sample;
 vmu->audio->generateSignal(collect);
 size_t expected=32768/60;
 if(play_vmu_frames==1) {memset(play_vmu_pcm,0,sizeof(play_vmu_pcm));play_vmu_frames=expected;}
 if(audio_batch_cb)audio_batch_cb(play_vmu_pcm,play_vmu_frames);
 else if(audio_cb)for(size_t n=0;n<play_vmu_frames;++n)audio_cb(play_vmu_pcm[2*n],play_vmu_pcm[2*n+1]);''')
            # VeMUlator's VMU flash is the game's save memory. Expose its
            # existing 128 KiB backing card through Libretro's standard SRAM
            # API so the app can persist it in its per-game save directory.
            # The upstream class keeps this buffer private and has no accessor.
            assert text.count('#include \"vmu.h\"')==1
            text=text.replace('#include \"vmu.h\"', '#define private public\n#include \"vmu.h\"\n#undef private')
            assert text.count('RETRO_API void *retro_get_memory_data(unsigned id) { return NULL; }')==1
            text=text.replace('RETRO_API void *retro_get_memory_data(unsigned id) { return NULL; }', '''RETRO_API void *retro_get_memory_data(unsigned id) {
   return id == RETRO_MEMORY_SAVE_RAM && vmu && vmu->flash ? vmu->flash->data : NULL;
}''')
            assert text.count('RETRO_API size_t retro_get_memory_size(unsigned id) { return 0; }')==1
            text=text.replace('RETRO_API size_t retro_get_memory_size(unsigned id) { return 0; }', '''RETRO_API size_t retro_get_memory_size(unsigned id) {
   return id == RETRO_MEMORY_SAVE_RAM && vmu && vmu->flash ? 0x20000 : 0;
}''')
        elif source.name=='flash.cpp':
            import re
            text=re.sub(r'new byte\[([^]]+)\];',r'new byte[\1]();',text)
            text=text.replace('IsRealFlash   = true;','flashWriter = nullptr;\n\tIsRealFlash   = true;')
            text=text.replace('   flashWriter = NULL;', '   flashWriter = NULL;\n   delete []userData;delete []directory;delete []FAT;delete []rootBlock;delete []data;')
            text=text.replace('   IsSaveEnabled = enableSave;', '   delete []romData;\n   IsSaveEnabled = enableSave;')
        else:
            import re
            text=re.sub(r'new byte\[([^]]+)\];',r'new byte[\1]();',text)
        generated=OUT/('vmu-'+source.name);write(generated,text);patched.append(generated.resolve())
    sources=patched
    flags+=['-I'+str(root)]
 cmake.append('add_library('+name+' SHARED\n'+''.join('  "'+str(p)+'"\n'for p in dict.fromkeys(sources))+')\n')
 cmake.append('target_compile_options('+name+' PRIVATE\n'+''.join('  [=['+f+']=]\n'for f in dict.fromkeys(flags))+')\n')
 cmake.append('target_link_libraries('+name+' PRIVATE m z)\n')
 print(name,len(set(sources)),'sources')
write(OUT/'extra-cores.cmake','\n'.join(cmake))
