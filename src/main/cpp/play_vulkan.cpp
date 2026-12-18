// Public Libretro Vulkan ABI adapter. A single reusable staging buffer bridges
// Vulkan-only cores to the existing GLES compositor without changing its UI.
#include "play_vulkan.h"
#include "play_diagnostics.h"
#include "libretro_vulkan.h"
#include <vector>
#include <mutex>
#include <stdexcept>
#include <string>
#include <cstring>
#include <limits>
namespace {
retro_hw_render_callback render{};
retro_hw_render_context_negotiation_interface_vulkan negotiation{};
retro_hw_render_interface_vulkan api{};
retro_vulkan_context context{};
VkInstance instance=VK_NULL_HANDLE;
VkCommandPool pool=VK_NULL_HANDLE;
VkCommandBuffer command=VK_NULL_HANDLE;
VkFence fence=VK_NULL_HANDLE;
VkBuffer buffer=VK_NULL_HANDLE;
VkDeviceMemory memory=VK_NULL_HANDLE;
void* mapped=nullptr;
VkDeviceSize capacity=0;
bool active=false,coherent=false,coreContextActive=false;
const retro_vulkan_image* image=nullptr;
std::vector<VkSemaphore> waits;
std::vector<VkCommandBuffer> commands;
VkSemaphore signalSemaphore=VK_NULL_HANDLE;
uint32_t sourceQueue=VK_QUEUE_FAMILY_IGNORED;
std::mutex queueLock;
void check(VkResult result,const char* operation) {
 if(result!=VK_SUCCESS){auto message=std::string(operation)+" (VkResult "+std::to_string(result)+")";playDiagnosticCoreLog(3,message.c_str());throw std::runtime_error(message);}
}
void freeBuffer() {
 if(mapped)vkUnmapMemory(context.device,memory);
 if(buffer)vkDestroyBuffer(context.device,buffer,nullptr);
 if(memory)vkFreeMemory(context.device,memory,nullptr);
 mapped=nullptr;buffer=VK_NULL_HANDLE;memory=VK_NULL_HANDLE;capacity=0;
}
void resizeBuffer(VkDeviceSize size) {
 if(size<=capacity)return;
 freeBuffer();
 VkBufferCreateInfo info{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};info.size=size;info.usage=VK_BUFFER_USAGE_TRANSFER_DST_BIT;
 check(vkCreateBuffer(context.device,&info,nullptr,&buffer),"Vulkan readback buffer creation failed");
 VkMemoryRequirements required{};vkGetBufferMemoryRequirements(context.device,buffer,&required);
 VkPhysicalDeviceMemoryProperties properties{};vkGetPhysicalDeviceMemoryProperties(context.gpu,&properties);
 uint32_t selected=UINT32_MAX;
 for(uint32_t i=0;i<properties.memoryTypeCount;i++)if((required.memoryTypeBits&(1u<<i)) && (properties.memoryTypes[i].propertyFlags&VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT)) {
  selected=i;if(properties.memoryTypes[i].propertyFlags&VK_MEMORY_PROPERTY_HOST_COHERENT_BIT)break;
 }
 if(selected==UINT32_MAX)throw std::runtime_error("No host-visible Vulkan memory");
 coherent=properties.memoryTypes[selected].propertyFlags&VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
 VkMemoryAllocateInfo allocation{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};allocation.allocationSize=required.size;allocation.memoryTypeIndex=selected;
 check(vkAllocateMemory(context.device,&allocation,nullptr,&memory),"Vulkan staging allocation failed");
 check(vkBindBufferMemory(context.device,buffer,memory,0),"Vulkan staging bind failed");
 check(vkMapMemory(context.device,memory,0,VK_WHOLE_SIZE,0,&mapped),"Vulkan staging map failed");capacity=size;
}
void setImage(void*,const retro_vulkan_image* value,uint32_t count,const VkSemaphore* semaphores,uint32_t family) {
 image=value;waits.clear();if(count && semaphores)waits.assign(semaphores,semaphores+count);sourceQueue=family;
}
void setCommands(void*,uint32_t count,const VkCommandBuffer* values) {
 commands.clear();if(count && values)commands.assign(values,values+count);
}
void waitIdle(void*) {std::lock_guard<std::mutex> lock(queueLock);if(context.device)check(vkQueueWaitIdle(context.queue),"Vulkan queue wait failed");}
void contextReset() {
 if(!context.device) {
  const VkApplicationInfo fallback{VK_STRUCTURE_TYPE_APPLICATION_INFO,nullptr,"InfiniPlay",1,"Libretro",1,VK_API_VERSION_1_1};
  const VkApplicationInfo* application=negotiation.get_application_info?negotiation.get_application_info():&fallback;
  VkInstanceCreateInfo create{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};create.pApplicationInfo=application;
  check(vkCreateInstance(&create,nullptr,&instance),"Vulkan instance creation failed");
  VkPhysicalDeviceFeatures features{};
  if(!negotiation.create_device || !negotiation.create_device(&context,instance,VK_NULL_HANDLE,VK_NULL_HANDLE,vkGetInstanceProcAddr,nullptr,0,nullptr,0,&features))
   throw std::runtime_error("Core could not create a compatible Vulkan device");
  VkCommandPoolCreateInfo poolInfo{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};poolInfo.flags=VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;poolInfo.queueFamilyIndex=context.queue_family_index;
  check(vkCreateCommandPool(context.device,&poolInfo,nullptr,&pool),"Vulkan command pool failed");
  VkCommandBufferAllocateInfo allocate{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};allocate.commandPool=pool;allocate.level=VK_COMMAND_BUFFER_LEVEL_PRIMARY;allocate.commandBufferCount=1;
  check(vkAllocateCommandBuffers(context.device,&allocate,&command),"Vulkan command allocation failed");
  VkFenceCreateInfo fenceInfo{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};check(vkCreateFence(context.device,&fenceInfo,nullptr,&fence),"Vulkan fence failed");
  api.interface_type=RETRO_HW_RENDER_INTERFACE_VULKAN;api.interface_version=RETRO_HW_RENDER_INTERFACE_VULKAN_VERSION;
  api.instance=instance;api.gpu=context.gpu;api.device=context.device;api.queue=context.queue;api.queue_index=context.queue_family_index;
  api.get_device_proc_addr=vkGetDeviceProcAddr;api.get_instance_proc_addr=vkGetInstanceProcAddr;
  api.set_image=setImage;api.get_sync_index=[](void*)->uint32_t{return 0;};api.get_sync_index_mask=[](void*)->uint32_t{return 1;};
  api.set_command_buffers=setCommands;api.wait_sync_index=waitIdle;
  api.lock_queue=[](void*){queueLock.lock();};api.unlock_queue=[](void*){queueLock.unlock();};
  api.set_signal_semaphore=[](void*,VkSemaphore value){signalSemaphore=value;};
  playDiagnosticCoreLog(1,"Vulkan Libretro device initialized; reusable staging bridge active");
 }
 if(render.context_reset){coreContextActive=true;render.context_reset();}
}
void contextDestroy() {if(coreContextActive && render.context_destroy)render.context_destroy();coreContextActive=false;image=nullptr;waits.clear();commands.clear();}
}
bool playVulkanRender(retro_hw_render_callback* callback) {
 if(callback->context_type!=RETRO_HW_CONTEXT_VULKAN)return false;
 active=true;render=*callback;callback->context_reset=contextReset;callback->context_destroy=contextDestroy;return true;
}
bool playVulkanActive(){return active;}
bool playVulkanEnvironment(unsigned cmd,void* data) {
 if(!active)return false;
 if(cmd==RETRO_ENVIRONMENT_SET_HW_RENDER_CONTEXT_NEGOTIATION_INTERFACE) {
  auto value=static_cast<const retro_hw_render_context_negotiation_interface_vulkan*>(data);
  if(!value || value->interface_type!=RETRO_HW_RENDER_CONTEXT_NEGOTIATION_INTERFACE_VULKAN || value->interface_version!=1)return false;
  negotiation=*value;return true;
 }
 if(cmd==RETRO_ENVIRONMENT_GET_HW_RENDER_INTERFACE) {
  if(!context.device)return false;*static_cast<const retro_hw_render_interface_vulkan**>(data)=&api;return true;
 }
 return false;
}
const void* playVulkanFrame(const void* data,unsigned width,unsigned height,size_t& pitch) {
 if(!active)return data;
 if(data==nullptr) {
  // Even a duplicated frame must honor a core's pending submissions/signals.
  std::lock_guard<std::mutex> lock(queueLock);
  if(context.device && (!commands.empty() || signalSemaphore)) {
   VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO};submit.commandBufferCount=commands.size();submit.pCommandBuffers=commands.data();
   if(signalSemaphore){submit.signalSemaphoreCount=1;submit.pSignalSemaphores=&signalSemaphore;}
   check(vkQueueSubmit(context.queue,1,&submit,VK_NULL_HANDLE),"Vulkan duplicate submit failed");
   check(vkQueueWaitIdle(context.queue),"Vulkan duplicate synchronization failed");commands.clear();signalSemaphore=VK_NULL_HANDLE;
  }
  return nullptr;
 }
 if(data!=RETRO_HW_FRAME_BUFFER_VALID)return data;
 if(!image || !context.device || !width || !height)return nullptr;
 if(width>4096 || height>4096)throw std::runtime_error("Vulkan frame dimensions exceed host limit");
 auto format=image->create_info.format;
 if(format!=VK_FORMAT_R8G8B8A8_UNORM && format!=VK_FORMAT_R8G8B8A8_SRGB && format!=VK_FORMAT_B8G8R8A8_UNORM && format!=VK_FORMAT_B8G8R8A8_SRGB)
  throw std::runtime_error("Unsupported Vulkan display format");
 std::lock_guard<std::mutex> lock(queueLock);
 check(vkQueueWaitIdle(context.queue),"Vulkan frame synchronization failed");
 resizeBuffer(VkDeviceSize(width)*height*4);
 check(vkResetCommandBuffer(command,0),"Vulkan command reset failed");
 VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};begin.flags=VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
 check(vkBeginCommandBuffer(command,&begin),"Vulkan command begin failed");
 VkImageMemoryBarrier barrier{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};barrier.srcAccessMask=VK_ACCESS_MEMORY_WRITE_BIT;barrier.dstAccessMask=VK_ACCESS_TRANSFER_READ_BIT;
 barrier.oldLayout=image->image_layout;barrier.newLayout=VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
 barrier.srcQueueFamilyIndex=(sourceQueue==context.queue_family_index?VK_QUEUE_FAMILY_IGNORED:sourceQueue);
 barrier.dstQueueFamilyIndex=barrier.srcQueueFamilyIndex==VK_QUEUE_FAMILY_IGNORED?VK_QUEUE_FAMILY_IGNORED:context.queue_family_index;
 barrier.image=image->create_info.image;barrier.subresourceRange=image->create_info.subresourceRange;
 // GENERAL must remain GENERAL under the public interface contract.
 if(image->image_layout==VK_IMAGE_LAYOUT_GENERAL)barrier.newLayout=VK_IMAGE_LAYOUT_GENERAL;
 vkCmdPipelineBarrier(command,VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,0,0,nullptr,0,nullptr,1,&barrier);
 VkBufferImageCopy copy{};copy.imageSubresource.aspectMask=VK_IMAGE_ASPECT_COLOR_BIT;copy.imageSubresource.mipLevel=barrier.subresourceRange.baseMipLevel;copy.imageSubresource.baseArrayLayer=barrier.subresourceRange.baseArrayLayer;copy.imageSubresource.layerCount=1;copy.imageExtent={width,height,1};
 vkCmdCopyImageToBuffer(command,barrier.image,barrier.newLayout,buffer,1,&copy);
 std::swap(barrier.oldLayout,barrier.newLayout);std::swap(barrier.srcQueueFamilyIndex,barrier.dstQueueFamilyIndex);
 barrier.srcAccessMask=VK_ACCESS_TRANSFER_READ_BIT;barrier.dstAccessMask=VK_ACCESS_MEMORY_READ_BIT|VK_ACCESS_MEMORY_WRITE_BIT;
 vkCmdPipelineBarrier(command,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,0,0,nullptr,0,nullptr,1,&barrier);
 VkBufferMemoryBarrier host{VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER};host.srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT;host.dstAccessMask=VK_ACCESS_HOST_READ_BIT;host.srcQueueFamilyIndex=host.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED;host.buffer=buffer;host.size=VK_WHOLE_SIZE;
 vkCmdPipelineBarrier(command,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_HOST_BIT,0,0,nullptr,1,&host,0,nullptr);
 check(vkEndCommandBuffer(command),"Vulkan command end failed");
 auto submitted=commands;submitted.push_back(command);std::vector<VkPipelineStageFlags> stages(waits.size(),VK_PIPELINE_STAGE_TRANSFER_BIT);
 VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO};submit.commandBufferCount=submitted.size();submit.pCommandBuffers=submitted.data();
 if(commands.empty()){submit.waitSemaphoreCount=waits.size();submit.pWaitSemaphores=waits.data();submit.pWaitDstStageMask=stages.data();}
 if(signalSemaphore){submit.signalSemaphoreCount=1;submit.pSignalSemaphores=&signalSemaphore;}
 check(vkResetFences(context.device,1,&fence),"Vulkan fence reset failed");
 check(vkQueueSubmit(context.queue,1,&submit,fence),"Vulkan frame submit failed");
 check(vkWaitForFences(context.device,1,&fence,VK_TRUE,UINT64_MAX),"Vulkan frame readback failed");
 waits.clear();commands.clear();signalSemaphore=VK_NULL_HANDLE;
 if(!coherent){VkMappedMemoryRange range{VK_STRUCTURE_TYPE_MAPPED_MEMORY_RANGE};range.memory=memory;range.size=VK_WHOLE_SIZE;check(vkInvalidateMappedMemoryRanges(context.device,1,&range),"Vulkan readback invalidate failed");}
 // Libretro XRGB8888 is little-endian BGRA; Vulkan RGBA needs an in-place swizzle.
 if(format==VK_FORMAT_R8G8B8A8_UNORM || format==VK_FORMAT_R8G8B8A8_SRGB) {
  auto bytes=static_cast<unsigned char*>(mapped);for(size_t i=0,n=size_t(width)*height*4;i<n;i+=4)std::swap(bytes[i],bytes[i+2]);
 }
 pitch=width*4;return mapped;
}
void playVulkanRelease() {
 if(context.device) {
  vkDeviceWaitIdle(context.device);freeBuffer();
  if(fence)vkDestroyFence(context.device,fence,nullptr);
  if(pool)vkDestroyCommandPool(context.device,pool,nullptr);
  if(negotiation.destroy_device)negotiation.destroy_device();
  vkDestroyDevice(context.device,nullptr);
 }
 if(instance)vkDestroyInstance(instance,nullptr);
 active=false;coreContextActive=false;instance=VK_NULL_HANDLE;context={};api={};negotiation={};render={};pool=VK_NULL_HANDLE;command=VK_NULL_HANDLE;fence=VK_NULL_HANDLE;image=nullptr;waits.clear();commands.clear();signalSemaphore=VK_NULL_HANDLE;
}
