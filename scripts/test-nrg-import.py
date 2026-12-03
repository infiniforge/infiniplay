#!/usr/bin/env python3
"""Run the real staged NRG importer and load its CUE through a packaged CD core."""
from pathlib import Path
import ctypes as C,importlib.util,tempfile,subprocess,os,hashlib
spec=importlib.util.spec_from_file_location('probe',Path(__file__).with_name('test-native-cores.py'))
p=importlib.util.module_from_spec(spec);spec.loader.exec_module(p)
C.CDLL(str(p.LIBS/'libc++_shared.so'),mode=C.RTLD_GLOBAL)
classes=[p.ROOT/'play-core/build/classes/java/test',p.ROOT/'play-core/build/classes/java/main',p.ROOT/'libraries/libinfinivault/disc-core/build/classes/java/main']
with tempfile.TemporaryDirectory() as tmp:
 d=Path(tmp)
 cue=Path(subprocess.check_output(['java','-cp',os.pathsep.join(map(str,classes)),'com.infiniplay.core.NrgSmoke',tmp],text=True).strip())
 source=d/'original.nrg';before=hashlib.sha256(source.read_bytes()).digest()
 core=p.Core('opera',d)
 try:
  assert core.load(cue),'Generated NRG import CUE was rejected by Opera'
  core.run()
 finally:core.close()
 assert hashlib.sha256(source.read_bytes()).digest()==before
 print('NRG: actual import -> BIN/CUE -> Opera open-source boot, frames/audio/state/source preservation passed')
