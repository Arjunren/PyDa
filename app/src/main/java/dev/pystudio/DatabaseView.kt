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

import androidx.compose.foundation.lazy.*
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import org.json.JSONArray
import java.text.DateFormat
import java.util.Date

fun JSONArray.strings()=List(length()){if(isNull(it))"NULL" else getString(it)}
fun quoted(name:String)="\""+name.replace("\"","\"\"")+"\""
fun Studio.query(file:File, payload:JSONObject):JSONObject =
    JSONObject(python(app).getModule("database").callAttr("request",file.path,payload.toString()).toString())

@Composable fun DatabaseView(s:Studio) {
    val db=s.db
    val root=s.root
    val imported=importFile(s,root){
        if(it.isDb())s.db=it else s.message="Imported ${it.name}. Use .db or .sqlite for databases."
    }
    var databases by remember(root){mutableStateOf<List<File>?>(null)}
    LaunchedEffect(root,s.revision,db){
        databases=withContext(Dispatchers.IO){root.scan().filter{it.isDb()}.sortedBy{it.relativeTo(root).path}.toList()}
    }
    fun createDatabase() {
        s.ask("New SQLite database","app.db"){name ->
            val file=root.fresh(name)
            require(file.isDb()){"Use .sqlite or .db"}
            s.work({s.query(file,JSONObject().put("action","sql").put("sql","PRAGMA user_version=1"))}){
                s.db=file;s.revision++
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        if(db==null) {
            LazyColumn(contentPadding=PaddingValues(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                item {
                    Text("SQLite workspace",style=MaterialTheme.typography.headlineSmall)
                    Hint("Manage databases stored in ${root.name}. Your Python scripts use these same files.")
                }
                item { Block {
                    Tile(Icons.Outlined.Add,"Create database","Start with an empty SQLite file",onClick=::createDatabase)
                    HorizontalDivider()
                    Tile(Icons.Outlined.FileOpen,"Open database","Copy a database or backup from your device",onClick=imported)
                } }
                item { Row(verticalAlignment=Alignment.CenterVertically) {
                    Label("Project databases"); Spacer(Modifier.weight(1f))
                    Action(Icons.Outlined.Refresh,"Refresh databases"){s.revision++}
                } }
                if(databases==null)item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                else if(databases.isNullOrEmpty())item {Text("No databases yet"); Hint("Create one above or run a Python script that saves a .db file here.")}
                items(databases.orEmpty(),key={it.path}){f->Block{
                    Tile(Page.Data.icon,f.relativeTo(root).path,android.text.format.Formatter.formatShortFileSize(s.app,f.length())){s.db=f}
                }}
                item{Tile(Page.Cloud.icon,"Cloud connections","Open your remote databases"){s.page=Page.Cloud}}
            }
        } else key(db){
            Strip {
                TextButton({s.db=null}){Text("‹ Databases")}
                Action(Icons.Outlined.Refresh,"Refresh database"){s.revision++}
                TextButton({s.page=Page.Relations}){Text("Relationships")}
            }
            Database(s,db)
        }
    }
}

@Composable private fun ColumnScope.Database(s:Studio,file:File) {
    var info by remember {mutableStateOf(JSONObject())}
    var table by remember {mutableStateOf("")}
    var mode by remember {mutableStateOf("Tables")}
    var firstLoad by remember {mutableStateOf(true)}
    var search by remember {mutableStateOf("")}
    var sort by remember {mutableStateOf("")}
    var desc by remember {mutableStateOf(false)}
    var page by remember {mutableIntStateOf(0)}
    var data by remember {mutableStateOf(JSONObject())}
    var sql by remember {mutableStateOf(s.prefs.getString("sql:"+file.path,"").orEmpty())}
    var executed by remember {mutableStateOf("")}
    var history by remember {mutableStateOf(false)}
    var queries by remember {mutableStateOf(JSONArray(s.prefs.getString("history:"+file.path,"[]")))}
    var record by remember {mutableIntStateOf(-2)}
    var status by remember {mutableStateOf("")}
    var running by remember {mutableStateOf(false)}
    var migration by remember(sql){mutableStateOf("")}
    val clipboard=LocalClipboardManager.current
    val tables=info.optJSONArray("tables")?.strings().orEmpty()
    var chooseTable by remember { mutableStateOf(false) }
    fun browse(name:String) {
        table=name; search=""; sort=""; desc=false; page=0; mode="Browse"; status=""
        sql="SELECT * FROM ${quoted(name)};"
    }
    fun payload(action:String)=JSONObject().put("action",action).put("table",table)
    fun submit(p:JSONObject) {
        if(running)return
        running=true;status="Working…"
        s.work({runCatching{s.query(file,p)}}){ result->
            running=false
            result.onSuccess {value->
                if(p.getString("action")=="sql") {
                    data=value
                    executed=p.getString("sql")
                    val recent=(listOf(executed)+queries.strings()).distinct().take(20)
                    queries=JSONArray(recent)
                    s.prefs.edit().putString("history:"+file.path,queries.toString()).putString("sql:"+file.path,executed).apply()
                }
                status=value.optString("message")
                s.revision++
            }.onFailure{status=it.message.orEmpty()}
        }
    }
    fun statement(text:String){mode="SQL";sql=text;status="";data=JSONObject()}
    fun transfer(action:String,name:String) {
        s.ask("Project path",name){path->
            val p=payload(action).put("file",s.root.child(path).path).put("sql",executed)
            if(action.startsWith("import"))s.confirm("Import $path into ${file.name}?"){submit(p)}
            else submit(p)
        }
    }
    LaunchedEffect(s.revision){
        try {
            info=withContext(Dispatchers.IO){s.query(file,payload("overview"))}
            val available=info.getJSONArray("tables").strings()
            if(firstLoad && mode=="Tables" && available.isNotEmpty()){
                table=available.first(); mode="Browse"
            } else if(table.isNotEmpty() && table !in available){
                table=""; if(mode=="Browse" || mode=="Schema")mode="Tables"
            }
            firstLoad=false
        } catch(e:CancellationException){throw e}
        catch(e:Exception){status=e.message.orEmpty()}
    }
    LaunchedEffect(mode,table,page,search,sort,desc,s.revision){
        if(mode=="Browse" || mode=="Schema"){
            data=JSONObject()
            if(search.isNotEmpty())delay(220)
            val p=payload(mode.lowercase()).put("page",page).put("term",search).put("sort",sort).put("desc",desc)
            try {data=withContext(Dispatchers.IO){s.query(file,p)}}
            catch(e:CancellationException){throw e}
            catch(e:Exception){status=e.message.orEmpty()}
        }
    }
    Text(file.name,Modifier.padding(horizontal=16.dp),fontSize=19.sp,fontWeight=FontWeight.Bold)
    Strip {
        listOf("Tables","Browse","Schema","SQL","Transfer").forEach { name->
            if(name !in listOf("Browse","Schema") || table.isNotEmpty()) {
                FilterChip(mode==name,{if(mode!=name){mode=name;status="";data=JSONObject()}},{Text(name)},Modifier.padding(end=5.dp))
            }
        }
    }
    if(status.isNotBlank())Text(status,Modifier.padding(horizontal=14.dp).heightIn(max=84.dp).verticalScroll(rememberScrollState()),
        fontSize=13.sp,color=colors.primary)
    if(migration.isNotEmpty()) AlertDialog(onDismissRequest={migration=""},title={Text("Migration preview")},
        text={Text(migration,Modifier.verticalScroll(rememberScrollState()),fontFamily=mono)},
        confirmButton={TextButton({submit(payload("migrationApply").put("sql",sql).put("preview",migration));migration=""}){Text("Back up and apply")}},
        dismissButton={TextButton({migration=""}){Text("Cancel")}})
    when(mode) {
        "Tables" -> LazyColumn(contentPadding=PaddingValues(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            item {
                Block {Column(Modifier.padding(14.dp)){
                    Text("${tables.size} tables  ·  ${info.optLong("total")} records",fontWeight=FontWeight.Bold)
                    Hint(file.path)
                    Hint(android.text.format.Formatter.formatFileSize(s.app,file.length())+"  ·  "+DateFormat.getDateTimeInstance().format(Date(file.lastModified())))
                }}
                if(!firstLoad && tables.isEmpty()) {
                    Text("Create your first table",Modifier.padding(top=12.dp),fontWeight=FontWeight.Bold)
                    Hint("Give it a name, review the suggested columns, then tap Execute in SQL.")
                } else if(tables.isNotEmpty()) Hint("Choose a table to browse its records.")
                TextButton({s.ask("New table name"){name->require(name.isNotBlank()){"Enter a table name"};statement("CREATE TABLE ${quoted(name)} (\n  id INTEGER PRIMARY KEY,\n  name TEXT\n);")}}){Text("+ Create table in SQL")}
            }
            itemsIndexed(tables){index,name->
                Block {Tile(Icons.Outlined.TableChart,name,"${info.getJSONArray("counts").getLong(index)} rows"){
                    browse(name)
                }}
            }
        }
        "Transfer" -> ScrollPage {
            Label("Project files")
            Block {
                Tile(Icons.Outlined.Backup,"Back up SQLite","Restore by importing the backup as a new file"){transfer("backup","backup.db")}
                Tile(Icons.Outlined.Download,"Export SQL"){transfer("dump","database.sql")}
                Tile(Icons.Outlined.Upload,"Import trusted SQL","Scripts can modify or delete existing data"){transfer("importSql","database.sql")}
                if(table.isNotEmpty()){
                    Tile(Icons.Outlined.Download,"Export $table to CSV"){transfer("csv","$table.csv")}
                    Tile(Icons.Outlined.Upload,"Append CSV to $table","First row must contain column names"){transfer("importCsv","$table.csv")}
                }
            }
            Hint("Select a table for CSV actions. Use Projects to import source files or export the project ZIP.")
        }
        else -> {
            if(mode=="SQL"){
                NativeCode(s,sql,true,Modifier.fillMaxWidth().heightIn(min=84.dp,max=180.dp).weight(.45f).background(colors.surface)){sql=it}
                Strip {
                    TextButton({submit(payload("plan").put("sql",sql))},enabled=!running){Text("Query plan")}
                    TextButton({
                        val draft=sql
                        s.work({s.query(file,payload("migrationPreview").put("sql",draft))}){
                            if(sql==draft)migration=it.getString("message")
                        }
                    },enabled=!running && sql.isNotBlank()){Text("Preview migration")}
                    Button({submit(payload("sql").put("sql",sql))},enabled=!running && sql.isNotBlank()){Text("Execute")}
                    Box {
                        TextButton({history=true}){Text("History (${queries.length()})")}
                        DropdownMenu(history,{history=false}) {
                            queries.strings().forEach{q->DropdownMenuItem({Text(q.take(90))},{sql=q;history=false})}
                        }
                    }
                    if(data.has("columns")){
                        TextButton({clipboard.setText(AnnotatedString(data.toString()))}){Text("Copy")}
                        TextButton({transfer("result","result.csv")}){Text("Export CSV")}
                    }
                }
                if(data.optBoolean("more"))Hint("Previewing 100 rows. CSV export re-runs the read-only query.")
            } else {
                Strip {
                    Box {
                        TextButton({chooseTable=true}) {
                            Icon(Icons.Outlined.TableChart,null,Modifier.size(16.dp))
                            Text(table,Modifier.padding(horizontal=4.dp))
                            Icon(Icons.Outlined.ArrowDropDown,"Choose table")
                        }
                        DropdownMenu(chooseTable,{chooseTable=false}) {
                            tables.forEach { name -> DropdownMenuItem({Text(name)},{
                                chooseTable=false; browse(name)
                            }) }
                        }
                    }
                    if(mode=="Browse"){
                        TextButton({record=-1},enabled=data.has("columns")){Text("+ Insert")}
                        IconButton({page--},enabled=page>0){Icon(Icons.Outlined.ChevronLeft,"Previous page")}
                        Text("Page ${page+1}")
                        IconButton({page++},enabled=data.optBoolean("more")){Icon(Icons.Outlined.ChevronRight,"Next page")}
                    } else {
                        TextButton({statement("ALTER TABLE ${quoted(table)} ADD COLUMN new_column TEXT;")}){Text("Add column")}
                        TextButton({s.ask("Rename table",table){statement("ALTER TABLE ${quoted(table)} RENAME TO ${quoted(it)};")}}){Text("Rename")}
                        TextButton({s.confirm("Drop table $table?"){submit(payload("sql").put("sql","DROP TABLE ${quoted(table)}"));mode="Tables"}}){Text("Drop")}
                    }
                }
                if(mode=="Browse")Field(search,"Filter all columns",Modifier.fillMaxWidth().padding(horizontal=12.dp)){search=it;page=0}
            }
            val names=data.optJSONArray("columns")?.strings().orEmpty()
            val rows=data.optJSONArray("rows")?:JSONArray()
            if(mode=="Browse" && data.has("rows") && rows.length()==0) {
                Hint(if(search.isBlank() && page==0)"No records yet. Tap Insert to add the first row."
                     else "No records on this page. Try a different filter or return to the previous page.",
                     Modifier.padding(horizontal=14.dp,vertical=6.dp))
            }
            val ids=data.optJSONArray("ids")
            key(mode,table,data) {
                Grid(names,rows,Modifier.weight(1f),if(mode=="Browse")sort else "",desc,
                    {if(mode=="Browse"){desc=sort==it && !desc;sort=it;page=0}},
                    if(ids==null)null else {i:Int->record=i})
            }
            if(record>=-1 && names.isNotEmpty() && record<rows.length()){
                val index=record
                val original=if(index<0)null else rows.getJSONArray(index)
                val values=remember(index){mutableStateMapOf<String,String>()}
                AlertDialog(onDismissRequest={record=-2},title={Text(if(index<0)"Insert record" else "Edit record")},
                    text={Column(Modifier.verticalScroll(rememberScrollState())) {
                        Hint("Untouched fields keep their values or defaults. Type \\N for NULL.")
                        names.forEachIndexed{i,name->
                            Field(values[name]?:if(original==null)"" else if(original.isNull(i))"\\N" else original.getString(i),name){values[name]=it}
                        }
                        if(index>=0)TextButton({
                            val id=ids!!.getString(index);record=-2
                            s.confirm("Delete this record?"){submit(payload("delete").put("id",id))}
                        }){Text("Delete record",color=colors.error)}
                    }},
                    confirmButton={TextButton({
                        val changes=JSONObject()
                        values.forEach{(k,v)->changes.put(k,if(v=="\\N")JSONObject.NULL else v)}
                        val p=payload(if(index<0)"insert" else "update").put("values",changes)
                        if(index>=0)p.put("id",ids!!.getString(index))
                        record=-2;submit(p)
                    }){Text("Save")}},dismissButton={TextButton({record=-2}){Text("Cancel")}})
            }
        }
    }
}
@Composable fun Grid(names:List<String>,rows:JSONArray,modifier:Modifier,sort:String="",desc:Boolean=false,
                     order:(String)->Unit={},edit:((Int)->Unit)?=null) {
    Box(modifier.fillMaxWidth().horizontalScroll(rememberScrollState())){
        Column {
            Row(Modifier.background(colors.surfaceVariant)){
                if(edit!=null)Spacer(Modifier.width(46.dp))
                names.forEach {n->Text(n+if(n==sort)if(desc)" ↓" else " ↑" else "",
                    Modifier.width(146.dp).clickable{order(n)}.padding(10.dp),fontWeight=FontWeight.Bold,fontSize=13.sp)}
            }
            LazyColumn(Modifier.width((146*names.size+46).dp)){
                items(rows.length()){i->
                    Row(Modifier.background(if(i%2==0)colors.surface else colors.background)){
                        if(edit!=null)Action(Icons.Outlined.Edit,"Edit record"){edit(i)}
                        rows.getJSONArray(i).strings().forEach{value->Text(value,Modifier.width(146.dp).padding(10.dp),
                            maxLines=4,overflow=TextOverflow.Ellipsis,fontSize=13.sp,fontFamily=mono)}
                    }
                    HorizontalDivider(color=colors.outline.copy(alpha=.25f))
                }
            }
        }
    }
}
