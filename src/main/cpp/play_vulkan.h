#pragma once
#include "libretro.h"
bool playVulkanRender(retro_hw_render_callback*);
bool playVulkanEnvironment(unsigned,void*);
void playVulkanRelease();
bool playVulkanActive();
const void* playVulkanFrame(const void*,unsigned,unsigned,size_t&);
