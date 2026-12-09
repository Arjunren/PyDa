package dev.pystudio

import java.net.URL
import java.net.URI
import java.net.URLEncoder
import java.util.Base64
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

enum class Provider { Supabase, Firestore, Realtime }
data class RemoteResult(val text:String,val tag:String?=null)
fun publicKey(value:String):Boolean {
    if(value.matches(Regex("sb_publishable_[A-Za-z0-9_-]+")))return true
    return runCatching{
        val fields=value.split('.')
        fields.size==3 && JSONObject(String(Base64.getUrlDecoder().decode(fields[1]))).optString("role")=="anon"
    }.getOrDefault(false)
}
fun endpoint(provider:Provider, config:String):String {
    if(provider==Provider.Firestore){
        require(config.matches(Regex("[a-z][a-z0-9-]{3,62}"))){"Enter a Firebase project ID"}
        return "https://firestore.googleapis.com/v1/projects/$config/databases/(default)/documents"
    }
    val uri=URI(config)
    val host=uri.host.orEmpty()
    val domains=if(provider==Provider.Supabase)listOf(".supabase.co") else listOf(".firebaseio.com",".firebasedatabase.app")
    require(uri.scheme=="https" && domains.any{host.endsWith(it)} && uri.userInfo==null &&
        uri.port==-1 && uri.path.trim('/').isEmpty() && uri.query==null && uri.fragment==null){"Use the hosted project's HTTPS root URL"}
    return "https://$host"
}
fun https(url:String,method:String="GET",headers:Map<String,String> = emptyMap(),body:String?=null):RemoteResult {
    val c=URL(url).openConnection() as HttpsURLConnection
    try {
        c.instanceFollowRedirects=false
        c.connectTimeout=10000;c.readTimeout=16000;c.requestMethod=method
        headers.forEach{(k,v)->c.setRequestProperty(k,v)}
        if(body!=null){
            c.doOutput=true;c.setRequestProperty("Content-Type","application/json")
            c.outputStream.use{it.write(body.toByteArray())}
        }
        val status=c.responseCode
        val stream=if(status in 200..299)c.inputStream else c.errorStream
        val text=stream?.bufferedReader()?.use {r->
            val buf=CharArray(4096)
            buildString {
                while(true){
                    val n=r.read(buf)
                    if(n<0)break
                    require(length+n<1_000_000){"Response too large. Narrow the query."}
                    append(buf,0,n)
                }
            }
        }.orEmpty()
        if(status in listOf(409,412))error("Conflict. Fetch the latest version before trying again.")
        if(status !in 200..299)error("HTTP $status · "+text.take(500))
        return RemoteResult(text,c.getHeaderField("ETag"))
    } finally { c.disconnect() }
}
data class Remote(val provider:Provider,val config:String,val key:String,val token:String="") {
    private fun base():String {
        if(provider==Provider.Supabase)require(publicKey(key)){"Only Supabase publishable or anon keys are accepted"}
        else require(key.matches(Regex("AIza[\\w-]+"))){"Use the Firebase client API key"}
        return endpoint(provider,config)
    }
    private fun encode(value:String)=URLEncoder.encode(value,"UTF-8").replace("+","%20")
    fun tables(): List<String> {
        require(provider==Provider.Supabase)
        val headers=mutableMapOf("apikey" to key, "Accept" to "application/openapi+json")
        if(token.isNotBlank()) headers["Authorization"]="Bearer $token"
        val paths=JSONObject(https(base()+"/rest/v1/",headers=headers).text).optJSONObject("paths") ?: return emptyList()
        return paths.keys().asSequence().filter { path ->
            path.startsWith("/") && path.length>1 && '/' !in path.drop(1) &&
                paths.optJSONObject(path)?.has("get")==true
        }.map { it.drop(1) }.sorted().toList()
    }
    fun login(email:String,password:String):String {
        val root=base()
        val payload=JSONObject().put("email",email).put("password",password)
        val supa=provider==Provider.Supabase
        val result=if(supa)https("$root/auth/v1/token?grant_type=password","POST",mapOf("apikey" to key),payload.toString())
        else https("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=$key","POST",
            body=payload.put("returnSecureToken",true).toString())
        return JSONObject(result.text).getString(if(supa)"access_token" else "idToken")
    }
    fun request(path:String,query:String,body:String?=null,tag:String?=null):RemoteResult {
        val root=base()
        val headers=mutableMapOf<String,String>()
        if(token.isNotBlank())headers["Authorization"]="Bearer $token"
        val parts=path.trim('/').split('/')
        require(parts.all{it.isNotBlank() && it!=".." && it!="."}){"Provide a table, collection or path"}
        val resource=parts.joinToString("/"){encode(it)}
        if(body!=null)JSONObject(body)
        return when(provider) {
            Provider.Supabase -> {
                require(parts.size==1){"Enter one exposed table"}
                headers["apikey"]=key
                headers["Prefer"]="return=representation"
                val params=if(body==null)query.ifBlank{"select=*&limit=50"} else ""
                require(params.none{it=='#'||it.isWhitespace()}){"Use URL-encoded PostgREST filters"}
                https("$root/rest/v1/$resource?$params",if(body==null)"GET" else "POST",headers,body)
            }
            Provider.Firestore -> {
                require(parts.size%2==1){"Enter a Firestore collection path"}
                if(body!=null)require(JSONObject(body).has("fields")){"Use Firestore REST document format with fields"}
                val params=if(body==null)"&pageSize=50" else ""
                https("$root/$resource?key=$key$params",if(body==null)"GET" else "POST",headers,body)
            }
            Provider.Realtime -> {
                headers.remove("Authorization")
                val suffix=if(token.isEmpty())"" else "?auth="+encode(token)
                if(body==null)headers["X-Firebase-ETag"]="true"
                else headers["if-match"]=requireNotNull(tag){"Read the path before replacing it"}
                https("$root/$resource.json$suffix",if(body==null)"GET" else "PUT",headers,body)
            }
        }
    }
}
