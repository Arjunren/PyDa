package dev.pystudio

import android.app.Service
import android.content.*
import android.os.*
import androidx.compose.runtime.*
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

@Synchronized fun python(context: Context): Python {
    if (!Python.isStarted()) Python.start(AndroidPlatform(context.applicationContext))
    return Python.getInstance()
}

private const val RUN = 1
private const val INPUT = 2
private const val OUTPUT = 3
private const val END = 4
private const val STOP = 5
private fun packet(type: Int, text: String = "", code: Int = 0) =
    Message.obtain(null, type, code, 0).apply { data = Bundle().apply { putString("text", text) } }

class Bridge(private val sink: Messenger) {
    val input = LinkedBlockingQueue<String>()
    private val pending = StringBuilder()
    @Synchronized fun emit(text: String, error: Boolean) {
        pending.append(text)
        if (pending.length > 64000) pending.delete(0, pending.length - 64000)
    }
    @Synchronized fun flush() {
        if (pending.isNotEmpty()) {
            sink.send(packet(OUTPUT, pending.toString()))
            pending.clear()
        }
    }
    fun readLine(): String {
        flush()
        return input.take()
    }
}

abstract class PythonWorker : Service() {
    private var bridge: Bridge? = null
    private val handler = Handler(Looper.getMainLooper()) { msg ->
        when (msg.what) {
            RUN -> {
                val sink = msg.replyTo
                val root = msg.data.getString("root")!!
                val command = msg.data.getString("text")!!
                val release = msg.data.getString("runtime").orEmpty()
                val gitToken = msg.data.getString("gitToken")
                val gitAccount = msg.data.getString("gitAccount").orEmpty()
                val channel = Bridge(sink)
                bridge = channel
                sink.binder.linkToDeath({ die() }, 0)
                thread {
                    val status = try {
                        if (gitToken != null) {
                            val result=python(this).getModule("gittools").callAttr("terminal",root,command,
                                gitToken,gitAccount)
                            channel.emit(result.toString()+"\n",false)
                            0
                        } else if (release.isEmpty()) python(this).getModule("runner").callAttr("execute", root, command, channel).toInt()
                        else RuntimeStore(this).execute(release,File(root),command,channel)
                    } catch (e: Throwable) {
                        channel.emit("\n${e.message}\n", true)
                        1
                    }
                    channel.flush()
                    sink.send(packet(END, code = status))
                }
                pump()
            }
            INPUT -> bridge?.input?.offer(msg.data.getString("text")!!)
            STOP -> die()
        }
        true
    }
    private fun pump() {
        try { bridge?.flush() } catch (_: RemoteException) { die() }
        handler.postDelayed({ pump() }, 55)
    }
    private fun die() = android.os.Process.killProcess(android.os.Process.myPid())
    override fun onBind(intent: Intent): IBinder = Messenger(handler).binder
    override fun onUnbind(intent: Intent): Boolean { die(); return false }
}
class Worker1 : PythonWorker()
class Worker2 : PythonWorker()
class Worker3 : PythonWorker()
class Worker4 : PythonWorker()
class Worker5 : PythonWorker()

val slots = listOf(Worker1::class.java, Worker2::class.java, Worker3::class.java,
    Worker4::class.java, Worker5::class.java)

class Terminal(private val context: Context, val index: Int) {
    var title by mutableStateOf("Terminal ${index + 1}")
    var output by mutableStateOf("")
    var draft by mutableStateOf("")
    var status by mutableStateOf("Ready")
    var busy by mutableStateOf(false)
    val history = mutableStateListOf<String>()
    private var connection: ServiceConnection? = null
    private var worker: Messenger? = null
    private fun append(text: String) { output = (output + text).takeLast(100000) }
    fun stop(reason: String = "Stopped") {
        val bound = connection ?: return
        connection = null
        runCatching { worker?.send(packet(STOP)) }
        runCatching { context.unbindService(bound) }
        worker = null
        busy = false
        status = reason
        append("\n[$reason]\n")
    }
    fun send(root: File, command: String, token:String="", account:String="") {
        val git = command.trimStart().substringBefore(' ')=="git"
        if(!busy && git && (Regex("github_pat_|gh[pousr]_").containsMatchIn(command) || "@" in command && "://" in command)){
            append("Enter credentials in the GitHub panel.\n");return
        }
        if (busy) {
            if (worker == null) return
            append(command + "\n")
            try { worker?.send(packet(INPUT, command + "\n")) }
            catch (_: RemoteException) { stop("Disconnected") }
            return
        }
        if (command.isBlank()) return
        history.add(0, command)
        if (history.size > 50) history.removeAt(50)
        append("› $command\n")
        busy = true
        status = "Starting"
        val bound = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                if (connection !== this) return
                val current = this
                val receiver = Messenger(Handler(Looper.getMainLooper()) { m ->
                    if (connection === current) when (m.what) {
                        OUTPUT -> append(m.data.getString("text").orEmpty())
                        END -> stop("Exit ${m.arg1}")
                    }
                    true
                })
                worker = Messenger(binder)
                status = "Running"
                try {
                    worker!!.send(packet(RUN, command).apply {
                        replyTo = receiver
                        data.putString("root", root.path)
                        if(git){data.putString("gitToken",token);data.putString("gitAccount",account)}
                        data.putString("runtime",context.getSharedPreferences("studio",Context.MODE_PRIVATE)
                            .getString("runtime:" + root.path,""))
                    })
                } catch (_: RemoteException) { stop("Could not start Python") }
            }
            override fun onServiceDisconnected(name: ComponentName) {
                if (connection === this) stop("Process ended")
            }
            override fun onBindingDied(name: ComponentName) = onServiceDisconnected(name)
        }
        connection = bound
        try {
            if (!context.bindService(Intent(context, slots[index]), bound, Context.BIND_AUTO_CREATE))
                stop("Service unavailable")
        } catch (e: Exception) { stop(e.message ?: "Binding failed") }
    }
}
