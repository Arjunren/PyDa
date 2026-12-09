package dev.pystudio

import android.content.Context
import android.os.Build
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.json.JSONArray
import org.json.JSONObject
import kotlin.concurrent.thread

data class RuntimeSpec(val release: String, val abi: String, val description: JSONObject) {
    val version = release.substringBefore('-')
    val minor = version.substringBeforeLast('.')
    val packageFolder = ".packages/cp" + minor.replace(".", "")
    val downloadSize = listOf(abi, "stdlib-pyc").sumOf {
        description.getJSONObject("files").getJSONObject(it).getLong("bytes")
    }
}

class RuntimeStore(private val context: Context) {
    val base = context.filesDir.resolve("runtimes")
    val catalog: List<RuntimeSpec> by lazy {
        val entries = context.assets.open("runtimes.json").bufferedReader().use { JSONArray(it.readText()) }
        (0 until entries.length()).mapNotNull { index ->
            val item = entries.getJSONObject(index)
            val abi = Build.SUPPORTED_ABIS.firstOrNull { item.getJSONObject("files").has(it) }
            if (abi == null || Build.VERSION.SDK_INT < item.getInt("minApi")) null
            else RuntimeSpec(item.getString("release"), abi, item)
        }
    }
    fun installed(spec: RuntimeSpec) = base.resolve(spec.release).resolve("integrity.json").isFile
    fun install(spec: RuntimeSpec, offline: File? = null) {
        python(context).getModule("distributions").callAttr("install",base.path,spec.description.toString(),
            spec.abi,offline?.path.orEmpty())
    }
    fun verify(spec: RuntimeSpec) = python(context).getModule("distributions")
        .callAttr("verify",base.path,spec.release).toString()

    // A separate private worker service owns this child. The native launcher
    // also asks the kernel to terminate it if the worker dies unexpectedly.
    fun execute(release: String, project: File, command: String, channel: Bridge): Int {
        val spec = catalog.single { it.release == release }
        require(installed(spec)) { "Install Python ${spec.version} in Settings" }
        val runtime = base.resolve(release)
        val build = context.packageManager.getPackageInfo(context.packageName,0).lastUpdateTime
        val commands = context.cacheDir.resolve("runtime-commands/$build").apply { mkdirs() }
        for (asset in listOf("runner.py", "packages.py", "devtools.py", "pip.whl")) {
            val destination=commands.resolve(asset)
            if(destination.exists())continue
            val stage=File.createTempFile("asset-", ".tmp", commands)
            try {
                context.assets.open("commands/$asset").use { source ->
                    stage.outputStream().use { source.copyTo(it) }
                }
                Files.move(stage.toPath(),destination.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            } finally {
                stage.delete()
            }
        }
        val launcher = File(context.applicationInfo.nativeLibraryDir,"libpystudio_main.so")
        val builder = ProcessBuilder(launcher.path, runtime.resolve("lib/libpython${spec.minor}.so").path,
            "-u", commands.resolve("runner.py").path, project.absolutePath, command)
            .directory(project).redirectErrorStream(true)
        builder.environment().apply {
            put("PYSTUDIO_PARENT_PID", android.os.Process.myPid().toString())
            put("PYSTUDIO_PACKAGES", spec.packageFolder)
            put("PYTHONHOME", runtime.path)
            put("PYTHONPATH", commands.resolve("pip.whl").path)
            put("PYTHONDONTWRITEBYTECODE", "1")
            put("LD_LIBRARY_PATH", runtime.resolve("lib").path)
            put("TMPDIR", context.cacheDir.path)
            put("HOME", context.filesDir.path)
        }
        val child = builder.start()
        val input = thread(name="python-stdin", isDaemon=true) {
            try {
                child.outputStream.bufferedWriter().use { writer ->
                    while (!Thread.currentThread().isInterrupted) {
                        writer.write(channel.input.take())
                        writer.flush()
                    }
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (_: java.io.IOException) { /* Child closed stdin. */ }
        }
        try {
            child.inputStream.bufferedReader().use { reader ->
                val buffer = CharArray(4096)
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    channel.emit(String(buffer, 0, count), false)
                }
            }
            return child.waitFor()
        } finally {
            input.interrupt()
            child.destroyForcibly()
        }
    }
}
