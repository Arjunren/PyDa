package dev.pystudio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import java.io.File
import org.json.JSONObject

import androidx.compose.foundation.text.selection.SelectionContainer
import org.json.JSONArray

@Composable fun Settings(s:Studio) {
    ScrollPage {
        Label("Environment")
        Environments(s)
        Block {
            Tile(Page.Packages.icon,"Project packages"){s.page=Page.Packages}
        }
        Label("Appearance")
        Block {
            Tile(Icons.Outlined.DarkMode,"Theme",if(s.dark)"Dark" else "Light"){s.dark=!s.dark;s.settings()}
            Tile(Icons.Outlined.WrapText,"Word wrap",if(s.wrap)"On" else "Off"){s.wrap=!s.wrap;s.settings()}
            Column(Modifier.padding(14.dp)){
                Text("Editor font · ${s.font} sp",fontFamily=mono)
                Slider(s.font.toFloat(),{s.font=it.toInt()},valueRange=10f..26f,steps=15,onValueChangeFinished={s.settings()})
                Text("Indentation")
                Strip {
                    listOf("  ","    ","        ","\t").forEach {u->
                        FilterChip(s.indent==u,{s.indent=u;s.settings()},{Text(if(u=="\t")"Tab" else "${u.length} sp")},Modifier.padding(end=5.dp))
                    }
                }
            }
        }
        Label("Workspace")
        Credit()
        Block {
            Tile(Page.Tools.icon,"Developer tools"){s.page=Page.Tools}
            Tile(Page.Cloud.icon,"Cloud connections"){s.page=Page.Cloud}
        }
        Hint("Ctrl+S saves · F5 runs Python · Tab inserts indentation. Only run trusted code. Scripts share app permissions and can access all projects.")
    }
}
@Composable fun Packages(s:Studio) {
    var name by remember {mutableStateOf("")}
    var packages by remember {mutableStateOf(JSONArray())}
    var refresh by remember {mutableIntStateOf(0)}
    val wheel=importFile(s,s.root){f->
        require(f.extension=="whl"){"Select a .whl file"}
        s.run("pip install --no-index --find-links . "+shellArg(f.name))
    }
    LaunchedEffect(refresh,s.root,s.sessions.map{it.status}){
        packages=withContext(Dispatchers.IO){runCatching{
            val folder=s.runtimes.catalog.find{it.release==s.selectedRuntime}?.packageFolder ?: ".packages"
            JSONArray(python(s.app).getModule("packages").callAttr("installed",s.root.path,folder).toString())
        }.getOrDefault(JSONArray())}
    }
    ScrollPage {
        Label("Environment · ${s.root.name}")
        Block {Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(s.projectRuntime,fontWeight=FontWeight.Bold)
            Hint("Install compatible wheels only. Source builds and desktop native libraries are unsupported. Install logs appear in the terminal.")
            Field(name,"Package name or version pin"){name=it}
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Button({s.run("pip install "+shellArg(name.trim()))},enabled=name.isNotBlank()){Text("Install")}
                OutlinedButton(wheel){Text("Offline wheel")}
            }
        }}
        Strip {
            TextButton({s.run("pip install -r requirements.txt")}){Text("Install requirements")}
            TextButton({s.confirm("Replace requirements.txt with installed versions?"){
                val req=s.tabs.find{it.file==s.root.resolve("requirements.txt")}
                if(req!=null)s.close(req)
                s.run("pip freeze")
            }}){Text("Freeze")}
            Action(Icons.Outlined.Refresh,"Refresh packages"){refresh++}
        }
        Label("Installed · ${packages.length()}")
        if(packages.length()==0)Hint("No project packages installed. The Python standard library is included.")
        for(i in 0 until packages.length()){
            val pair=packages.getJSONArray(i)
            val pkg=pair.getString(0)
            if(pkg.contains(name.substringBefore('='),true)) Block{
                Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){Text(pkg);Hint(pair.getString(1))}
                    TextButton({s.run("pip install --upgrade "+shellArg(pkg))}){Text("Upgrade")}
                    Action(Icons.Outlined.Delete,"Uninstall"){s.confirm("Uninstall $pkg?"){s.run("pip uninstall "+shellArg(pkg))}}
                }
            }
        }
    }
}
@Composable fun Utilities(s:Studio) {
    var input by remember {mutableStateOf(s.active?.text.orEmpty())}
    var result by remember {mutableStateOf("")}
    var pattern by remember {mutableStateOf("")}
    var grid by remember {mutableStateOf(JSONArray())}
    var sizes by remember {mutableStateOf(listOf<File>())}
    LaunchedEffect(s.root){sizes=withContext(Dispatchers.IO){s.root.scan().sortedByDescending{it.length()}.take(10).toList()}}
    ScrollPage {
        Label(s.active?.file?.name?:"Scratch input")
        OutlinedTextField(input,{input=it},Modifier.fillMaxWidth().height(160.dp),textStyle=LocalTextStyle.current.copy(fontFamily=mono))
        Field(pattern,"Regular expression"){pattern=it}
        Strip {
            listOf("JSON","CSV","SQL","Regex").forEach{ op->
                TextButton({s.work({python(s.app).getModule("assist").callAttr("utility",op,input,pattern).toString()}){
                    grid=if(op=="CSV")JSONArray(it) else JSONArray()
                    result=if(op=="CSV")"" else it
                }}){Text(op)}
            }
        }
        if(grid.length()>0)Grid(grid.getJSONArray(0).strings(),JSONArray().apply{for(i in 1 until grid.length())put(grid.getJSONArray(i))},Modifier.height(260.dp))
        if(result.isNotBlank()){
            SelectionContainer{Text(result,fontFamily=mono,fontSize=13.sp)}
            val doc=s.active
            if(doc!=null)OutlinedButton({s.confirm("Replace ${doc.file.name} with this output?"){doc.text=result;s.page=Page.Editor}}){Text("Apply to editor")}
        }
        ToolExtras(s,input)
        Label("Local HTTP server")
        Block{Tile(Icons.Outlined.Language,"Serve project on 127.0.0.1:8000","Stop from its terminal session"){s.run("python -m http.server 8000 --bind 127.0.0.1")}}
        Label("Largest project files")
        sizes.forEach{file->Hint("${android.text.format.Formatter.formatFileSize(s.app,file.length())}    ${file.relativeTo(s.root)}")}
    }
}
