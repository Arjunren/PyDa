package dev.pystudio

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

private fun Studio.tool(name:String,vararg args:Any)=python(app).getModule("workspace_tools").callAttr(name,*args).toString()
private fun Studio.readyForChanges() {
    require(sessions.none { it.busy }){"Stop active terminal processes first"}
    saveAll()
}
private fun Studio.reloadFiles(){
    tabs.toList().forEach { doc ->
        if(doc.dirty)return@forEach
        if (!doc.file.isFile) tabs.remove(doc)
        else {doc.text=doc.file.readText();doc.saved=doc.text}
    }
    if(active !in tabs) active=tabs.lastOrNull()
    revision++
}
@Composable fun PalettePanel(s:Studio){
    var query by remember { mutableStateOf("") }
    var files by remember(s.root){mutableStateOf(emptyList<File>())}
    LaunchedEffect(s.root,s.revision){files=withContext(Dispatchers.IO){s.root.scan().filter{it.isFile}.toList()}}
    Column(Modifier.fillMaxSize().padding(12.dp)){
        Field(query,"Find commands, projects or files"){query=it}
        LazyColumn{
            items(Page.entries.filter{it!=Page.Palette && it.label.contains(query,true)}){p->
                Tile(p.icon,p.label){s.page=p}
            }
            item{if("Run tests".contains(query,true))Tile(Page.Tests.icon,"Run tests"){
                s.run("tests "+shellArg(s.privateProject.resolve("tests.json").path))
            }}
            items(s.privateProject.resolve("configs").entries().filter{it.extension=="json"}){file->
                val name=remember(file){JSONObject(file.readText()).getString("name")}
                if(name.contains(query,true))Tile(Page.Configs.icon,"Run $name"){s.run("launch "+shellArg(file.path))}
            }
            items(s.store.base.entries().filter{it.isDirectory && it.name.contains(query,true)}){p->
                Tile(Page.Files.icon,p.name,"Project"){s.select(p)}
            }
            items(files.filter{it.relativeTo(s.root).path.contains(query,true)}.take(150)){file->
                Tile(Page.Editor.icon,file.name,file.relativeTo(s.root).path){s.open(file)}
            }
        }
    }
}
@Composable fun ProblemsPanel(s:Studio){
    var rows by remember(s.root){mutableStateOf(JSONArray())}
    var status by remember(s.root){mutableStateOf("Scanning project…")}
    var pass by remember{mutableIntStateOf(0)}
    LaunchedEffect(s.root,pass,s.sessions.map{it.status}){
        val root=s.root; val report=s.privateProject.resolve("tests.json")
        try{s.saveAll();rows=withContext(Dispatchers.IO){JSONArray(s.tool("problems",root.path,report.path))}
            status=if(rows.length()==1)"1 problem" else "${rows.length()} problems"
        }catch(e:Exception){status=e.message.orEmpty()}
    }
    Column(Modifier.padding(12.dp)){
        Strip{Text(status);TextButton({pass++}){Text("Refresh")}}
        LazyColumn{items(rows.length()){i->val issue=rows.getJSONObject(i)
            Block{Text(issue.getString("message"),Modifier.padding(8.dp))
                Strip{
                    val path=issue.getString("file")
                    if(path.isNotBlank())TextButton({s.guard{s.open(s.root.child(path));s.active?.let{d->
                        d.cursor=d.text.lineSequence().take(issue.getInt("line")-1).sumOf{it.length+1}.coerceAtMost(d.text.length)
                    }}}){Text("$path · ${issue.getInt("line")}")}
                    TextButton({s.aiContext=issue.getString("message");s.page=Page.Assistant}){Text("Explain")}
                }}
        }}
    }
}
@Composable fun SnapshotPanel(s:Studio){
    val root=s.root
    val folder=s.privateProject.resolve("snapshots")
    var tree by remember(root){mutableStateOf<File?>(null)}
    var paths by remember(root){mutableStateOf(emptyList<String>())}
    var busy by remember{mutableStateOf(false)}
    fun task(operation:()->String,done:(String)->Unit){
        s.guard{s.readyForChanges();busy=true;s.work({runCatching(operation)}){result->
            busy=false;result.onSuccess(done).onFailure{s.message=it.message.orEmpty()}
        }}
    }
    fun restore(path:String){val saved=tree?:return
        s.confirm(if(path.isEmpty())"Restore all listed changes?" else "Restore $path?"){
            task({s.tool("restore",root.path,saved.path,path)}){s.reloadFiles();tree=null}
        }
    }
    ScrollPage{
        Hint("Snapshots include project files and SQLite data. Git metadata, packages and caches are excluded.")
        Button({s.ask("Snapshot name"){name->task({s.tool("snapshot",root.path,folder.path,name)}){s.revision++}}},enabled=!busy){Text("Create snapshot")}
        val snaps=remember(root,s.revision){folder.entries().filter{it.resolve("name").isFile()}.sortedByDescending{it.lastModified()}}
        snaps.forEach{dir->TextButton({val saved=dir.resolve("files");task({s.tool("changes",root.path,saved.path)}){tree=saved;paths=JSONArray(it).strings()}},enabled=!busy){Text(dir.resolve("name").readText())}}
        if(tree!=null){Label("Changed files · ${paths.size}");if(paths.isNotEmpty()){
            Button({restore("")},enabled=!busy){Text("Restore project")}
            paths.forEach{path->TextButton({restore(path)},enabled=!busy){Text("Restore $path")}}
        }}
    }
}
@Composable fun RenamePanel(s:Studio){
    val doc=s.active
    var name by remember(doc){mutableStateOf("")}
    var preview by remember(name,doc){mutableStateOf<JSONObject?>(null)}
    var busy by remember{mutableStateOf(false)}
    fun run(apply:Boolean){if(doc==null)return
        s.guard{s.readyForChanges();val root=s.root;val offset=doc.cursor;val target=name;val hash=if(apply)preview!!.getString("hash") else ""
            busy=true;s.work({runCatching{JSONObject(s.tool("refactor",root.path,doc.file.relativeTo(root).path,offset,target,hash))}}){res->
                busy=false;res.onSuccess{if(apply){s.reloadFiles();preview=null;s.message="Rename applied"}else preview=it}.onFailure{s.message=it.message.orEmpty()}
            }}
    }
    ScrollPage{Hint("Place the editor cursor on a Python symbol, then preview its project-wide references.")
        doc?.let{Text(it.file.name)};Field(name,"New symbol name"){name=it}
        Button({run(false)},enabled=!busy && doc?.file?.extension=="py" && name.isNotBlank()){Text("Preview rename")}
        preview?.let{Text(it.getString("diff"),fontFamily=mono);Button({run(true)},enabled=!busy){Text("Apply rename")}}
    }
}
