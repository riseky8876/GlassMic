#pragma once

#include <cstdint>

namespace glass {

/**
 * 安装 OpenSL ES 录音路径的 hook。
 *
 * 抖音等通过 OpenSL ES 的 buffer-queue 回调采集麦克风（TEOpenSLAudioRecord）。
 * 我们 hook 导出符号 slCreateEngine，再沿 OpenSL ES 稳定 ABI 逐层包装对象 vtable：
 *   slCreateEngine → Object::GetInterface → Engine::CreateAudioRecorder
 *     → Recorder::GetInterface(BufferQueue) → BufferQueue::{RegisterCallback,Enqueue}
 *   → 在录音 buffer-queue 回调里把缓冲覆盖成虚拟音源。
 *
 * 线程安全，重复调用安全。失败不致命（AAudio 路径仍可用）。
 */
bool install_opensl_hook();

/** 位掩码：bit0=slCreateEngine 已 hook, bit1=CreateAudioRecorder 已包装, bit2=bufferqueue 已包装。 */
int opensl_hook_status();

/** 本进程已创建的 OpenSL 录音对象数量。 */
uint64_t opensl_recorder_count();

} // namespace glass
