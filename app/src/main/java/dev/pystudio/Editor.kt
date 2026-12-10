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

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.selection.SelectionContainer

@Composable fun NativeCode(s:Studio,text:String,sql:Boolean,modifier:Modifier,caret:Int=0,line:Int=0,
                           points:List<Int> = emptyList(),select:(Int)->Unit={},ready:(CodeView)->Unit={},
                           run:()->Unit={},change:(String)->Unit) {
    val ink=colors.onSurface.toArgb()
    val accent=colors.primary.toArgb()
    AndroidView(factory={c->CodeView(c,sql).apply{
        load(text,caret)
        ready(this)
    }},modifier=modifier,update={v->
        v.edited=change;v.selected=select;v.runScript=run;v.save={s.guard{s.saveAll();s.message="Saved"}}
        if(v.text.toString()!=text)v.load(text)
        v.setTextColor(ink)
        v.highlightColor=accent and 0x55ffffff
        v.unit=s.indent
        if(v.dark!=s.dark || v.errorLine!=line){v.dark=s.dark;v.errorLine=line;v.schedule()}
        v.points=points
        v.textSize=s.font.toFloat()
        v.setHorizontallyScrolling(!s.wrap)
        v.invalidate()
    })
}

@Composable fun Editor(s:Studio) {
    val wide=LocalConfiguration.current.screenWidthDp>=740
    var showFiles by remember {mutableStateOf(wide)}
    Row(Modifier.fillMaxSize()){
        if(showFiles && wide) Box(Modifier.width(265.dp).fillMaxHeight().background(colors.surface)){Explorer(s,true)}
        Column(Modifier.weight(1f)){
            Strip {
                Action(Page.Files.icon,"Toggle explorer"){if(wide)showFiles=!showFiles else s.page=Page.Files}
                s.tabs.forEach { d->
                    Surface(color=if(d==s.active)colors.surfaceVariant else Color.Transparent,
                        shape=RoundedCornerShape(topStart=9.dp,topEnd=9.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text((if(d.dirty)"• " else "")+d.file.name,Modifier.clickable{s.active=d}.padding(10.dp),
                                color=if(d==s.active)colors.primary else colors.onSurfaceVariant,fontSize=14.sp)
                            Action(Icons.Outlined.Close,"Close ${d.file.name}"){s.guard{s.close(d)}}
                        }
                    }
                }
                Action(Icons.Outlined.Add,"New file"){s.newFile(s.root)}
            }
            val doc=s.active
            if(doc==null) {
                ScrollPage {
                    Label("Start editing")
                    Block{
                        Tile(Icons.Outlined.NoteAdd,"Create file"){s.newFile(s.root)}
                        Tile(Page.Files.icon,"Explore ${s.root.name}"){s.page=Page.Files}
                        s.root.entries().filter{it.extension=="py"}.forEach{f->Tile(Page.Editor.icon,f.name){s.open(f)}}
                    }
                }
            } else key(doc) { Editing(s,doc) }
        }
    }
}
@Composable private fun ColumnScope.Editing(s:Studio,d:Document) {
    var view by remember {mutableStateOf<CodeView?>(null)}
    var cursor by remember {mutableIntStateOf(d.cursor)}
    var diagnostic by remember {mutableStateOf(JSONObject())}
    var find by remember {mutableStateOf(false)}
    var needle by remember {mutableStateOf("")}
    var replacement by remember {mutableStateOf("")}
    var overview by remember {mutableStateOf(false)}
    var structure by remember {mutableStateOf<JSONObject?>(null)}
    val py=d.file.extension=="py"
    val sql=d.file.extension=="sql"
    val snapshot=d.text
    val before=snapshot.take(cursor.coerceIn(0,snapshot.length))
    val number=before.count{it=='\n'}+1
    structure?.let { info ->
        FoldedSource(d,info,{structure=null}) {line->
            val offset=snapshot.lineSequence().take(line).sumOf{it.length+1}
            view?.setSelection(offset.coerceAtMost(snapshot.length))
            structure=null
        }
    }
    fun launch(debug:Boolean=false){
        val path=shellArg(d.file.relativeTo(s.root).path)
        s.run(if(debug)"debug $path "+d.breaks.joinToString(" ") else "python $path",true)
    }
    LaunchedEffect(snapshot,cursor){
        if(py && snapshot.length<120000) {
            delay(360)
            diagnostic=withContext(Dispatchers.IO){runCatching{
                JSONObject(python(s.app).getModule("assist").callAttr("analyze",snapshot,before.takeLast(500)).toString())
            }.getOrDefault(JSONObject())}
        }
    }
    LaunchedEffect(snapshot){delay(900);s.guard{s.save(d)}}
    Strip {
        Action(Icons.Outlined.Save,"Save"){s.guard{s.save(d);s.message="Saved ${d.file.name}"}}
        Action(Icons.Outlined.Undo,"Undo"){view?.onTextContextMenuItem(android.R.id.undo)}
        Action(Icons.Outlined.Redo,"Redo"){view?.onTextContextMenuItem(android.R.id.redo)}
        Action(Icons.Outlined.Search,"Find and replace"){find=!find}
        Action(Icons.Outlined.List,"Outline"){overview=!overview}
        Action(Page.Terminal.icon,"Toggle terminal"){s.panel=!s.panel}
        if(py) {
            Action(Icons.Outlined.UnfoldLess,"Fold code and find definition"){
                s.work({JSONObject(python(s.app).getModule("language").callAttr("inspect_document",
                    d.file.toURI().toString(),snapshot,number-1,before.substringAfterLast('\n').length).toString())}){
                    if(d.text==snapshot)structure=it
                }
            }
            Action(Icons.Outlined.AutoFixHigh,"Format Python"){
                val unit=s.indent
                s.work({python(s.app).getModule("assist").callAttr("format_code",snapshot,unit).toString()}){
                    if(d.text==snapshot) {view?.text?.replace(0,snapshot.length,it);d.text=it}
                }
            }
            Action(Page.Assistant.icon,"Ask about selected code"){
                val start=view?.selectionStart?:0
                val end=view?.selectionEnd?:start
                s.aiContext=if(start>=0 && end>start)"Explain this code:\n"+snapshot.substring(start,end).take(3000) else ""
                s.page=Page.Assistant
            }
            Action(Icons.Outlined.Adjust,"Toggle breakpoint"){
                if(!d.breaks.remove(number))d.breaks.add(number)
            }
            Action(Icons.Outlined.BugReport,"Debug"){launch(true)}
        }
        Action(Page.Tools.icon,"Developer tools"){s.page=Page.Tools}
    }
    if(find) Strip {
        Field(needle,"Find",Modifier.width(132.dp)){needle=it}
        Field(replacement,"Replace",Modifier.width(132.dp)){replacement=it}
        TextButton({
            if(needle.isNotEmpty()){
                val i=snapshot.indexOf(needle,cursor).let{if(it<0)snapshot.indexOf(needle) else it}
                if(i>=0)view?.setSelection(i,i+needle.length) else s.message="No matches"
            }
        }){Text("Next")}
        TextButton({if(needle.isNotEmpty())view?.text?.replace(0,snapshot.length,snapshot.replace(needle,replacement))}){Text("All")}
    }
    if(overview) Strip {
        snapshot.lineSequence().filter{it.trimStart().let{t->t.startsWith("def ")||t.startsWith("class ")}}.take(80).forEach{line->
            TextButton({view?.setSelection(snapshot.indexOf(line));overview=false}){Text(line.trim().substringBefore('('))}
        }
        TextButton({view?.setSelection(0);overview=false}){Text("Top")}
        TextButton({view?.setSelection(snapshot.length);overview=false}){Text("End")}
    }
    Box(Modifier.weight(1f).fillMaxWidth().background(colors.surface)){
        NativeCode(s,snapshot,sql,Modifier.fillMaxSize(),d.cursor,diagnostic.optInt("line"),d.breaks.toList(),
            {cursor=it;d.cursor=it},{view=it},{if(py)launch()}){d.text=it}
        if(py) SmallFloatingActionButton({launch()},Modifier.align(Alignment.BottomEnd).padding(10.dp),
            containerColor=colors.secondary,contentColor=colors.background){Icon(Icons.Outlined.PlayArrow,"Run Python")}
    }
    val error=diagnostic.optInt("line")
    if(error>0) Text("Line $error · "+diagnostic.optString("message"),color=colors.error,fontSize=12.sp,maxLines=1)
    val tip=diagnostic.optString("help")
    if(tip.isNotEmpty())Hint(tip)
    Strip {
        Hint(" $number:${before.substringAfterLast('\n').length+1}  ")
        TextButton({view?.insert(s.indent)}) {Text("Tab")}
        val items=diagnostic.optJSONArray("items")
        val prefix=diagnostic.optString("prefix")
        if(items!=null && before.endsWith(prefix))for(i in 0 until items.length()){
            val item=items.getString(i)
            TextButton({view?.insert(item.removePrefix(prefix))}){Text(item,fontFamily=mono)}
        }
        listOf(":","(", "[","{","=",".","_","\"","#").forEach{ ch->
            Text(ch,Modifier.clickable{view?.insert(ch)}.padding(horizontal=13.dp,vertical=8.dp),fontFamily=mono)
        }
        if(py)listOf("def","if","for","class").forEach{ word->
            TextButton({view?.insert(when(word){"def"->"def name():";"class"->"class Name:";"for"->"for item in items:";else->"if condition:"}+"\n"+s.indent+"pass")}){Text(word)}
        }
    }
    if(s.panel) {
        val density=LocalDensity.current.density
        val max=(LocalConfiguration.current.screenHeightDp*.52f).coerceAtLeast(134f)
        Box(Modifier.fillMaxWidth().height(12.dp).background(colors.surfaceVariant)
            .pointerInput(max){detectVerticalDragGestures{_,dy->s.panelHeight=(s.panelHeight-dy/density).coerceIn(134f,max)}}){
            Box(Modifier.width(44.dp).height(3.dp).align(Alignment.Center).background(colors.onSurfaceVariant))
        }
        Box(Modifier.height(s.panelHeight.coerceAtMost(max).dp)){TerminalView(s,true)}
    }
}

@Composable fun TerminalView(s:Studio,split:Boolean=false) {
    val t=s.terminal
    var menu by remember {mutableStateOf(false)}
    fun submit()=s.guard {
        if(!t.busy)s.saveAll()
        t.send(s.root,t.draft,s.githubToken,s.githubAccount);t.draft=""
    }
    Column(Modifier.fillMaxSize().background(colors.background)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())){
                s.sessions.forEach { tab->
                    TextButton({s.terminal=tab}) {Text((if(tab.busy)"● " else "")+tab.title,
                        color=if(tab==t)colors.primary else colors.onSurfaceVariant)}
                }
            }
            Action(Icons.Outlined.Add,"New terminal"){s.guard{s.addSession()}}
            if(t.busy) Action(Icons.Outlined.Stop,"Stop process"){t.stop()}
            Box {
                Action(Icons.Outlined.MoreVert,"Terminal actions"){menu=true}
                DropdownMenu(menu,{menu=false}) {
                    fun close(){t.stop();s.sessions.remove(t);if(s.sessions.isEmpty())s.addSession();s.terminal=s.sessions.first()}
                    DropdownMenuItem({Text("Rename")},{menu=false;s.ask("Session name",t.title){t.title=it}})
                    DropdownMenuItem({Text("Clear output")},{menu=false;t.output=""})
                    DropdownMenuItem({Text("Close terminal")},{menu=false;if(t.busy)s.confirm("Stop and close session?"){close()} else close()})
                    t.history.take(6).forEach{cmd->DropdownMenuItem({Text(cmd,maxLines=1)},{t.draft=cmd;menu=false})}
                }
            }
            if(split)Action(Icons.Outlined.Close,"Hide terminal"){s.panel=false}
        }
        key(t) {
            val scroll=rememberScrollState()
            LaunchedEffect(t.output,scroll.maxValue){scroll.scrollTo(scroll.maxValue)}
            Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(horizontal=13.dp)){
                if(t.output.isEmpty())Hint("Run Python, pip or Git commands. Enter git help for supported Git operations.")
                else SelectionContainer {Text(t.output,fontFamily=mono,fontSize=13.sp,lineHeight=19.sp)}
            }
        }
        if(!t.busy) Strip {
            val choices=(t.history+listOf("python main.py","python","python --version","git help","git status","pip list","python -m http.server 8000 --bind 127.0.0.1")).distinct()
            choices.filter{it.startsWith(t.draft,true)}.take(8).forEach{cmd->
                Text(cmd,Modifier.clickable{t.draft=cmd}.padding(horizontal=10.dp,vertical=6.dp),color=colors.primary,fontFamily=mono,fontSize=12.sp)
            }
        }
        Row(Modifier.padding(horizontal=8.dp,vertical=3.dp),verticalAlignment=Alignment.CenterVertically) {
            OutlinedTextField(t.draft,{t.draft=it},Modifier.weight(1f),singleLine=true,
                placeholder={Text(if(t.busy)"Send input" else "python main.py",fontFamily=mono)},
                keyboardOptions=KeyboardOptions(imeAction=ImeAction.Send),
                keyboardActions=KeyboardActions(onSend={submit()}))
            Action(Icons.Outlined.Send,"Send"){submit()}
        }
    }
}
