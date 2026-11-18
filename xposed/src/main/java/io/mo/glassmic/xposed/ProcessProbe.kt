package io.mo.glassmic.xposed

import android.os.Environment
import android.os.Process
import android.os.SystemClock
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 注入进程「自证」探针：把当前进程看到的模块状态写进目标 App 自己的媒体目录。
 *
 * 为什么需要它：诊断包里的 hook_status / decisions / timeline 全部经由 GlassMic 的
 * ContentProvider 回传，一旦「模块没被注入」或「目标被包可见性挡住、Provider 查不到」，
 * App 侧收到的就是一片空白，两种原因在导出数据里长得一模一样，无法区分。
 *
 * 这里改成由注入进程自己落盘到 `/sdcard/Android/media/<包名>/glassmic_probe.txt`
 * （目标 App 自己的媒体目录，无需任何存储权限，也不用 Context），内容包含：
 * 进程名/pid、native hook mask、ShadowHook 与 loadLibrary 的失败原因、各条采集路径的
 * 探测计数、Provider 可达性与最终决策。只要文件存在，就说明模块注入成功；
 * 文件里的 mask / provider 字段再进一步区分「注入但未装 hook」与「注入但决策为真实麦」。
 *
 * 写盘在注入进程的后台线程里做，最小间隔 [MIN_FLUSH_INTERVAL_MS]，避免频繁刷 sdcard。
 */
object ProcessProbe {

    private const val FILE_NAME = "glassmic_probe.txt"
    private const val MIN_FLUSH_INTERVAL_MS = 2_000L

    private val fields = ConcurrentHashMap<String, String>()
    private val lock = Any()

    @Volatile private var file: File? = null
    @Volatile private var started = false
    @Volatile private var lastFlushAt = 0L
    @Volatile private var dirty = false
    private var lastText = ""

    /** 在 onModuleLoaded / handleLoadPackage 的最早期调用，之后 set() 才有意义。 */
    fun start(processName: String) {
        if (started) return
        started = true
        val pkg = processName.substringBefore(':').ifBlank { "unknown" }
        fields["module_loaded"] = "1"
        fields["process"] = processName.ifBlank { pkg }
        fields["package"] = pkg
        fields["pid"] = Process.myPid().toString()
        fields["api"] = "101"
        fields["started_at"] = System.currentTimeMillis().toString()
        file = resolveTarget(pkg)
        fields["probe_path"] = file?.absolutePath ?: "UNAVAILABLE"
        flush(force = true)
    }

    /** 记录一个字段；同名覆盖，值未变化时不触发落盘。 */
    fun set(key: String, value: Any?) {
        if (!started || value == null) return
        val text = value.toString()
        if (fields.put(key, text) == text) return
        dirty = true
        flush(force = false)
    }

    fun get(key: String): String? = fields[key]

    /** 只在文件里留一行说明，方便故障时人工确认写入路径。 */
    private fun resolveTarget(pkg: String): File? {
        val roots = ArrayList<File>(3)
        runCatching { roots.add(Environment.getExternalStorageDirectory()) }
        roots.add(File("/storage/emulated/0"))
        roots.add(File("/sdcard"))
        for (root in roots) {
            val dir = File(File(File(root, "Android"), "media"), pkg)
            val usable = dir.isDirectory || runCatching { dir.mkdirs() }.getOrDefault(false)
            if (!usable) continue
            val target = File(dir, FILE_NAME)
            // 目录可写性用一次真实写盘确认，失败就换下一个根目录。
            if (runCatching { target.appendText("") }.isSuccess) return target
        }
        return null
    }

    private fun flush(force: Boolean) {
        val target = file ?: return
        if (!force && !dirty) return
        val now = SystemClock.uptimeMillis()
        if (!force && now - lastFlushAt < MIN_FLUSH_INTERVAL_MS) return
        synchronized(lock) {
            val text = buildString {
                append("# GlassMic in-process probe\n")
                for ((k, v) in fields.toSortedMap()) {
                    append(k).append('=').append(v).append('\n')
                }
                append("updated_at=").append(System.currentTimeMillis()).append('\n')
                append("uptime_ms=").append(now).append('\n')
            }
            if (text == lastText) return
            runCatching {
                val tmp = File(target.parentFile, "$FILE_NAME.tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(target)) {
                    target.writeText(text)
                    tmp.delete()
                }
                lastText = text
                lastFlushAt = now
                dirty = false
            }.onFailure {
                android.util.Log.w("GlassMic-Probe", "write $target failed: ${it.message}")
            }
        }
    }
}
