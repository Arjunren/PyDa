package dev.pystudio

import android.net.Uri
import android.webkit.*
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalConfiguration

fun localPreview(raw:String):Boolean=runCatching{
    val u=java.net.URI(raw)
    u.scheme in setOf("http","https") && u.host in setOf("localhost","127.0.0.1") && u.rawUserInfo==null
}.getOrDefault(false)
@Composable fun PreviewPanel(s:Studio){
    var address by remember{mutableStateOf("http://127.0.0.1:8000/")}
    var active by remember{mutableStateOf("")}
    var logs by remember{mutableStateOf(false)}
    var tick by remember{mutableIntStateOf(0)}
    val wide=LocalConfiguration.current.screenWidthDp>=740
    Column(Modifier.fillMaxSize()){
        Field(address,"Local server URL",Modifier.fillMaxWidth().padding(horizontal=8.dp)){address=it}
        Strip{
            TextButton({s.guard{require(localPreview(address)){"Enter a localhost or 127.0.0.1 URL"};active=address;tick++;logs=false}}){Text("Open / reload")}
            TextButton({s.run("python -m http.server 8000 --bind 127.0.0.1");s.page=Page.Preview;logs=true}){Text("Start server")}
            if(!wide)TextButton({logs=!logs}){Text(if(logs)"Preview" else "Logs")}
        }
        Row(Modifier.fillMaxSize()){
            if(wide || !logs)Box(Modifier.weight(1f).fillMaxHeight()){
                if(active.isEmpty())Hint("Start your server, then open its loopback URL.",Modifier.padding(12.dp))
                else key(active,tick){
                    AndroidView(factory={ctx->WebView(ctx).apply{
                        settings.allowFileAccess=false;settings.allowContentAccess=false
                        settings.javaScriptEnabled=true
                        webViewClient=object:WebViewClient(){
                            override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest)=!localPreview(request.url.toString())
                            override fun shouldInterceptRequest(view:WebView,request:WebResourceRequest):WebResourceResponse? =
                                if(localPreview(request.url.toString()))null else WebResourceResponse("text/plain","utf-8",403,"Local preview only",emptyMap(),java.io.ByteArrayInputStream(byteArrayOf()))
                        };loadUrl(active)
                    }},modifier=Modifier.fillMaxSize(),onRelease={it.stopLoading();it.destroy()},update={})
                }
            }
            if(wide || logs)Box(Modifier.weight(1f).fillMaxHeight()){TerminalView(s)}
        }
    }
}
