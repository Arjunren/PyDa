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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import org.json.JSONArray
import org.json.JSONTokener

fun snapshotRows(provider:Provider,text:String):JSONArray {
    val data=runCatching{JSONTokener(text).nextValue()}.getOrNull()
    val records=when {
        data is JSONArray -> data
        provider==Provider.Firestore && data is JSONObject -> data.optJSONArray("documents") ?: JSONArray().put(data)
        provider==Provider.Realtime && data is JSONObject -> JSONArray().apply {
            data.keys().forEach{key->put(JSONObject().put("key",key).put("value",data.get(key)))}
        }
        data is JSONObject -> JSONArray().put(data)
        else -> JSONArray()
    }
    return JSONArray().apply{
        for(i in 0 until records.length()){
            val item=records.get(i)
            put(if(item is JSONObject)item else JSONObject().put("value",item))
        }
    }
}

@Composable fun Cloud(s:Studio) {
    var provider by remember {mutableStateOf(Provider.Supabase)}
    var config by remember(provider) {mutableStateOf("")}
    var key by remember(provider) {mutableStateOf("")}
    var email by remember(provider){mutableStateOf("")}
    var password by remember(provider){mutableStateOf("")}
    var token by remember(provider,config,key){mutableStateOf("")}
    var path by remember(provider){mutableStateOf("")}
    var filter by remember(provider){mutableStateOf("")}
    var body by remember(provider){mutableStateOf("")}
    var response by remember(provider,config,path,key,token,filter){mutableStateOf<RemoteResult?>(null)}
    var status by remember(provider,config,key){mutableStateOf("Disconnected")}
    var tables by remember(provider,config,key,token){mutableStateOf(emptyList<String>())}
    var busy by remember {mutableStateOf(false)}
    val profiles=remember {CloudProfiles(s.app)}
    var revision by remember {mutableIntStateOf(0)}
    val names=remember(provider,revision){profiles.names(provider)}
    val scope=rememberCoroutineScope()
    val remote=Remote(provider,config.trim(),key.trim(),token)
    val supa=provider==Provider.Supabase
    val realtime=provider==Provider.Realtime
    fun request(login:Boolean=false,write:Boolean=false){
        if(busy)return
        val address=path
        val json=body
        val params=filter
        val tag=response?.tag
        busy=true;status="Connecting…"
        scope.launch {
            try {
                if(login){
                    token=withContext(Dispatchers.IO){remote.login(email,password)}
                    password="";status="Signed in"
                } else {
                    response=withContext(Dispatchers.IO){remote.request(address,params,if(write)json else null,tag)}
                    status=if(write)"Write completed" else "Connected"
                }
            } catch(e:Exception){
                status=if(e is java.io.IOException)"Network error. Check connectivity and project settings."
                    else e.message.orEmpty().let{if(key.isBlank())it else it.replace(key,"•••")}
                response=null
            } finally {busy=false}
        }
    }
    ScrollPage {
        Label("Remote databases")
        Strip {
            Provider.entries.forEach{p->FilterChip(provider==p,{provider=p},{Text(p.name)},enabled=!busy,modifier=Modifier.padding(end=4.dp))}
        }
        if(names.isNotEmpty()) Strip {
            names.forEach {name->
                TextButton({s.guard{
                    val saved=profiles.load(provider,name)
                    token="";password="";email=""
                    config=saved.getString("config");key=saved.getString("key");path=saved.getString("path")
                    status="Profile loaded"
                }},enabled=!busy){Text(name)}
                Action(Icons.Outlined.Delete,"Delete $name"){
                    s.confirm("Delete saved profile $name?"){profiles.delete(provider,name);revision++}
                }
            }
        }
        Hint("Saved profiles use Android Keystore encryption. Passwords and sign-in tokens stay in memory. Configure Firebase rules or Supabase row-level security before connecting.")
        Field(config,if(provider==Provider.Firestore)"Firebase project ID" else "Project HTTPS URL"){if(!busy)config=it}
        OutlinedTextField(key,{if(!busy)key=it},Modifier.fillMaxWidth(),singleLine=true,
            label={Text(if(supa)"Publishable or anon key" else "Firebase Web API key")},visualTransformation=PasswordVisualTransformation())
        if(token.isEmpty()){
            Field(email,"Email for optional sign-in"){email=it}
            OutlinedTextField(password,{password=it},Modifier.fillMaxWidth(),singleLine=true,
                label={Text("Password")},visualTransformation=PasswordVisualTransformation())
            TextButton({request(login=true)},enabled=!busy && password.isNotBlank() && email.isNotBlank()){Text("Sign in")}
        } else TextButton({token="";status="Signed out locally"},enabled=!busy){Text("Sign out locally")}
        HorizontalDivider()
        if(supa) {
            TextButton({
                busy=true
                scope.launch {
                    try {
                        tables=withContext(Dispatchers.IO){remote.tables()}
                        status=if(tables.isEmpty()) "No tables listed. Enter an exposed table below." else "Connected"
                    } catch(e:Exception) {
                        status="Schema discovery unavailable. Enter a table below."
                    } finally {busy=false}
                }
            },enabled=!busy && key.isNotBlank() && config.isNotBlank()){Text("Browse exposed tables")}
            if(tables.isNotEmpty())Strip {
                tables.forEach{table->TextButton({path=table},enabled=!busy){Text(table)}}
            }
        }
        Field(path,when(provider){Provider.Supabase->"PostgreSQL table";Provider.Firestore->"Collection path";else->"Realtime Database path"}){if(!busy)path=it}
        if(supa)Field(filter,"PostgREST query · select=*&limit=50"){if(!busy)filter=it}
        TextButton({s.ask("Save connection profile"){name->profiles.save(name,remote,path);revision++}},
            enabled=!busy && key.isNotBlank() && config.isNotBlank()){Text("Save profile")}
        Button({request()},enabled=!busy && path.isNotBlank()){Text("Test connection and browse")}
        Text(status,color=colors.primary)
        response?.let{result->
            val rows=remember(result,provider){snapshotRows(provider,result.text)}
            val names=remember(rows){(0 until rows.length()).flatMap { i->
                rows.getJSONObject(i).keys().asSequence().toList()
            }.distinct().take(24)}
            if(rows.length()>0 && names.isNotEmpty()) {
                val grid=remember(rows,names){JSONArray().apply{
                    for(i in 0 until minOf(100,rows.length())){
                        val row=rows.getJSONObject(i)
                        put(JSONArray().apply{names.forEach{put(row.opt(it)?:JSONObject.NULL)}})
                    }
                }}
                Grid(names,grid,Modifier.fillMaxWidth().height(215.dp))
                OutlinedButton({s.ask("Create local SQLite snapshot","cloud_snapshot.db"){name->
                    val file=s.root.fresh(name)
                    require(file.isDb()){"Use .db or .sqlite"}
                    val payload=JSONObject().put("action","snapshot").put("rows",rows)
                    s.work({s.query(file,payload)}){s.revision++;s.message="Saved ${rows.length()} records in ${file.name}"}
                }}){Text("Save records to SQLite")}
            }
            SelectionContainer {Text(result.text.take(16000),fontSize=13.sp,fontFamily=mono)}
            OutlinedButton({s.ask("Save new project file","snapshot.json"){
                val file=s.root.fresh(it)
                check(file.createNewFile());file.writeText(result.text);s.revision++;s.message="Snapshot saved"
            }}){Text("Download JSON snapshot")}
        }
        Label(if(realtime)"Conditional replace" else "Insert record")
        if(realtime)Hint("Read first. A changed remote version will reject the replacement.")
        if(provider==Provider.Firestore)Hint("Use the Firestore REST fields object with typed values.")
        OutlinedTextField(body,{body=it},Modifier.fillMaxWidth().height(138.dp),label={Text("JSON object")})
        val doc=s.active
        if(doc?.file?.extension=="json")TextButton({body=doc.text}){Text("Load ${doc.file.name}")}
        Button({s.confirm(if(realtime)"Replace the remote data at $path?" else "Insert a remote record into $path?"){request(write=true)}},
            enabled=!busy && body.isNotBlank() && path.isNotBlank() && (!realtime || response?.tag!=null)){Text("Confirm upload")}
    }
}
