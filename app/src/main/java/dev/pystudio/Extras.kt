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

import android.text.Html
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.text.selection.SelectionContainer
import java.net.URI

@Composable fun ToolExtras(s:Studio,input:String) {
    var preview by remember {mutableStateOf("")}
    var url by remember {mutableStateOf("")}
    var result by remember {mutableStateOf("")}
    var response by remember {mutableStateOf("")}
    var identity by remember {mutableStateOf("")}
    val root=s.root
    fun git(action:String,value:String="",target:File=root) = s.guard {
        s.saveAll()
        val author=identity
        result="Working…"
        s.work({runCatching{
            python(s.app).getModule("gittools").callAttr("command",target.path,action,value,author).toString()
        }}){out->
            result=out.getOrElse{it.message.orEmpty()}
            if(action=="Clone" && out.isSuccess)s.select(target)
        }
    }
    Label("Markdown")
    Block {
        Tile(Icons.Outlined.Article,"Preview scratch input","Rendered locally"){
            s.work({python(s.app).getModule("markdown").callAttr("markdown",input).toString()}){preview=it}
        }
        if(preview.isNotEmpty()){
            val fg=colors.onSurface.toArgb()
            AndroidView(factory={TextView(it)},modifier=Modifier.fillMaxWidth().padding(14.dp),update={
                it.setTextColor(fg);it.text=Html.fromHtml(preview,Html.FROM_HTML_MODE_COMPACT)
            })
        }
    }
    Label("Git · ${root.name}")
    Field(identity,"Commit identity · Name <email>"){identity=it}
    Strip {
        TextButton({git("Init")}){Text("Init")}
        TextButton({git("Status")}){Text("Status")}
        val doc=s.active
        if(doc!=null)TextButton({git("Stage",doc.file.relativeTo(root).path)}){Text("Stage ${doc.file.name}")}
        TextButton({s.ask("Commit staged changes"){git("Commit",it)}}){Text("Commit")}
        TextButton({git("History")}){Text("History")}
        TextButton({s.ask("Public Git HTTPS URL"){address->
            s.ask("New project directory"){name->
                require('/' !in name && '\\' !in name)
                git("Clone",address,s.store.base.fresh(name))
            }
        }}){Text("Clone")}
    }
    if(result.isNotEmpty())SelectionContainer{Text(result,fontFamily=mono,fontSize=13.sp)}
    Label("HTTPS request tester")
    Field(url,"https://"){url=it}
    fun send(post:Boolean){
        val target=url
        response="Connecting…"
        s.work({runCatching{
            require(URI(target).scheme=="https"){"Only HTTPS endpoints supported"}
            https(target,if(post)"POST" else "GET",body=if(post)input else null).text
        }}){response=it.getOrElse{e->e.message.orEmpty()}}
    }
    Strip {
        TextButton({send(false)}){Text("GET")}
        TextButton({s.confirm("POST scratch input to $url?"){send(true)}}){Text("POST JSON")}
    }
    if(response.isNotEmpty())SelectionContainer{Text(response.take(18000),fontFamily=mono,fontSize=13.sp)}
    Label("Editor extensions")
    Hint("Put trusted Python scripts in .pyda/extensions. Run one to pass the active file path as sys.argv[1]. Extensions have the same permissions as your scripts.")
    listOf(".pyda/extensions",".pystudio/extensions").flatMap { root.resolve(it).entries() }.filter{it.extension=="py"}.forEach{script->
        Tile(Icons.Outlined.Extension,script.name){
            val file=s.active?.file?.relativeTo(root)?.path.orEmpty()
            s.confirm("Run ${script.name} on $file?"){
                s.run("python "+shellArg(script.relativeTo(root).path)+" "+shellArg(file))
            }
        }
    }
}
