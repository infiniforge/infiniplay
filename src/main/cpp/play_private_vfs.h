#pragma once
#include "libretro.h"
#include <cstdint>
#include <cstddef>
// App-owned adapter over the public Libretro VFS protocol. Registered views are read-only.
bool playHasPrivateFiles();
bool playSetPrivateFiles(const char* const* paths,const int* descriptors,const int64_t* lengths,size_t count);
retro_vfs_interface* playPrivateVfsInterface(retro_vfs_interface* fallback);
