#include "glass_hook_loader.h"
#include "glass_log.h"

#include <dlfcn.h>

#include <atomic>
#include <mutex>

namespace glass {

namespace {

constexpr const char* kCaptureLibs[] = {
    "libaaudio.so",
    "libOpenSLES.so",
    "libaudioclient.so",
};
constexpr int kCaptureLibCount = 3;

std::atomic<int> g_preload_mask{-1};

int load_all_once() {
    int mask = 0;
    for (int i = 0; i < kCaptureLibCount; ++i) {
        const char* name = kCaptureLibs[i];
        // 已经载入时 RTLD_NOLOAD 只是取回句柄，不会增加引用计数以外的影响。
        void* handle = ::dlopen(name, RTLD_NOW | RTLD_NOLOAD);
        if (!handle) {
            handle = ::dlopen(name, RTLD_NOW);
        }
        if (handle) {
            mask |= 1 << i;
        } else {
            const char* err = ::dlerror();
            LOGW("preload %s failed: %s", name, err ? err : "?");
        }
    }
    LOGI("preload capture libraries mask=0x%x", mask);
    return mask;
}

} // namespace

int preload_capture_libraries() {
    static std::once_flag once;
    std::call_once(once, [] { g_preload_mask.store(load_all_once()); });
    return g_preload_mask.load();
}

int preload_mask() {
    return g_preload_mask.load();
}

} // namespace glass
