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

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.lazy.*
import androidx.compose.ui.platform.LocalConfiguration

@Composable fun rememberProjectCreator(s: Studio): () -> Unit {
    var choose by remember { mutableStateOf(false) }
    if(choose) AlertDialog(onDismissRequest={choose=false},title={Text("New Python project")},
        text={ Column {
            mapOf("Empty" to "", "Command line" to "def main():\n    name = input('Your name: ')\n    print(f'Hello, {name}!')\n\n\nif __name__ == '__main__':\n    main()\n",
                "SQLite" to "import sqlite3\n\nwith sqlite3.connect('app.db') as db:\n    db.execute('CREATE TABLE IF NOT EXISTS notes (id INTEGER PRIMARY KEY, body TEXT)')\n    print(db.execute('SELECT * FROM notes').fetchall())\n",
                "Local web server" to "from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer\n\nserver = ThreadingHTTPServer(('127.0.0.1', 8000), SimpleHTTPRequestHandler)\nprint('Listening on http://127.0.0.1:8000')\nserver.serve_forever()\n").forEach { (name,code) ->
                Tile(Icons.Outlined.Code,name) {
                    choose=false
                    s.ask("Project name","my_project"){s.select(s.store.create(it,code));s.open(s.root.resolve("main.py"))}
                }
            }
        }},confirmButton={TextButton({choose=false}){Text("Cancel")}})
    return {choose=true}
}
@Composable fun rememberImport(s:Studio): () -> Unit {
    val launcher=rememberLauncherForActivityResult(OpenDocumentTree()){ uri ->
        if(uri!=null) s.work({s.store.importTree(s.app,uri)}) {s.select(it)}
    }
    return {launcher.launch(null)}
}
@Composable fun importFile(s:Studio, dir:File, done:(File)->Unit): () -> Unit {
    val launch=rememberLauncherForActivityResult(OpenDocument()){ uri ->
        if(uri!=null) s.work({
            val resolver=s.app.contentResolver
            val name=resolver.query(uri,arrayOf("_display_name"),null,null,null)?.use{
                if(it.moveToFirst()) it.getString(0) else null
            } ?: error("Missing filename")
            val file=dir.fresh(name)
            requireNotNull(resolver.openInputStream(uri)).use{ src->file.outputStream().use{src.copyTo(it)} }
            file
        }){s.revision++;done(it)}
    }
    return {launch.launch(arrayOf("*/*"))}
}
@OptIn(ExperimentalFoundationApi::class)
@Composable fun Explorer(s:Studio, compact:Boolean=false) {
    val create=rememberProjectCreator(s)
    val import=rememberImport(s)
    val importOne=importFile(s,s.folder){s.message="Imported ${it.name}"}
    val archive=rememberLauncherForActivityResult(OpenDocument()){uri->
        if(uri!=null)s.ask("Import ZIP as project","imported_project"){name->
            s.work({s.store.importZip(s.app,uri,name)}){s.select(it)}
        }
    }
    val zip=rememberLauncherForActivityResult(CreateDocument("application/zip")){ uri->
        val root=s.root
        if(uri!=null) s.work({s.store.export(s.app,uri,root)}){s.message="Project exported"}
    }
    var query by remember {mutableStateOf("")}
    var results by remember {mutableStateOf(emptyList<File>())}
    var projects by remember {mutableStateOf(false)}
    val dir=if(projects) s.store.base else s.folder
    LaunchedEffect(dir,query,s.revision) {
        val term=query
        if(term.isNotEmpty()) delay(180)
        results=withContext(Dispatchers.IO) {
            if(term.isEmpty() || projects) dir.entries().filter{!projects || it.isDirectory}
            else s.root.scan().filter { f-> f.name.contains(term,true) ||
                (!f.isDb() && f.length()<500000 && runCatching{f.readText().contains(term,true)}.getOrDefault(false)) }.toList()
        }
    }
    Column(Modifier.fillMaxSize()) {
        Strip {
            TextButton({ projects=!projects;query="" }) {Text(if(projects)"Back to files" else "All projects")}
            if(!compact) {
                Action(Icons.Outlined.CreateNewFolder,"New project",create)
                Action(Icons.Outlined.DriveFolderUpload,"Import project",import)
                Action(Icons.Outlined.Unarchive,"Import project ZIP"){archive.launch(arrayOf("application/zip","application/x-zip-compressed","application/octet-stream"))}
                Action(Icons.Outlined.FileUpload,"Import file",importOne)
                Action(Icons.Outlined.Archive,"Export ZIP"){s.guard{s.saveAll();zip.launch(s.root.name+".zip")}}
            }
            Action(Icons.Outlined.Refresh,"Refresh"){s.revision++}
        }
        if(!projects) {
            Field(query,"Search project files and contents",Modifier.fillMaxWidth().padding(horizontal=12.dp)){query=it}
            Strip {
                Action(Icons.Outlined.ArrowUpward,"Parent folder"){if(s.folder!=s.root)s.folder=s.folder.parentFile!!}
                Text(s.folder.relativeTo(s.store.base).path,color=colors.primary)
                Action(Icons.Outlined.NoteAdd,"New file"){s.newFile()}
                Action(Icons.Outlined.CreateNewFolder,"New folder"){s.ask("Folder name"){check(s.folder.fresh(it).mkdirs());s.revision++}}
            }
        }
        LazyColumn {
            items(results,key={it.path}){f->
                var menu by remember {mutableStateOf(false)}
                fun visit() {
                    if(projects){s.guard{s.select(f)};projects=false}
                    else if(f.isDirectory) s.folder=f else s.open(f)
                }
                Row(Modifier.fillMaxWidth().combinedClickable(onClick={visit()}, onLongClick={menu=true})
                    .padding(start=16.dp,end=6.dp,top=5.dp,bottom=5.dp),verticalAlignment=Alignment.CenterVertically) {
                    Icon(when {f.isDirectory->Page.Files.icon;f.isDb()->Page.Data.icon;else->Page.Editor.icon},null,
                        tint=if(f.isDirectory)colors.primary else colors.secondary,modifier=Modifier.size(21.dp))
                    Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                        Text(f.name,maxLines=1,overflow=TextOverflow.Ellipsis)
                        if(query.isNotBlank())Hint(f.relativeTo(s.root).path)
                        else if(f.isFile)Hint(android.text.format.Formatter.formatShortFileSize(s.app,f.length()))
                    }
                    Box {
                        Action(Icons.Outlined.MoreVert,"File actions"){menu=true}
                        DropdownMenu(menu,{menu=false}) {
                            val options=if(projects) listOf("Rename","Delete") else listOf("Rename","Move","Copy","Delete")
                            options.forEach { op -> DropdownMenuItem({Text(op)},{
                                menu=false
                                if(op=="Delete")s.confirm("Delete ${f.name} and its contents?") {
                                    require(f!=s.root){"Open another project first"}
                                    s.detach(f);check(f.deleteRecursively());s.revision++
                                } else s.ask(if(op=="Rename")"Rename" else "$op to project path",
                                    if(op=="Rename")f.name else f.relativeTo(s.root).path) { name ->
                                    val dest=if(op=="Rename") {require('/' !in name); f.parentFile!!.fresh(name)} else s.root.fresh(name)
                                    require(!dest.toPath().startsWith(f.toPath()))
                                    s.saveAll()
                                    dest.parentFile!!.mkdirs()
                                    if(op=="Copy") check(f.copyRecursively(dest)) else {
                                        require(f!=s.root || s.sessions.none{it.busy}){"Stop running sessions first"}
                                        s.detach(f);check(f.renameTo(dest))
                                        if(f==s.root) s.select(dest)
                                    }
                                    s.revision++
                                }
                            }) }
                        }
                    }
                }
            }
            if(results.isEmpty())item {Hint(if(query.isBlank())"Empty folder" else "No matches",Modifier.padding(18.dp))}
        }
    }
}
