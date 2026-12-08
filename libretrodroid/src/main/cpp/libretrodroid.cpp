/*
 *     Copyright (C) 2019  Filippo Scognamiglio
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

#include <jni.h>
#include <chrono>
#include <algorithm>
#include <cmath>

#include <EGL/egl.h>

#include <string>
#include <utility>
#include <vector>
#include <unordered_set>

#include "libretrodroid.h"
#include "utils/libretrodroidexception.h"
#include "log.h"
#include "core.h"
#include "audio.h"
#include "video.h"
#include "renderers/renderer.h"
#include "fpssync.h"
#include "input.h"
#include "rumble.h"
#include "shadermanager.h"
#include "utils/javautils.h"
#include "environment.h"
#include "renderers/es3/framebufferrenderer.h"
#include "renderers/es2/imagerendereres2.h"
#include "renderers/es3/imagerendereres3.h"
#include "utils/utils.h"
#include "utils/rect.h"
#include "errorcodes.h"
#include "vfs/vfs.h"
#include "vkbridge.h"
#include <fcntl.h>
#include <unistd.h>
#include <cstdlib>
#include <cstring>
#include <thread>
#include <atomic>
#include <dirent.h>
#include <unistd.h>
#include <sys/syscall.h>
#include <cstdio>
#include <cstring>
static void zgCrumb(const char* s) { const char* p = getenv("ZG_CRUMB"); if (!p || !*p) return; int fd = open(p, O_WRONLY | O_CREAT | O_APPEND, 0600); if (fd < 0) return; (void)!write(fd, s, strlen(s)); (void)!write(fd, "\n", 1); close(fd); }

// Watches a core teardown call from a second thread: while it runs, writes one crumb line per sample with the calling thread's kernel wait channel and the busy (R/D) threads, so a hang inside retro_unload_game/retro_deinit names where it is stuck.
struct ZgDeinitWatch {
    std::atomic<bool> done{false};
    std::thread th;
    ZgDeinitWatch(const char* tag, pid_t target) {
        th = std::thread([this, tag, target]() {
            static const int marks[] = {1, 2, 3, 5, 8, 12};
            int waited = 0;
            for (int m : marks) {
                while (waited < m) {
                    for (int i = 0; i < 10 && !done.load(); i++) usleep(100000);
                    if (done.load()) return;
                    waited++;
                }
                char line[480];
                char path[96];
                char wch[64] = "?";
                snprintf(path, sizeof(path), "/proc/self/task/%d/wchan", (int)target);
                if (FILE* f = fopen(path, "r")) { if (!fgets(wch, sizeof(wch), f)) strcpy(wch, "?"); fclose(f); }
                char sysc[64] = "?";
                snprintf(path, sizeof(path), "/proc/self/task/%d/syscall", (int)target);
                if (FILE* f = fopen(path, "r")) { if (fgets(sysc, sizeof(sysc), f)) { char* sp = strchr(sysc, ' '); if (sp) *sp = 0; } fclose(f); }
                int nr = 0, nd = 0, total = 0;
                char busy[200] = "";
                if (DIR* d = opendir("/proc/self/task")) {
                    while (dirent* de = readdir(d)) {
                        if (de->d_name[0] == '.') continue;
                        total++;
                        char sp[96]; snprintf(sp, sizeof(sp), "/proc/self/task/%s/stat", de->d_name);
                        char st[400] = "";
                        if (FILE* f = fopen(sp, "r")) { if (!fgets(st, sizeof(st), f)) st[0] = 0; fclose(f); }
                        char* rp = strrchr(st, ')');
                        if (!rp || !rp[1] || !rp[2]) continue;
                        char state = rp[2];
                        if (state == 'R') nr++;
                        else if (state == 'D') nd++;
                        else continue;
                        char* lp = strchr(st, '(');
                        if (lp && strlen(busy) < 150) { char nm[20] = ""; size_t n = (size_t)(rp - lp - 1); if (n > 15) n = 15; memcpy(nm, lp + 1, n); nm[n] = 0; size_t l = strlen(busy); snprintf(busy + l, sizeof(busy) - l, "%s%s:%c", l ? "," : "", nm, state); }
                    }
                    closedir(d);
                }
                snprintf(line, sizeof(line), "ld.watch %s t=%ds self_wchan=%s self_sys=%s threads=%d R=%d D=%d busy=%s", tag, m, wch, sysc, total, nr, nd, busy);
                zgCrumb(line);
            }
        });
    }
    ~ZgDeinitWatch() { done = true; if (th.joinable()) th.join(); }
};

namespace libretrodroid {

uintptr_t LibretroDroid::callback_get_current_framebuffer() {
    return LibretroDroid::getInstance().handleGetCurrentFrameBuffer();
}

void LibretroDroid::callback_hw_video_refresh(
    const void *data,
    unsigned width,
    unsigned height,
    size_t pitch
) {
    LOGD("hw video refresh callback called %i %i", width, height);
    if (Environment::getInstance().isUseVulkan() && data == RETRO_HW_FRAME_BUFFER_VALID) {
        static std::vector<uint8_t> frame;
        if (!zvk::readFrame(width, height, frame)) return;
        LibretroDroid::getInstance().handleVideoRefresh(frame.data(), width, height, width * 4);
        return;
    }
    LibretroDroid::getInstance().handleVideoRefresh(data, width, height, pitch);
}

void LibretroDroid::callback_audio_sample(int16_t left, int16_t right) {
    LOGE("callback audio sample (left, right) has been called");
}

size_t LibretroDroid::callback_set_audio_sample_batch(const int16_t *data, size_t frames) {
    return LibretroDroid::getInstance().handleAudioCallback(data, frames);
}

void LibretroDroid::callback_retro_set_input_poll() {
    // Do nothing in here...
}

int16_t LibretroDroid::callback_set_input_state(
    unsigned int port,
    unsigned int device,
    unsigned int index,
    unsigned int id
) {
    return LibretroDroid::getInstance().handleSetInputState(port, device, index, id);
}

void LibretroDroid::updateAudioSampleRateMultiplier() {
    if (audio) {
        audio->setPlaybackSpeed(frameSpeed);
    }
}

// TODO... Do we really need this?
void LibretroDroid::resetGlobalVariables() {
    core = nullptr;
    audio = nullptr;
    video = nullptr;
    fpsSync = nullptr;
    input = nullptr;
    rumble = nullptr;
}

int LibretroDroid::availableDisks() {
    return Environment::getInstance().getRetroDiskControlCallback() != nullptr
           ? Environment::getInstance().getRetroDiskControlCallback()->get_num_images()
           : 0;
}

int LibretroDroid::currentDisk() {
    return Environment::getInstance().getRetroDiskControlCallback() != nullptr
           ? Environment::getInstance().getRetroDiskControlCallback()->get_image_index()
           : 0;
}

void LibretroDroid::changeDisk(unsigned int index) {
    if (Environment::getInstance().getRetroDiskControlCallback() == nullptr) {
        LOGE("Cannot swap disk. This platform does not support it.");
        return;
    }

    if (index < 0 || index >= Environment::getInstance().getRetroDiskControlCallback()->get_num_images()) {
        LOGE("Requested image index is not valid.");
        return;
    }

    if (Environment::getInstance().getRetroDiskControlCallback()->get_image_index() != index) {
        Environment::getInstance().getRetroDiskControlCallback()->set_eject_state(true);
        Environment::getInstance().getRetroDiskControlCallback()->set_image_index((unsigned) index);
        Environment::getInstance().getRetroDiskControlCallback()->set_eject_state(false);
    }
}

void LibretroDroid::updateVariable(const Variable& variable) {
    Environment::getInstance().updateVariable(variable.key, variable.value);
}

std::vector<Variable> LibretroDroid::getVariables() {
    return Environment::getInstance().getVariables();
}

std::vector<std::vector<struct Controller>> LibretroDroid::getControllers() {
    return Environment::getInstance().getControllers();
}

void LibretroDroid::setControllerType(unsigned int port, unsigned int type) {
    core->retro_set_controller_port_device(port, type);
}

bool LibretroDroid::unserializeState(int8_t *data, size_t size) {
    std::lock_guard<std::mutex> lock(coreLock);

    return core->retro_unserialize(data, size);
}

JNIEXPORT jboolean JNICALL LibretroDroid::unserializeSRAM(int8_t* data, size_t size) {
    std::lock_guard<std::mutex> lock(coreLock);

    size_t sramSize = core->retro_get_memory_size(RETRO_MEMORY_SAVE_RAM);
    void *sramState = core->retro_get_memory_data(RETRO_MEMORY_SAVE_RAM);

    if (sramState == nullptr) {
        LOGE("Cannot load SRAM: nullptr in retro_get_memory_data");
        return false;
    }

    if (size > sramSize) {
        LOGE("Cannot load SRAM: size mismatch");
        return false;
    }

    memcpy(sramState, data, size);

    return true;
}

std::pair<int8_t*, size_t> LibretroDroid::serializeSRAM() {
    std::lock_guard<std::mutex> lock(coreLock);

    size_t size = core->retro_get_memory_size(RETRO_MEMORY_SAVE_RAM);
    auto* data = new int8_t[size];
    memcpy(data, (int8_t*) core->retro_get_memory_data(RETRO_MEMORY_SAVE_RAM), size);

    return std::pair(data, size);
}

void LibretroDroid::onSurfaceChanged(unsigned int width, unsigned int height) {
    LOGD("Performing libretrodroid onSurfaceChanged");
    video->updateScreenSize(width, height);
}

void LibretroDroid::onSurfaceCreated() {
    LOGD("Performing libretrodroid onSurfaceCreated");

    struct retro_system_av_info system_av_info {};
    core->retro_get_system_av_info(&system_av_info);

    video = nullptr;

    Video::RenderingOptions renderingOptions {
        Environment::getInstance().isUseHwAcceleration(),
        system_av_info.geometry.base_width,
        system_av_info.geometry.base_height,
        Environment::getInstance().isUseDepth(),
        Environment::getInstance().isUseStencil(),
        openglESVersion,
        Environment::getInstance().getPixelFormat()
    };

    auto newVideo = new Video(
        renderingOptions,
        fragmentShaderConfig,
        Environment::getInstance().isBottomLeftOrigin(),
        Environment::getInstance().getScreenRotation(),
        skipDuplicateFrames,
        immersiveModeEnabled,
        viewportRect,
        immersiveModeConfig,
        viewportAlignment
    );

    video = std::unique_ptr<Video>(newVideo);

    if (Environment::getInstance().getHwContextReset() != nullptr) {
        Environment::getInstance().getHwContextReset()();
    }
}

void LibretroDroid::onMotionEvent(
    unsigned int port,
    unsigned int source,
    float xAxis,
    float yAxis
) {
    LOGD("Received motion event: %d %.2f, %.2f", source, xAxis, yAxis);
    if (input) {
        input->onMotionEvent(port, source, xAxis, yAxis);
    }
}

void LibretroDroid::onTouchEvent(float xAxis, float yAxis) {
    LOGD("Received touch event: %.2f, %.2f", xAxis, yAxis);
    if (input && video) {
        auto [x, y] = video->getLayout().getRelativePosition(xAxis, yAxis);
        input->onMotionEvent(0, Input::MOTION_SOURCE_POINTER, x, y);
    }
}

void LibretroDroid::onKeyEvent(unsigned int port, int action, int keyCode) {
    LOGD("Received key event with action (%d) and keycode (%d)", action, keyCode);
    if (input) {
        input->onKeyEvent(port, action, keyCode);
    }
}

void LibretroDroid::create(
    unsigned int GLESVersion,
    const std::string& soFilePath,
    const std::string& systemDir,
    const std::string& savesDir,
    std::vector<Variable> variables,
    const ShaderManager::Config& shaderConfig,
    float refreshRate,
    bool lowLatencyAudio,
    bool enableVirtualFileSystem,
    bool enableMicrophone,
    bool duplicateFrames,
    std::optional<ImmersiveMode::Config> immersiveModeConfig,
    const std::string& language
) {
    LOGD("Performing libretrodroid create");

    resetGlobalVariables();

    Environment::getInstance().initialize(systemDir, savesDir, &callback_get_current_framebuffer);
    Environment::getInstance().setLanguage(language);
    Environment::getInstance().setEnableVirtualFileSystem(enableVirtualFileSystem);
    Environment::getInstance().setEnableMicrophone(enableMicrophone);

    openglESVersion = GLESVersion;
    screenRefreshRate = refreshRate;
    skipDuplicateFrames = duplicateFrames;
    immersiveModeEnabled = GLESVersion >= 3 && immersiveModeConfig.has_value();
    this->immersiveModeConfig = immersiveModeConfig.value_or(ImmersiveMode::Config{});
    audioEnabled = true;
    frameSpeed = 1;

    Environment::getInstance().setPreferVulkan(soFilePath.find("rpcs3") != std::string::npos);
    core = std::make_unique<Core>(soFilePath);

    core->retro_set_video_refresh(&callback_hw_video_refresh);
    core->retro_set_environment(&Environment::callback_environment);
    core->retro_set_audio_sample(&callback_audio_sample);
    core->retro_set_audio_sample_batch(&callback_set_audio_sample_batch);
    core->retro_set_input_poll(&callback_retro_set_input_poll);
    core->retro_set_input_state(&callback_set_input_state);

    std::for_each(variables.begin(), variables.end(), [&](const Variable& v) {
        updateVariable(v);
    });

    core->retro_init();

    preferLowLatencyAudio = lowLatencyAudio;

    // HW accelerated cores are only supported on opengles 3.
    if (Environment::getInstance().isUseHwAcceleration() && openglESVersion < 3) {
        throw LibretroDroidError("OpenGL ES 3 is required for this Core", ERROR_GL_NOT_COMPATIBLE);
    }

    fragmentShaderConfig = shaderConfig;

    rumble = std::make_unique<Rumble>();
}

void LibretroDroid::loadGameFromPath(const std::string& gamePath) {
    LOGD("Performing libretrodroid loadGameFromPath");
    struct retro_system_info system_info {};
    core->retro_get_system_info(&system_info);

    struct retro_game_info game_info {};
    game_info.path = Utils::cloneToCString(gamePath);
    game_info.meta = nullptr;

    if (system_info.need_fullpath) {
        game_info.data = nullptr;
        game_info.size = 0;
    } else {
        struct Utils::ReadResult file = Utils::readFileAsBytes(gamePath);
        game_info.data = file.data;
        game_info.size = file.size;
    }

    bool result = core->retro_load_game(&game_info);
    if (!result) {
        LOGE("Cannot load game. Leaving.");
        throw std::runtime_error("Cannot load game");
    }

    afterGameLoad();
}

void LibretroDroid::loadGameFromBytes(const int8_t *data, size_t size) {
    LOGD("Performing libretrodroid loadGameFromBytes");

    struct retro_system_info system_info {};
    core->retro_get_system_info(&system_info);

    struct retro_game_info game_info {};
    game_info.path = nullptr;
    game_info.meta = nullptr;

    if (system_info.need_fullpath) {
        game_info.data = nullptr;
        game_info.size = 0;
    } else {
        game_info.data = data;
        game_info.size = size;
    }

    bool result = core->retro_load_game(&game_info);
    if (!result) {
        LOGE("Cannot load game. Leaving.");
        throw std::runtime_error("Cannot load game");
    }

    afterGameLoad();
}

void LibretroDroid::loadGameFromVirtualFiles(std::vector<VFSFile> virtualFiles) {
    LOGD("Performing libretrodroid loadGameFromVirtualFiles");
    struct retro_system_info system_info {};
    core->retro_get_system_info(&system_info);

    if (virtualFiles.empty()) {
        LOGE("Calling loadGameFromVirtualFiles without any file.");
        throw std::runtime_error("Calling loadGameFromVirtualFiles without any file.");
    }

    std::string firstFilePath = virtualFiles[0].getFileName();
    int firstFileFD = virtualFiles[0].getFD();

    bool loadUsingVFS = system_info.need_fullpath || virtualFiles.size() > 1;

    struct retro_game_info game_info {};
    game_info.path = Utils::cloneToCString(firstFilePath);
    game_info.meta = nullptr;

    if (loadUsingVFS) {
        VFS::getInstance().initialize(std::move(virtualFiles));
    }

    if (loadUsingVFS) {
        game_info.data = nullptr;
        game_info.size = 0;
    } else {
        struct Utils::ReadResult file = Utils::readFileAsBytes(firstFileFD);
        game_info.data = file.data;
        game_info.size = file.size;
    }

    bool result = core->retro_load_game(&game_info);
    if (!result) {
        LOGE("Cannot load game. Leaving.");
        throw std::runtime_error("Cannot load game");
    }

    afterGameLoad();
}

void LibretroDroid::destroy() {
    zgCrumb("ld.destroy begin");
    std::lock_guard<std::mutex> lock(coreLock);
    zgCrumb("ld.destroy locked");

    LOGD("Performing libretrodroid destroy");

    if (Environment::getInstance().getHwContextDestroy() != nullptr) {
        zgCrumb("ld.hwContextDestroy before");
        Environment::getInstance().getHwContextDestroy()();
        zgCrumb("ld.hwContextDestroy after");
    }

    zgCrumb("ld.retro_unload_game before");
    {
        ZgDeinitWatch w("unload", (pid_t)syscall(SYS_gettid));
        core->retro_unload_game();
    }
    zgCrumb("ld.retro_deinit before");
    {
        ZgDeinitWatch w("deinit", (pid_t)syscall(SYS_gettid));
        core->retro_deinit();
    }
    zgCrumb("ld.retro_deinit after");

    video = nullptr;
    zgCrumb("ld.video freed");
    core = nullptr;
    zgCrumb("ld.core freed");
    rumble = nullptr;
    fpsSync = nullptr;
    audio = nullptr;
    zgCrumb("ld.audio freed");

    Environment::getInstance().deinitialize();
    zgCrumb("ld.environment deinit");
    VFS::getInstance().deinitialize();
    zgCrumb("ld.destroy end");
}

void LibretroDroid::resume() {
    LOGD("Performing libretrodroid resume");

    input = std::make_unique<Input>();

    fpsSync->reset();
    audio->start();
    refreshAspectRatio();
}

void LibretroDroid::pause() {
    LOGD("Performing libretrodroid pause");
    audio->stop();

    input = nullptr;
}

void LibretroDroid::step() {
    std::lock_guard<std::mutex> lock(coreLock);

    LOGD("Stepping into retro_run()");

    unsigned frames = 1;
    if (fpsSync) {
        unsigned requestedFrames = fpsSync->advanceFrames();
        requestedCount += requestedFrames;

        // If the application runs too slow it's better to just skip those frames.
        frames = std::min(requestedFrames, 2u);
    }

    using Clock = std::chrono::steady_clock;
    auto us = [](Clock::time_point a, Clock::time_point b) { return std::chrono::duration_cast<std::chrono::microseconds>(b-a).count(); };
    for (size_t i = 0; i < frames * frameSpeed; i++) {
        auto t = Clock::now(); core->retro_run(); auto elapsed = us(t, Clock::now());
        runUs += elapsed;
        if (elapsed > runMaxUs.load()) runMaxUs = elapsed;
        emuFrames++;
        // Zaman Games: frame pacing, measured from frame start to frame start so a slow render or a wait shows up too.
        if (lastFrameStart.time_since_epoch().count() != 0) noteFrameInterval(us(lastFrameStart, t));
        lastFrameStart = t;
    }
    stepCount++;

    if (video && !video->rendersInVideoCallback()) {
        auto t = Clock::now(); video->renderFrame(); renderUs += us(t, Clock::now()); renderCount++;
    }

    if (fpsSync) {
        auto t = Clock::now(); fpsSync->wait(); syncUs += us(t, Clock::now());
    }

    if (rumble && rumbleEnabled) {
        rumble->fetchFromEnvironment();
    }

    // Some games override the core geometry at runtime. These fields get updated in retro_run().
    if (video && Environment::getInstance().isGameGeometryUpdated()) {
        Environment::getInstance().clearGameGeometryUpdated();

        video->updateRendererSize(
            Environment::getInstance().getGameGeometryWidth(),
            Environment::getInstance().getGameGeometryHeight()
        );

        dirtyVideo = true;
    }

    if (video && Environment::getInstance().isScreenRotationUpdated()) {
        Environment::getInstance().clearScreenRotationUpdated();

        video->updateRotation(Environment::getInstance().getScreenRotation());
    }
}

float LibretroDroid::getAspectRatio() {
    float gameAspectRatio = Environment::getInstance().retrieveGameSpecificAspectRatio();
    return gameAspectRatio > 0 ? gameAspectRatio : defaultAspectRatio;
}

void LibretroDroid::refreshAspectRatio() {
    video->updateAspectRatio(getAspectRatio());
}

void LibretroDroid::setRumbleEnabled(bool enabled) {
    rumbleEnabled = enabled;
}

bool LibretroDroid::isRumbleEnabled() const {
    return rumbleEnabled;
}

void LibretroDroid::setFrameSpeed(unsigned int speed) {
    frameSpeed = speed;
    updateAudioSampleRateMultiplier();
}

void LibretroDroid::setAudioEnabled(bool enabled) {
    audioEnabled = enabled;
}

void LibretroDroid::setShaderConfig(ShaderManager::Config shaderConfig) {
    fragmentShaderConfig = std::move(shaderConfig);
    if (video) {
        video->updateShaderType(fragmentShaderConfig);
    }
}

void LibretroDroid::handleVideoRefresh(
    const void *data,
    unsigned int width,
    unsigned int height,
    size_t pitch
) {
    if (video) {
        video->onNewFrame(data, width, height, pitch);

        if (video->rendersInVideoCallback()) {
            auto t = std::chrono::steady_clock::now(); video->renderFrame();
            renderUs += std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now()-t).count(); renderCount++;
        }
    }
}

std::string LibretroDroid::getAudioStats() {
    return audio ? audio->getStats() : std::string("no audio");
}

size_t LibretroDroid::handleAudioCallback(const int16_t *data, size_t frames) {
    if (audio && audioEnabled) {
        audio->write(data, frames);
    }
    return frames;
}

int16_t LibretroDroid::handleSetInputState(
    unsigned int port,
    unsigned int device,
    unsigned int index,
    unsigned int id
) {
    if (input) {
        return input->getInputState(port, device, index, id);
    }
    return 0;
}

uintptr_t LibretroDroid::handleGetCurrentFrameBuffer() {
    if (video) {
        return video->getCurrentFramebuffer();
    }
    return 0;
}

void LibretroDroid::reset() {
    std::lock_guard<std::mutex> lock(coreLock);

    core->retro_reset();
}

std::pair<int8_t*, size_t> LibretroDroid::serializeState() {
    std::lock_guard<std::mutex> lock(coreLock);

    size_t size = core->retro_serialize_size();
    auto data = new int8_t[size];

    core->retro_serialize(data, size);

    return std::pair(data, size);
}

void LibretroDroid::resetCheat() {
    std::lock_guard<std::mutex> lock(coreLock);

    core->retro_cheat_reset();
}

void LibretroDroid::setCheat(unsigned index, bool enabled, const std::string& code) {
    std::lock_guard<std::mutex> lock(coreLock);

    core->retro_cheat_set(index, enabled, Utils::cloneToCString(code));
}

bool LibretroDroid::requiresVideoRefresh() const {
    return dirtyVideo;
}

void LibretroDroid::clearRequiresVideoRefresh() {
    dirtyVideo = false;
}

void LibretroDroid::afterGameLoad() {
    struct retro_system_av_info system_av_info {};
    core->retro_get_system_av_info(&system_av_info);

    fpsSync = std::make_unique<FPSSync>(system_av_info.timing.fps, screenRefreshRate);

    double inputSampleRate = system_av_info.timing.sample_rate * fpsSync->getTimeStretchFactor();

    audio = std::make_unique<Audio>(
        (int32_t) std::lround(inputSampleRate),
        system_av_info.timing.fps,
        preferLowLatencyAudio
    );

    updateAudioSampleRateMultiplier();

    defaultAspectRatio = findDefaultAspectRatio(system_av_info);
}

float LibretroDroid::findDefaultAspectRatio(const retro_system_av_info& system_av_info) {
    float result = system_av_info.geometry.aspect_ratio;
    if (result < 0) {
        result =
            (float) system_av_info.geometry.base_width / (float) system_av_info.geometry.base_height;
    }
    return result;
}

void LibretroDroid::handleRumbleUpdates(const std::function<void(int, float, float)> &handler) {
    if (rumble && rumbleEnabled) {
        rumble->handleRumbleUpdates(handler);
    }
}

void LibretroDroid::setViewport(Rect viewportRect) {
    this->viewportRect = viewportRect;

    if (video != nullptr) {
        video->updateViewportSize(viewportRect);
    }
}

void LibretroDroid::setViewportAlignment(unsigned int viewportAlignment) {
    this-> viewportAlignment = viewportAlignment;

    if (video) {
        this->video->updateViewportAlignment(viewportAlignment);
    }
}

} //namespace libretrodroid

// Zaman Games: one clock reading per frame is all this needs. Intervals above 5 s are a pause, a menu or a
// loading screen, not a slow frame, so they are dropped instead of poisoning the window.
void libretrodroid::LibretroDroid::noteFrameInterval(long long v) {
    if (v <= 0 || v > 5000000LL) return;
    std::lock_guard<std::mutex> lock(frameMutex);
    frameUs[frameUsIdx] = static_cast<unsigned int>(v);
    frameUsIdx = (frameUsIdx + 1) % kFrameWindow;
    if (frameUsCount < kFrameWindow) frameUsCount++;
    sessionUs += v;
    int b = static_cast<int>(sessionUs / kBucketUs);
    if (b >= kBuckets) b = kBuckets - 1;
    FrameBucket &bk = buckets[b];
    bk.n++;
    bk.sumUs += v;
    if (v > bk.maxUs) bk.maxUs = v;
    if (v > 20000LL) bk.over20++;
    if (v > 33333LL) bk.over33++;
    if (b + 1 > bucketCount) bucketCount = b + 1;
}

/** b<index> n=<frames> o20=<frames over 20 ms> o33=<frames over 33.3 ms> sum_us= max_us=, one per 10 seconds. */
std::string libretrodroid::LibretroDroid::getFrameTimeline() {
    std::lock_guard<std::mutex> lock(frameMutex);
    std::string s;
    for (int i = 0; i < bucketCount; i++) {
        const FrameBucket &b = buckets[i];
        if (i) s += ';';
        s += "b" + std::to_string(i) + " n=" + std::to_string(b.n) + " o20=" + std::to_string(b.over20) +
             " o33=" + std::to_string(b.over33) + " sum_us=" + std::to_string(b.sumUs) + " max_us=" + std::to_string(b.maxUs);
    }
    return s;
}

// Cumulative microseconds, read by the existing 5-second stats sampler. No per-frame logging.
// Callback render time can be inside retro_run and is not additive to run_us.
std::string libretrodroid::LibretroDroid::getTimingStats() {
    std::string pacing;
    {
        std::vector<unsigned int> w;
        int cnt;
        {
            std::lock_guard<std::mutex> lock(frameMutex);
            cnt = frameUsCount;
            w.assign(frameUs, frameUs + cnt);
        }
        pacing = " ftime_n=" + std::to_string(cnt);
        if (cnt >= 30) {
            std::sort(w.begin(), w.end());
            auto pct = [&w](double p) { return w[std::min<size_t>(w.size() - 1, static_cast<size_t>(p * w.size()))]; };
            unsigned int p50 = pct(0.50), p95 = pct(0.95), p99 = pct(0.99);
            int jank = 0;
            for (unsigned int v : w) if (static_cast<long long>(v) * 2 > static_cast<long long>(p50) * 3) jank++;
            pacing += " ftime_p50_us=" + std::to_string(p50) + " ftime_p95_us=" + std::to_string(p95) +
                      " ftime_p99_us=" + std::to_string(p99) + " ftime_max_us=" + std::to_string(w.back()) +
                      " jank_pct=" + std::to_string(static_cast<int>(std::lround(100.0 * jank / w.size()))) +
                      " fps_win=" + std::to_string(p50 == 0 ? 0 : static_cast<int>(std::lround(1000000.0 / p50)));
        }
    }
    return "timing_total run_us=" + std::to_string(runUs.load()) + " render_us=" + std::to_string(renderUs.load()) +
        " sync_us=" + std::to_string(syncUs.load()) + " run_max_us=" + std::to_string(runMaxUs.load()) +
        " steps=" + std::to_string(stepCount.load()) + " requested=" + std::to_string(requestedCount.load()) +
        " runs=" + std::to_string(emuFrames.load()) + " renders=" + std::to_string(renderCount.load()) + pacing;
}
