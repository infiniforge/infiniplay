#!/usr/bin/env python3
"""Prepare an app-owned VeMUlator source view with complete save states."""
from pathlib import Path
import sys

source, main_source, destination = Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3])
destination.mkdir(parents=True, exist_ok=True)

friend_classes = {
    "ram.h": "class VE_VMS_RAM",
    "flash.h": "class VE_VMS_FLASH",
    "cpu.h": "class VE_VMS_CPU",
    "t0.h": "class VE_VMS_TIMER0",
    "t1.h": "class VE_VMS_TIMER1",
    "basetimer.h": "class VE_VMS_BASETIMER",
    "interrupts.h": "class VE_VMS_INTERRUPTS",
    "audio.h": "class VE_VMS_AUDIO",
}
for name, declaration in friend_classes.items():
    text = (source / name).read_text()
    marker = declaration + "\n{"
    if text.count(marker) != 1:
        raise SystemExit(f"VeMUlator {name} class insertion point changed")
    text = text.replace(marker, marker + "\n    friend class VMU;", 1)
    (destination / name).write_text(text)

header = (source / "vmu.h").read_text()
marker = "    void reset();\n"
methods = """    void reset();

    // Frontend state support. Uses a versioned, pointer-free binary payload.
    size_t snapshotSize() const;
    bool serializeState(void *data, size_t size) const;
    bool unserializeState(const void *data, size_t size);
"""
if header.count(marker) != 1:
    raise SystemExit("VeMUlator vmu.h state insertion point changed")
(destination / "vmu.h").write_text(header.replace(marker, methods, 1))

main = main_source.read_text()
old = "RETRO_API size_t retro_serialize_size(void) { return 0; }\nRETRO_API bool retro_serialize(void *data, size_t size) {return false;}\nRETRO_API bool retro_unserialize(const void *data, size_t size) {return false;}"
new = """RETRO_API size_t retro_serialize_size(void) { return vmu ? vmu->snapshotSize() : 0; }
RETRO_API bool retro_serialize(void *data, size_t size) { return vmu && vmu->serializeState(data, size); }
RETRO_API bool retro_unserialize(const void *data, size_t size) { return vmu && vmu->unserializeState(data, size); }"""
if main.count(old) != 1:
    raise SystemExit("VeMUlator Libretro serializer insertion point changed")
(destination / "main.cpp").write_text(main.replace(old, new, 1))
