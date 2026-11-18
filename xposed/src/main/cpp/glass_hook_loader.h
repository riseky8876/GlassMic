#pragma once

namespace glass {

/**
 * 提前把录音相关的系统库载入当前进程，再安装 inline hook。
 *
 * 目标 App 的原生库（如 Roblox 的 FMOD）通常在 Application 启动之后才 dlopen
 * libaaudio.so / libOpenSLES.so。shadowhook 按库名找符号时依赖这些库已经在进程里，
 * 一旦时机不对 hook 就装不上，表现为模块在目标 App 里完全不工作。
 *
 * 这些都是公开 NDK 库，提前 dlopen 没有副作用；句柄一直持有，不 dlclose。
 * 重复调用安全。
 *
 * @return 位掩码：bit0=libaaudio.so, bit1=libOpenSLES.so, bit2=libaudioclient.so
 */
int preload_capture_libraries();

/** 最近一次 preload_capture_libraries() 的结果，不触发加载。 */
int preload_mask();

} // namespace glass
