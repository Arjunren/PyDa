package dev.pystudio

import androidx.compose.runtime.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import java.io.File
import java.security.MessageDigest
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.*
import org.json.JSONObject

fun pathKey(file:File)=MessageDigest.getInstance("SHA-256").digest(file.absolutePath.toByteArray()).joinToString(""){"%02x".format(it)}
class FileHistory(private val base:File){
    fun versions(file:File)=base.resolve(pathKey(file)).listFiles().orEmpty().filter{it.name.endsWith(".txt")}.sortedByDescending{it.lastModified()}
    fun checkpoint(file:File,previous:String){
        val dir=base.resolve(pathKey(file)).apply{mkdirs()}
        val prior=versions(file)
        if(prior.firstOrNull()?.readText()==previous)return
        File.createTempFile(System.currentTimeMillis().toString(),".txt",dir).writeText(previous)
        prior.drop(29).forEach{it.delete()}
    }
}
@Composable fun HistoryPanel(s:Studio){
    val doc=s.active
    ScrollPage{
        if(doc==null){Hint("Open a text file to inspect its saved versions.");return@ScrollPage}
        Label(doc.file.name)
        var selected by remember(doc){mutableStateOf<File?>(null)}
        val versions=remember(doc,s.revision){s.historyStore.versions(doc.file)}
        if(versions.isEmpty())Hint("A checkpoint is created when an edit is saved. The latest 30 are kept for this file.")
        versions.forEachIndexed{i,v->TextButton({selected=v}){Text("Revision ${versions.size-i} · "+DateFormat.getDateTimeInstance().format(Date(v.lastModified())))}}
        selected?.takeIf{it.exists()}?.let{v->
            val old=remember(v){v.readText()}
            Label("Saved version");Text(old,fontFamily=mono,fontSize=13.sp)
            Label("Current file");Text(doc.text,fontFamily=mono,fontSize=13.sp)
            Button({s.confirm("Restore this version of ${doc.file.name}?"){s.save(doc);doc.text=old;s.save(doc);s.page=Page.Editor}}){Text("Restore version")}
        }
    }
}

@Composable fun ConfigPanel(s:Studio){
    val folder=s.privateProject.resolve("configs").apply{mkdirs()}
    var name by remember(s.root){mutableStateOf("")}
    var target by remember(s.root){mutableStateOf(s.active?.file?.relativeTo(s.root)?.path?:"main.py")}
    var module by remember(s.root){mutableStateOf(false)}
    var args by remember(s.root){mutableStateOf("")}
    var dir by remember(s.root){mutableStateOf(".")}
    var env by remember(s.root){mutableStateOf("{}")}
    fun store():File{
        require(name.isNotBlank() && target.isNotBlank()){"Enter a name and target"}
        val vars=JSONObject(env)
        require(vars.keys().asSequence().all{vars.get(it) is String}){"Environment values must be strings"}
        val f=folder.resolve(pathKey(File(folder,name))+".json")
        f.writeSafe(JSONObject().put("name",name).put("target",target).put("module",module).put("args",args).put("cwd",dir).put("env",vars).toString())
        s.revision++;return f
    }
    ScrollPage{
        Label("Saved in ${s.root.name}")
        val files=remember(folder,s.revision){folder.entries().filter{it.extension=="json"}}
        files.forEach{f->val p=remember(f,s.revision){JSONObject(f.readText())};Strip{
            TextButton({name=p.getString("name");target=p.getString("target");module=p.getBoolean("module");args=p.getString("args");dir=p.getString("cwd");env=p.getJSONObject("env").toString()}){Text(p.getString("name"))}
            TextButton({s.run("launch "+shellArg(f.path))}){Text("Run")}
            TextButton({s.confirm("Delete this configuration?"){check(f.delete());s.revision++}}){Text("Delete")}
        }}
        Field(name,"Configuration name"){name=it}
        Strip{FilterChip(!module,{module=false},{Text("Script")});FilterChip(module,{module=true},{Text("Module")})}
        Field(target,if(module)"Python module" else "Project script"){target=it}
        Field(args,"Arguments"){args=it};Field(dir,"Working directory"){dir=it}
        Field(env,"Environment variables (JSON object)"){env=it}
        Button({s.guard{store();s.message="Configuration saved"}}){Text("Save configuration")}
    }
}

@Composable fun TestPanel(s:Studio){
    val report=s.privateProject.resolve("tests.json")
    val sessions=s.sessions.map{it.status}
    var result by remember(s.root){mutableStateOf<JSONObject?>(null)}
    var session by remember(s.root){mutableStateOf<Terminal?>(null)}
    LaunchedEffect(s.root,sessions){result=withContext(Dispatchers.IO){if(report.exists())JSONObject(report.readText()) else null}}
    fun run(id:String=""){s.run("tests "+shellArg(report.path)+" "+shellArg(id));session=s.terminal;s.page=Page.Tests}
    ScrollPage{
        Label(s.root.name)
        Button({run()},enabled=session?.busy!=true){Text("Run all tests")}
        session?.let{Hint(it.status);if(it.busy)TextButton({it.stop()}){Text("Stop tests")}}
        val data=result
        if(data==null)Hint("Discovers unittest cases in test_*.py files.") else {
            Label("${data.getInt("count")} tests")
            val rows=data.getJSONArray("rows")
            for(i in 0 until rows.length()){
                val row=rows.getJSONObject(i)
                Block{Column(Modifier.padding(10.dp)){
                    Text(row.getString("name"));Hint(row.getString("status"))
                    if(row.has("error"))Hint(row.getString("error").takeLast(1600))
                    Strip{
                        TextButton({run(row.getString("name"))},enabled=session?.busy!=true){Text("Run test")}
                        if(row.has("file"))TextButton({s.guard{
                            s.open(s.root.child(row.getString("file")))
                            s.active?.let{it.cursor=it.text.lineSequence().take(row.getInt("line")-1).sumOf{l->l.length+1}.coerceAtMost(it.text.length)}
                        }}){Text("Open line ${row.getInt("line")}")}
                    }
                }}
            }
        }
    }
}
