package dev.pystudio

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File

@Composable fun Environments(s: Studio) {
    val store = s.runtimes
    val current = s.selectedRuntime
    var busy by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    fun change(spec: RuntimeSpec?) {
        s.selectedRuntime = spec?.release.orEmpty()
        s.prefs.edit().putString("runtime:" + s.root.path, s.selectedRuntime).apply()
        s.message = "New commands will use " + s.projectRuntime
    }
    fun task(operation: () -> String) {
        if (busy) return
        busy = true
        s.work({ runCatching(operation) }) { result ->
            busy = false
            refresh++
            s.message = result.getOrElse { it.message.orEmpty() }
        }
    }
    Block {
        Text("Python for ${s.root.name}",Modifier.padding(14.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal=14.dp),horizontalArrangement=Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) { Text(s.runtime); Hint("Included with PyDev") }
            RadioButton(current.isEmpty(),{change(null)})
        }
        for (spec in store.catalog) {
            val ready = remember(refresh,spec) { store.installed(spec) }
            HorizontalDivider()
            Column(Modifier.padding(horizontal=14.dp,vertical=8.dp)) {
                Row {
                    Column(Modifier.weight(1f)) {
                        Text("Python " + spec.version)
                        Hint(spec.abi + " · " + if (ready) "Installed" else
                            android.text.format.Formatter.formatShortFileSize(s.app,spec.downloadSize))
                    }
                    if (ready) RadioButton(current==spec.release,{change(spec)})
                }
                Strip {
                    if (ready) {
                        TextButton({task {store.verify(spec)}}, enabled=!busy){Text("Verify")}
                        TextButton({s.confirm("Remove Python ${spec.version} from this device?"){
                            require(s.sessions.none { it.busy }){"Stop your sessions before removing a runtime"}
                            val users=s.prefs.all.filter { (k,v) -> k.startsWith("runtime:") && v==spec.release &&
                                File(k.removePrefix("runtime:")).exists() }
                            require(users.isEmpty()){"Select another runtime for "+users.keys.joinToString {File(it.removePrefix("runtime:")).name}}
                            task {check(store.base.resolve(spec.release).deleteRecursively());"Runtime removed"}
                        }},enabled=!busy){Text("Remove")}
                    } else {
                        TextButton({task{store.install(spec);"Installed Python ${spec.version}"}},enabled=!busy){Text("Download")}
                        TextButton({s.ask("Project folder containing both runtime ZIPs","."){
                            val input=if(it==".")s.root else s.root.child(it)
                            task {store.install(spec,input);"Installed Python ${spec.version}"}
                        }},enabled=!busy){Text("Install offline")}
                    }
                }
            }
        }
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        Hint("Runtime downloads are checked against the app's SHA-256 catalog. Each Python version uses its own project packages.",Modifier.padding(14.dp))
    }
}
