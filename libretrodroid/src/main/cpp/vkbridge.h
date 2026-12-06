// Zaman patch: minimal libretro Vulkan frontend. The core renders with Vulkan,
// each frame is copied to host memory and shown through the existing
// software-frame path. Slow but simple. Experimental (PS3 / RPCS3 alpha).
#pragma once
#include <cstdint>
#include <vector>
#include "libretro.h"

namespace zvk {
bool isReady();
// Called from GET_HW_RENDER_INTERFACE. Creates instance/device on first use.
bool getInterface(void **out);
void setNegotiation(const void *iface);
// Reads the image the core last submitted into XRGB8888 (tightly packed).
bool readFrame(unsigned width, unsigned height, std::vector<uint8_t> &out);
void shutdown();
}
