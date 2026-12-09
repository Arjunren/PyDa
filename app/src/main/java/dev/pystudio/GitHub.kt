package dev.pystudio

import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private val jsonHeaders=mapOf("Accept" to "application/json")
private fun ghApi(token:String,path:String)=https("https://api.github.com/$path",headers=mapOf("Authorization" to "Bearer $token","Accept" to "application/vnd.github+json")).text
@Composable fun GitHubPanel(s:Studio){
    val scope=rememberCoroutineScope()
    var token by remember{mutableStateOf("")}
    var client by remember{mutableStateOf(s.prefs.getString("github-client","").orEmpty())}
    var code by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    var status by remember{mutableStateOf("")}
    var authJob by remember{mutableStateOf<Job?>(null)}
    var repo by remember(s.root){mutableStateOf(s.prefs.getString("origin:"+s.root.path,"").orEmpty())}
    var repos by remember{mutableStateOf(emptyList<String>())}
    var page by remember{mutableIntStateOf(1)}
    fun launch(task:suspend ()->Unit):Job=scope.launch{
        busy=true
        try{task()}catch(e:CancellationException){throw e}catch(e:Exception){status=e.message.orEmpty().replace(Regex("(github_pat_|gh[pousr]_)[A-Za-z0-9_]+"),"•••")}finally{busy=false}
    }
    suspend fun signIn(key:String){
        val account=withContext(Dispatchers.IO){JSONObject(ghApi(key,"user")).getString("login")}
        s.githubToken=key;s.githubAccount=account;token="";code="";status="Signed in"
    }
    fun deviceLogin(){
        authJob=launch{
            s.prefs.edit().putString("github-client",client).apply()
            val result=withContext(Dispatchers.IO){JSONObject(https("https://github.com/login/device/code","POST",jsonHeaders,JSONObject().put("client_id",client).toString()).text)}
            code=result.getString("user_code")
            val end=android.os.SystemClock.elapsedRealtime()+result.getLong("expires_in")*1000
            var interval=result.optLong("interval",5)*1000
            while(android.os.SystemClock.elapsedRealtime()<end){
                delay(interval)
                val grant=withContext(Dispatchers.IO){JSONObject(https("https://github.com/login/oauth/access_token","POST",jsonHeaders,
                    JSONObject().put("client_id",client).put("device_code",result.getString("device_code")).put("grant_type","urn:ietf:params:oauth:grant-type:device_code").toString()).text)}
                if(grant.has("access_token")){signIn(grant.getString("access_token"));return@launch}
                when(grant.optString("error")){"authorization_pending"->Unit;"slow_down"->interval+=5000;else->error(grant.optString("error_description",grant.optString("error")))}
            }
            error("Device code expired")
        }
    }
    fun git(op:String,root:File){
        val key=s.githubToken;val remote=repo.trim()
        s.guard{s.saveAll()
            launch{
                val out=withContext(Dispatchers.IO){python(s.app).getModule("gittools").callAttr("github",root.path,op,remote,key).toString()}
                s.prefs.edit().putString("origin:"+root.path,remote).apply()
                if(op=="Clone")s.select(root)
                if(op=="Pull" && root==s.root){
                    s.tabs.filter{it.file.isFile && !it.dirty}.forEach{val src=it.file.readText();it.saved=src;it.text=src}
                    s.revision++
                }
                status=out;s.message=out
            }
        }
    }
    ScrollPage{
        if(s.githubToken.isBlank()){
            Label("Sign in to GitHub")
            Hint("Use a fine-grained token for the repositories you choose. Contents read enables clone and pull. Push requires Contents write. The token stays in memory.")
            OutlinedTextField(token,{token=it},singleLine=true,label={Text("Access token")},visualTransformation=PasswordVisualTransformation())
            Button({launch{signIn(token.trim())}},enabled=!busy && token.isNotBlank()){Text("Sign in with token")}
            Field(client,"GitHub App client ID"){client=it}
            TextButton({deviceLogin()},enabled=!busy && client.isNotBlank()){Text("Sign in with device code")}
            if(code.isNotEmpty()){
                Text("Verification code  $code")
                TextButton({s.app.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/login/device")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}){Text("Open GitHub verification")}
                TextButton({authJob?.cancel();code=""}){Text("Cancel")}
            }
        }else{
            Label("GitHub · @"+s.githubAccount)
            TextButton({s.githubToken="";s.githubAccount="";repos=emptyList();status=""},enabled=!busy){Text("Sign out")}
            fun browse(p:Int){launch{
                repos=withContext(Dispatchers.IO){val a=JSONArray(ghApi(s.githubToken,"user/repos?sort=updated&per_page=20&page=$p"));List(a.length()){a.getJSONObject(it).getString("full_name")}}
                page=p;status=if(repos.isEmpty())"No repositories on this page" else ""
            }}
            Strip{TextButton({browse(1)},enabled=!busy){Text("My repositories")}
                if(page>1)TextButton({browse(page-1)},enabled=!busy){Text("Previous")}
                if(repos.size==20)TextButton({browse(page+1)},enabled=!busy){Text("Next")}}
            repos.forEach{TextButton({repo=it}){Text(it)}}
            Field(repo,"Owner/repository"){repo=it}
            Strip{
                TextButton({s.ask("Clone into new project",repo.substringAfterLast('/')){name->
                    require('/' !in name && '\\' !in name);git("Clone",s.store.base.fresh(name))
                }},enabled=!busy && repo.isNotBlank()){Text("Clone")}
                TextButton({s.confirm("Pull $repo into ${s.root.name}?"){git("Pull",s.root)}},enabled=!busy && repo.isNotBlank()){Text("Pull")}
                TextButton({s.confirm("Push commits from ${s.root.name} to $repo?"){git("Push",s.root)}},enabled=!busy && repo.isNotBlank()){Text("Push")}
            }
        }
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(status.isNotBlank())Text(status)
    }
}
