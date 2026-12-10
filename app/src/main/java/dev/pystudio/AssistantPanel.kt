package dev.pystudio

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.io.File

@Composable fun AssistantPanel(s:Studio){
    val scope=rememberCoroutineScope()
    val folder=s.app.filesDir.resolve("ai-models")
    var model by remember{mutableStateOf(modelCatalog.firstOrNull{it.file==s.prefs.getString("aiModel","")}?:modelCatalog.first())}
    val file=folder.resolve(model.file)
    var installed by remember(file){mutableStateOf(file.length()==model.bytes)}
    var progress by remember{mutableStateOf("")}
    var job by remember{mutableStateOf<Job?>(null)}
    var question by remember(s.root){mutableStateOf(s.aiContext)}
    var answer by remember(s.root){mutableStateOf("")}
    var diff by remember(s.root){mutableStateOf("")}
    var replacement by remember{mutableStateOf("")}
    var original by remember{mutableStateOf("")}
    var source by remember{mutableStateOf<Document?>(null)}
    var license by remember{mutableStateOf(false)}
    fun start(action:suspend ()->Unit){
        if(job?.isActive==true)return
        job=scope.launch{try{action()}catch(e:CancellationException){throw e}catch(e:Exception){progress=e.message.orEmpty()}finally{job=null}}
    }
    fun download(){start{progress="Starting download…";downloadModel(model,file){progress="Downloading · $it%"};installed=true;progress="Ready"}}
    fun ask(action:String){
        val doc=s.active;val text=doc?.text.orEmpty()
        if(action=="Suggest a fix" && (doc==null || text.length>4500)){progress="Open a file of up to 4,500 characters to preview a fix.";return}
        diff="";answer=""
        start{
            progress="Generating on device…"
            val instruction=if(action=="Suggest a fix")"Return the complete corrected file in one fenced code block." else action
            val reply=generate(s.app,file,instruction+"\n"+question.take(3000)+"\n"+text.take(4500)){answer=it}
            answer=reply;progress="Ready"
            if(action=="Suggest a fix" && doc!=null){
                val code=Regex("```[^\n]*\n([\\s\\S]*?)```").find(reply)?.groupValues?.get(1)
                if(code!=null){source=doc;original=text;replacement=code
                    diff=withContext(Dispatchers.IO){python(s.app).getModule("workspace_tools").callAttr("edit_diff",text,code).toString()}
                }
            }
        }
    }
    ScrollPage{
        Label("On-device coding assistant")
        Strip{modelCatalog.forEach{m->FilterChip(model==m,{model=m;s.prefs.edit().putString("aiModel",m.file).apply();progress=""},
            {Text(m.label)},Modifier.padding(end=5.dp),enabled=job==null)}}
        Hint("${model.bytes/1_000_000} MB · Q4_K_M · "+if(model==modelCatalog[2])"Qwen Research license" else "Apache 2.0")
        if(!installed)Button({if(model==modelCatalog[2])license=true else download()},enabled=job==null){Text("Download model")}
        else TextButton({s.confirm("Remove ${model.label} from this device?"){check(file.delete());installed=false}},enabled=job==null){Text("Remove download")}
        Field(question,"Question or traceback"){question=it}
        Hint("Includes up to 4,500 characters from ${s.active?.file?.name?:"the current editor"}.")
        Strip{listOf("Explain","Write a test","Suggest a fix").forEach{action->
            TextButton({ask(action)},enabled=installed && job==null){Text(action)}
        }}
        if(progress.isNotBlank())Hint(progress)
        if(job!=null)TextButton({job?.cancel();progress="Cancelled"}){Text("Stop")}
        if(answer.isNotBlank())SelectionContainer{Text(answer)}
        if(diff.isNotBlank()){Label("Proposed changes");Text(diff,fontFamily=mono)
            Button({s.guard{val doc=requireNotNull(source);require(doc in s.tabs && doc.text==original){"File changed. Generate a new preview."}
                doc.text=replacement;s.save(doc);diff="";s.page=Page.Editor}}){Text("Apply to ${source?.file?.name}")}}
    }
    if(license) AlertDialog(onDismissRequest={license=false},title={Text("Qwen Research license")},
        text={val terms=remember{s.app.assets.open("licenses/qwen-3b.txt").bufferedReader().use{it.readText()}}
            Text(terms,Modifier.verticalScroll(rememberScrollState()))},
        confirmButton={TextButton({license=false;download()}){Text("Accept and download")}},
        dismissButton={TextButton({license=false}){Text("Cancel")}})
}
