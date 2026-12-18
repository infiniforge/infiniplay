#include "play_vulkan.h"
#include "libretro_vulkan.h"
#include <cstdio>
#include <vector>
#include <cassert>
void playDiagnosticCoreLog(int,const char*) {}
static int resetCount=0,destroyCount=0;
static bool makeDevice(retro_vulkan_context* c,VkInstance instance,VkPhysicalDevice,VkSurfaceKHR,PFN_vkGetInstanceProcAddr,const char**,unsigned,const char**,unsigned,const VkPhysicalDeviceFeatures*) {
 uint32_t count=0;if(vkEnumeratePhysicalDevices(instance,&count,nullptr)!=VK_SUCCESS || !count)return false;
 std::vector<VkPhysicalDevice> devices(count);vkEnumeratePhysicalDevices(instance,&count,devices.data());c->gpu=devices[0];
 vkGetPhysicalDeviceQueueFamilyProperties(c->gpu,&count,nullptr);std::vector<VkQueueFamilyProperties> families(count);vkGetPhysicalDeviceQueueFamilyProperties(c->gpu,&count,families.data());
 for(uint32_t i=0;i<count;i++)if(families[i].queueFlags&VK_QUEUE_GRAPHICS_BIT){c->queue_family_index=i;break;}
 float priority=1;VkDeviceQueueCreateInfo queue{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};queue.queueFamilyIndex=c->queue_family_index;queue.queueCount=1;queue.pQueuePriorities=&priority;
 VkDeviceCreateInfo info{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO};info.queueCreateInfoCount=1;info.pQueueCreateInfos=&queue;
 if(vkCreateDevice(c->gpu,&info,nullptr,&c->device)!=VK_SUCCESS)return false;
 vkGetDeviceQueue(c->device,c->queue_family_index,0,&c->queue);c->presentation_queue=c->queue;c->presentation_queue_family_index=c->queue_family_index;return true;
}
extern "C" int probe() {
 retro_hw_render_callback render{};render.context_type=RETRO_HW_CONTEXT_VULKAN;render.context_reset=[](){resetCount++;};render.context_destroy=[](){destroyCount++;};
 assert(playVulkanRender(&render));retro_hw_render_context_negotiation_interface_vulkan negotiation{RETRO_HW_RENDER_CONTEXT_NEGOTIATION_INTERFACE_VULKAN,1,nullptr,makeDevice,nullptr};
 assert(playVulkanEnvironment(RETRO_ENVIRONMENT_SET_HW_RENDER_CONTEXT_NEGOTIATION_INTERFACE,&negotiation));render.context_reset();
 const retro_hw_render_interface_vulkan* api=nullptr;assert(playVulkanEnvironment(RETRO_ENVIRONMENT_GET_HW_RENDER_INTERFACE,&api));assert(api && api->device && resetCount==1);
 assert(api->get_sync_index(nullptr)==0 && api->get_sync_index_mask(nullptr)==1);
 VkImage image;VkDeviceMemory memory;VkImageCreateInfo create{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};create.imageType=VK_IMAGE_TYPE_2D;create.format=VK_FORMAT_R8G8B8A8_UNORM;create.extent={16,16,1};create.mipLevels=1;create.arrayLayers=1;create.samples=VK_SAMPLE_COUNT_1_BIT;create.tiling=VK_IMAGE_TILING_OPTIMAL;create.usage=VK_IMAGE_USAGE_TRANSFER_DST_BIT|VK_IMAGE_USAGE_TRANSFER_SRC_BIT|VK_IMAGE_USAGE_SAMPLED_BIT;assert(vkCreateImage(api->device,&create,nullptr,&image)==VK_SUCCESS);
 VkMemoryRequirements required;vkGetImageMemoryRequirements(api->device,image,&required);VkPhysicalDeviceMemoryProperties properties;vkGetPhysicalDeviceMemoryProperties(api->gpu,&properties);
 VkMemoryAllocateInfo allocation{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};allocation.allocationSize=required.size;
 for(uint32_t i=0;i<properties.memoryTypeCount;i++)if(required.memoryTypeBits&(1u<<i)){allocation.memoryTypeIndex=i;break;}
 assert(vkAllocateMemory(api->device,&allocation,nullptr,&memory)==VK_SUCCESS);assert(vkBindImageMemory(api->device,image,memory,0)==VK_SUCCESS);
 VkCommandPool pool;VkCommandPoolCreateInfo p{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};p.queueFamilyIndex=api->queue_index;p.flags=VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;assert(vkCreateCommandPool(api->device,&p,nullptr,&pool)==VK_SUCCESS);
 VkCommandBuffer cmd;VkCommandBufferAllocateInfo a{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};a.commandPool=pool;a.level=VK_COMMAND_BUFFER_LEVEL_PRIMARY;a.commandBufferCount=1;assert(vkAllocateCommandBuffers(api->device,&a,&cmd)==VK_SUCCESS);
 retro_vulkan_image frame{};frame.image_layout=VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;frame.create_info.sType=VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;frame.create_info.image=image;frame.create_info.format=create.format;frame.create_info.subresourceRange={VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,1};
 const void* first=nullptr;
 for(int i=0;i<2;i++) {
  vkResetCommandBuffer(cmd,0);VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};assert(vkBeginCommandBuffer(cmd,&begin)==VK_SUCCESS);
  VkImageMemoryBarrier barrier{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};barrier.image=image;barrier.oldLayout=i?frame.image_layout:VK_IMAGE_LAYOUT_UNDEFINED;barrier.newLayout=VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;barrier.srcQueueFamilyIndex=barrier.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED;barrier.subresourceRange=frame.create_info.subresourceRange;barrier.dstAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT;
  vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,0,0,nullptr,0,nullptr,1,&barrier);
  VkClearColorValue color{};color.float32[i?2:0]=1;color.float32[3]=1;vkCmdClearColorImage(cmd,image,barrier.newLayout,&color,1,&barrier.subresourceRange);
  barrier.oldLayout=barrier.newLayout;barrier.newLayout=frame.image_layout;barrier.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT;barrier.dstAccessMask=VK_ACCESS_SHADER_READ_BIT;
  vkCmdPipelineBarrier(cmd,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,0,0,nullptr,0,nullptr,1,&barrier);assert(vkEndCommandBuffer(cmd)==VK_SUCCESS);
  VkSemaphore semaphore;VkSemaphoreCreateInfo si{VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO};assert(vkCreateSemaphore(api->device,&si,nullptr,&semaphore)==VK_SUCCESS);
  VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO};submit.commandBufferCount=1;submit.pCommandBuffers=&cmd;submit.signalSemaphoreCount=1;submit.pSignalSemaphores=&semaphore;
  api->lock_queue(nullptr);assert(vkQueueSubmit(api->queue,1,&submit,VK_NULL_HANDLE)==VK_SUCCESS);api->unlock_queue(nullptr);
  api->set_image(nullptr,&frame,1,&semaphore,VK_QUEUE_FAMILY_IGNORED);size_t pitch=0;auto pixels=static_cast<const unsigned char*>(playVulkanFrame(RETRO_HW_FRAME_BUFFER_VALID,16,16,pitch));
  assert(pixels && pitch==64);for(int k=0;k<256;k++){assert(pixels[k*4]==(i?255:0));assert(pixels[k*4+1]==0);assert(pixels[k*4+2]==(i?0:255));}
  if(!i)first=pixels;else assert(first==pixels);
  api->wait_sync_index(nullptr);vkDestroySemaphore(api->device,semaphore,nullptr);
 }
 VkSemaphore duplicateSignal;VkSemaphoreCreateInfo signalInfo{VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO};assert(vkCreateSemaphore(api->device,&signalInfo,nullptr,&duplicateSignal)==VK_SUCCESS);
 api->set_signal_semaphore(nullptr,duplicateSignal);size_t ignored=0;assert(playVulkanFrame(nullptr,16,16,ignored)==nullptr);
 VkPipelineStageFlags stage=VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;VkSubmitInfo consume{VK_STRUCTURE_TYPE_SUBMIT_INFO};consume.waitSemaphoreCount=1;consume.pWaitSemaphores=&duplicateSignal;consume.pWaitDstStageMask=&stage;
 api->lock_queue(nullptr);assert(vkQueueSubmit(api->queue,1,&consume,VK_NULL_HANDLE)==VK_SUCCESS);api->unlock_queue(nullptr);api->wait_sync_index(nullptr);vkDestroySemaphore(api->device,duplicateSignal,nullptr);
 vkDestroyCommandPool(api->device,pool,nullptr);vkDestroyImage(api->device,image,nullptr);vkFreeMemory(api->device,memory,nullptr);
 render.context_destroy();assert(destroyCount==1);playVulkanRelease();assert(!playVulkanActive());return 0;
}
