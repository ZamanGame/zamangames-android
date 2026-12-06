#define VK_NO_PROTOTYPES
#include <dlfcn.h>
#include <mutex>
#include <cstring>
#include "libretro_vulkan.h"
#include "vkbridge.h"
#include "log.h"

namespace zvk {
namespace {
void *lib = nullptr;
PFN_vkGetInstanceProcAddr gipa = nullptr;
PFN_vkGetDeviceProcAddr gdpa = nullptr;
VkInstance inst = VK_NULL_HANDLE;
VkPhysicalDevice gpu = VK_NULL_HANDLE;
VkDevice dev = VK_NULL_HANDLE;
VkQueue queue = VK_NULL_HANDLE;
uint32_t qfam = 0;
bool ready = false, ownDevice = false;
const retro_hw_render_context_negotiation_interface_vulkan *neg = nullptr;
retro_hw_render_interface_vulkan iface;
std::recursive_mutex qmutex;

// per-frame state set by the core
VkImage curImage = VK_NULL_HANDLE;
VkFormat curFormat = VK_FORMAT_UNDEFINED;
VkImageLayout curLayout = VK_IMAGE_LAYOUT_UNDEFINED;
VkImageSubresourceRange curRange{};
uint32_t curSrcFamily = VK_QUEUE_FAMILY_IGNORED;
std::vector<VkSemaphore> waitSems;
std::vector<VkCommandBuffer> coreCmds;
VkSemaphore signalSem = VK_NULL_HANDLE;

// readback resources
VkCommandPool pool = VK_NULL_HANDLE;
VkCommandBuffer cmd = VK_NULL_HANDLE;
VkFence fence = VK_NULL_HANDLE;
VkBuffer buf = VK_NULL_HANDLE;
VkDeviceMemory bufMem = VK_NULL_HANDLE;
void *bufPtr = nullptr;
size_t bufSize = 0;
VkPhysicalDeviceMemoryProperties memProps;

#define FN(name) PFN_##name name = nullptr;
FN(vkCreateInstance) FN(vkEnumeratePhysicalDevices) FN(vkGetPhysicalDeviceQueueFamilyProperties)
FN(vkCreateDevice) FN(vkGetDeviceQueue) FN(vkGetPhysicalDeviceMemoryProperties)
FN(vkCreateCommandPool) FN(vkAllocateCommandBuffers) FN(vkCreateFence) FN(vkBeginCommandBuffer)
FN(vkEndCommandBuffer) FN(vkCmdPipelineBarrier) FN(vkCmdCopyImageToBuffer) FN(vkQueueSubmit)
FN(vkWaitForFences) FN(vkResetFences) FN(vkResetCommandBuffer) FN(vkCreateBuffer)
FN(vkGetBufferMemoryRequirements) FN(vkAllocateMemory) FN(vkBindBufferMemory) FN(vkMapMemory)
FN(vkDestroyBuffer) FN(vkFreeMemory) FN(vkDeviceWaitIdle)
#undef FN

VkInstance wrapCreateInstance(void *, const VkInstanceCreateInfo *ci) {
    VkInstance i = VK_NULL_HANDLE;
    if (vkCreateInstance(ci, nullptr, &i) != VK_SUCCESS) return VK_NULL_HANDLE;
    return i;
}
VkDevice wrapCreateDevice(VkPhysicalDevice g, void *, const VkDeviceCreateInfo *ci) {
    VkDevice d = VK_NULL_HANDLE;
    if (vkCreateDevice(g, ci, nullptr, &d) != VK_SUCCESS) return VK_NULL_HANDLE;
    return d;
}

void setImage(void *, const retro_vulkan_image *img, uint32_t n, const VkSemaphore *s, uint32_t srcFam) {
    curImage = img->create_info.image;
    curFormat = img->create_info.format;
    curLayout = img->image_layout;
    curRange = img->create_info.subresourceRange;
    curRange.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT;
    curSrcFamily = srcFam;
    waitSems.assign(s, s + n);
}
uint32_t syncIndex(void *) { return 0; }
uint32_t syncMask(void *) { return 1; }
void setCmds(void *, uint32_t n, const VkCommandBuffer *c) { coreCmds.assign(c, c + n); }
void waitSync(void *) {}
void lockQ(void *) { qmutex.lock(); }
void unlockQ(void *) { qmutex.unlock(); }
void setSignal(void *, VkSemaphore s) { signalSem = s; }

bool load() {
    if (gipa) return true;
    lib = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!lib) { LOGE("zvk: no libvulkan.so"); return false; }
    gipa = (PFN_vkGetInstanceProcAddr) dlsym(lib, "vkGetInstanceProcAddr");
    if (!gipa) return false;
    vkCreateInstance = (PFN_vkCreateInstance) gipa(VK_NULL_HANDLE, "vkCreateInstance");
    return vkCreateInstance != nullptr;
}

template <class T> void get(T &f, const char *n) { f = (T) gdpa(dev, n); }

uint32_t memType(uint32_t bits, VkMemoryPropertyFlags want) {
    for (uint32_t i = 0; i < memProps.memoryTypeCount; i++)
        if ((bits & (1u << i)) && (memProps.memoryTypes[i].propertyFlags & want) == want) return i;
    return UINT32_MAX;
}

bool init() {
    if (ready) return true;
    if (!load()) return false;

    VkApplicationInfo defApp{VK_STRUCTURE_TYPE_APPLICATION_INFO};
    defApp.pApplicationName = "ZamanGames";
    defApp.apiVersion = VK_API_VERSION_1_1;
    const VkApplicationInfo *app = (neg && neg->get_application_info) ? neg->get_application_info() : &defApp;
    if (!app) app = &defApp;

    if (neg && neg->interface_version >= 2 && neg->create_instance) {
        inst = neg->create_instance(gipa, app, wrapCreateInstance, nullptr);
    } else {
        VkInstanceCreateInfo ci{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
        ci.pApplicationInfo = app;
        if (vkCreateInstance(&ci, nullptr, &inst) != VK_SUCCESS) inst = VK_NULL_HANDLE;
    }
    if (!inst) { LOGE("zvk: instance creation failed"); return false; }

    vkEnumeratePhysicalDevices = (PFN_vkEnumeratePhysicalDevices) gipa(inst, "vkEnumeratePhysicalDevices");
    vkGetPhysicalDeviceQueueFamilyProperties = (PFN_vkGetPhysicalDeviceQueueFamilyProperties) gipa(inst, "vkGetPhysicalDeviceQueueFamilyProperties");
    vkCreateDevice = (PFN_vkCreateDevice) gipa(inst, "vkCreateDevice");
    vkGetPhysicalDeviceMemoryProperties = (PFN_vkGetPhysicalDeviceMemoryProperties) gipa(inst, "vkGetPhysicalDeviceMemoryProperties");
    gdpa = (PFN_vkGetDeviceProcAddr) gipa(inst, "vkGetDeviceProcAddr");

    uint32_t n = 1;
    if (vkEnumeratePhysicalDevices(inst, &n, &gpu) < 0 || n == 0) { LOGE("zvk: no gpu"); return false; }
    vkGetPhysicalDeviceMemoryProperties(gpu, &memProps);

    uint32_t qn = 0;
    vkGetPhysicalDeviceQueueFamilyProperties(gpu, &qn, nullptr);
    std::vector<VkQueueFamilyProperties> qp(qn);
    vkGetPhysicalDeviceQueueFamilyProperties(gpu, &qn, qp.data());
    qfam = UINT32_MAX;
    for (uint32_t i = 0; i < qn; i++)
        if ((qp[i].queueFlags & VK_QUEUE_GRAPHICS_BIT) && (qp[i].queueFlags & VK_QUEUE_COMPUTE_BIT)) { qfam = i; break; }
    if (qfam == UINT32_MAX) { LOGE("zvk: no graphics queue"); return false; }

    retro_vulkan_context ctx{};
    bool ok = false;
    if (neg && neg->interface_version >= 2 && neg->create_device2) {
        ok = neg->create_device2(&ctx, inst, gpu, VK_NULL_HANDLE, gipa, wrapCreateDevice, nullptr);
    } else if (neg && neg->create_device) {
        VkPhysicalDeviceFeatures f{};
        ok = neg->create_device(&ctx, inst, gpu, VK_NULL_HANDLE, gipa, nullptr, 0, nullptr, 0, &f);
    }
    if (ok) {
        dev = ctx.device; queue = ctx.queue; qfam = ctx.queue_family_index; gpu = ctx.gpu ? ctx.gpu : gpu;
    } else {
        float prio = 1.0f;
        VkDeviceQueueCreateInfo qi{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
        qi.queueFamilyIndex = qfam; qi.queueCount = 1; qi.pQueuePriorities = &prio;
        VkDeviceCreateInfo di{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO};
        di.queueCreateInfoCount = 1; di.pQueueCreateInfos = &qi;
        if (vkCreateDevice(gpu, &di, nullptr, &dev) != VK_SUCCESS) { LOGE("zvk: device failed"); return false; }
        ownDevice = true;
    }
    get(vkGetDeviceQueue, "vkGetDeviceQueue");
    if (ownDevice) vkGetDeviceQueue(dev, qfam, 0, &queue);
    get(vkCreateCommandPool, "vkCreateCommandPool"); get(vkAllocateCommandBuffers, "vkAllocateCommandBuffers");
    get(vkCreateFence, "vkCreateFence"); get(vkBeginCommandBuffer, "vkBeginCommandBuffer");
    get(vkEndCommandBuffer, "vkEndCommandBuffer"); get(vkCmdPipelineBarrier, "vkCmdPipelineBarrier");
    get(vkCmdCopyImageToBuffer, "vkCmdCopyImageToBuffer"); get(vkQueueSubmit, "vkQueueSubmit");
    get(vkWaitForFences, "vkWaitForFences"); get(vkResetFences, "vkResetFences");
    get(vkResetCommandBuffer, "vkResetCommandBuffer"); get(vkCreateBuffer, "vkCreateBuffer");
    get(vkGetBufferMemoryRequirements, "vkGetBufferMemoryRequirements"); get(vkAllocateMemory, "vkAllocateMemory");
    get(vkBindBufferMemory, "vkBindBufferMemory"); get(vkMapMemory, "vkMapMemory");
    get(vkDestroyBuffer, "vkDestroyBuffer"); get(vkFreeMemory, "vkFreeMemory"); get(vkDeviceWaitIdle, "vkDeviceWaitIdle");

    VkCommandPoolCreateInfo pi{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
    pi.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT; pi.queueFamilyIndex = qfam;
    vkCreateCommandPool(dev, &pi, nullptr, &pool);
    VkCommandBufferAllocateInfo ai{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
    ai.commandPool = pool; ai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY; ai.commandBufferCount = 1;
    vkAllocateCommandBuffers(dev, &ai, &cmd);
    VkFenceCreateInfo fi{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
    vkCreateFence(dev, &fi, nullptr, &fence);

    memset(&iface, 0, sizeof(iface));
    iface.interface_type = RETRO_HW_RENDER_INTERFACE_VULKAN;
    iface.interface_version = RETRO_HW_RENDER_INTERFACE_VULKAN_VERSION;
    iface.handle = &iface;
    iface.instance = inst; iface.gpu = gpu; iface.device = dev;
    iface.get_device_proc_addr = gdpa; iface.get_instance_proc_addr = gipa;
    iface.queue = queue; iface.queue_index = qfam;
    iface.set_image = setImage; iface.get_sync_index = syncIndex; iface.get_sync_index_mask = syncMask;
    iface.set_command_buffers = setCmds; iface.wait_sync_index = waitSync;
    iface.lock_queue = lockQ; iface.unlock_queue = unlockQ; iface.set_signal_semaphore = setSignal;
    ready = true;
    LOGD("zvk: vulkan ready, queue family %u, own device %d", qfam, ownDevice);
    return true;
}

bool ensureBuffer(size_t size) {
    if (buf && bufSize >= size) return true;
    if (buf) { vkDestroyBuffer(dev, buf, nullptr); vkFreeMemory(dev, bufMem, nullptr); buf = VK_NULL_HANDLE; }
    VkBufferCreateInfo bi{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
    bi.size = size; bi.usage = VK_BUFFER_USAGE_TRANSFER_DST_BIT; bi.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    if (vkCreateBuffer(dev, &bi, nullptr, &buf) != VK_SUCCESS) return false;
    VkMemoryRequirements mr; vkGetBufferMemoryRequirements(dev, buf, &mr);
    uint32_t t = memType(mr.memoryTypeBits, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT | VK_MEMORY_PROPERTY_HOST_CACHED_BIT);
    if (t == UINT32_MAX) t = memType(mr.memoryTypeBits, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
    if (t == UINT32_MAX) return false;
    VkMemoryAllocateInfo mi{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
    mi.allocationSize = mr.size; mi.memoryTypeIndex = t;
    if (vkAllocateMemory(dev, &mi, nullptr, &bufMem) != VK_SUCCESS) return false;
    vkBindBufferMemory(dev, buf, bufMem, 0);
    if (vkMapMemory(dev, bufMem, 0, VK_WHOLE_SIZE, 0, &bufPtr) != VK_SUCCESS) return false;
    bufSize = size;
    return true;
}
}  // namespace

bool isReady() { return ready; }
void setNegotiation(const void *i) { neg = (const retro_hw_render_context_negotiation_interface_vulkan *) i; }

bool getInterface(void **out) {
    if (!init()) return false;
    *out = &iface;
    return true;
}

bool readFrame(unsigned w, unsigned h, std::vector<uint8_t> &out) {
    if (!ready || !curImage) return false;
    size_t size = (size_t) w * h * 4;
    if (!ensureBuffer(size)) { LOGE("zvk: buffer alloc failed"); return false; }

    std::lock_guard<std::recursive_mutex> lock(qmutex);
    vkResetCommandBuffer(cmd, 0);
    VkCommandBufferBeginInfo bi{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    bi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    vkBeginCommandBuffer(cmd, &bi);

    VkImageMemoryBarrier b{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
    b.srcAccessMask = VK_ACCESS_MEMORY_WRITE_BIT; b.dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
    b.oldLayout = curLayout; b.newLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
    b.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED; b.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    b.image = curImage; b.subresourceRange = curRange;
    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0, nullptr, 0, nullptr, 1, &b);

    VkBufferImageCopy c{};
    c.imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, curRange.baseMipLevel, curRange.baseArrayLayer, 1};
    c.imageExtent = {w, h, 1};
    vkCmdCopyImageToBuffer(cmd, curImage, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, buf, 1, &c);

    b.srcAccessMask = VK_ACCESS_TRANSFER_READ_BIT; b.dstAccessMask = VK_ACCESS_MEMORY_READ_BIT | VK_ACCESS_MEMORY_WRITE_BIT;
    b.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL; b.newLayout = curLayout;
    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, 0, 0, nullptr, 0, nullptr, 1, &b);
    vkEndCommandBuffer(cmd);

    std::vector<VkCommandBuffer> all(coreCmds);
    all.push_back(cmd);
    std::vector<VkPipelineStageFlags> stages(waitSems.size(), VK_PIPELINE_STAGE_ALL_COMMANDS_BIT);
    VkSubmitInfo si{VK_STRUCTURE_TYPE_SUBMIT_INFO};
    si.waitSemaphoreCount = (uint32_t) waitSems.size(); si.pWaitSemaphores = waitSems.data(); si.pWaitDstStageMask = stages.data();
    si.commandBufferCount = (uint32_t) all.size(); si.pCommandBuffers = all.data();
    if (signalSem) { si.signalSemaphoreCount = 1; si.pSignalSemaphores = &signalSem; }
    vkResetFences(dev, 1, &fence);
    VkResult r = vkQueueSubmit(queue, 1, &si, fence);
    coreCmds.clear(); waitSems.clear();
    if (r != VK_SUCCESS) { LOGE("zvk: submit failed %d", r); return false; }
    vkWaitForFences(dev, 1, &fence, VK_TRUE, 2000000000ull);

    out.resize(size);
    const uint8_t *src = (const uint8_t *) bufPtr;
    if (curFormat == VK_FORMAT_B8G8R8A8_UNORM || curFormat == VK_FORMAT_B8G8R8A8_SRGB) {
        memcpy(out.data(), src, size);
    } else if (curFormat == VK_FORMAT_R8G8B8A8_UNORM || curFormat == VK_FORMAT_R8G8B8A8_SRGB) {
        for (size_t i = 0; i < size; i += 4) { out[i] = src[i + 2]; out[i + 1] = src[i + 1]; out[i + 2] = src[i]; out[i + 3] = 255; }
    } else {
        LOGE("zvk: unsupported image format %d", (int) curFormat);
        memset(out.data(), 0, size);
    }
    return true;
}

void shutdown() { /* device is kept for the process lifetime; the core owns its resources */ }
}  // namespace zvk
