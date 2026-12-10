package dev.pystudio

import android.content.Context
import java.io.File
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.*

internal data class LocalModel(val label:String,val repo:String,val revision:String,val file:String,val bytes:Long,val hash:String)
internal val modelCatalog=listOf(
    LocalModel("Qwen3 1.7B","ggml-org/Qwen3-1.7B-GGUF","daeb8e2d528a760970442092f6bf1e55c3b659eb","Qwen3-1.7B-Q4_K_M.gguf",1282439264,"d2387ca2dbfee2ffabce7120d3770dadca0b293052bc2f0e138fdc940d9bc7b5"),
    LocalModel("Coder 1.5B","Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF","f86cb2c1fa58255f8052cc32aeede1b7482d4361","qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",1117320768,"cc324af070c2ecbfd324a30884d2f951a7ff756aba85cb811a6ec436933bb046"),
    LocalModel("Coder 3B","Qwen/Qwen2.5-Coder-3B-Instruct-GGUF","f74adce6aa16316c625447af059dbebe4983757c","qwen2.5-coder-3b-instruct-q4_k_m.gguf",2104932800,"724fb256bec1ff062b2f65e4569e871ad2e95ab2a3989723d1769c54294730b7"),
    LocalModel("Coder 7B","Qwen/Qwen2.5-Coder-7B-Instruct-GGUF","13fb94bfda8c8cf22497dc57b78f391a9acb426a","qwen2.5-coder-7b-instruct-q4_k_m.gguf",4683073536,"509287f78cb4d4cf6b3843734733b914b2c158e43e22a7f4bf5e963800894d3c")
)

internal suspend fun downloadModel(model:LocalModel,target:File,progress:(Int)->Unit) = withContext(Dispatchers.IO){
    target.parentFile!!.mkdirs()
    require(target.parentFile!!.usableSpace>model.bytes+64_000_000){"Insufficient free storage"}
    val tmp=File.createTempFile("download-", ".part",target.parentFile)
    try{
        val digest=MessageDigest.getInstance("SHA-256")
        val conn=URL("https://huggingface.co/${model.repo}/resolve/${model.revision}/${model.file}").openConnection()
        conn.connectTimeout=15000;conn.readTimeout=30000
        conn.getInputStream().use{input->tmp.outputStream().use{out->
            val buffer=ByteArray(128*1024)
            var total=0L;var last=-1
            while(true){
                ensureActive()
                val n=input.read(buffer);if(n<0)break
                total+=n;require(total<=model.bytes){"Unexpected model size"}
                digest.update(buffer,0,n);out.write(buffer,0,n)
                val percent=(total*100/model.bytes).toInt()
                if(percent!=last){last=percent;withContext(Dispatchers.Main){progress(percent)}}
            }
        }}
        val hash=digest.digest().joinToString(""){"%02x".format(it)}
        require(hash==model.hash && tmp.length()==model.bytes){"Model integrity check failed"}
        Files.move(tmp.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE)
    }finally{tmp.delete()}
}

internal suspend fun generate(context:Context,model:File,request:String,maxTokens:Int=384,partial:(String)->Unit):String=coroutineScope{
    val marker="<|im_start|>assistant\n"
    val safe=request.replace("<|","< |").take(6000)
    val prefix=marker+(if(model.name.startsWith("Qwen3"))"<think>\n\n</think>\n\n" else "")
    val prompt="<|im_start|>system\nYou assist with Python. Answer concisely.<|im_end|>\n<|im_start|>user\n$safe<|im_end|>\n"+prefix
    val engine=File(context.applicationInfo.nativeLibraryDir,"libpyda_ai.so")
    val process=withContext(Dispatchers.IO){ProcessBuilder(engine.path,"-m",model.path,"-ngl","0","-n",maxTokens.toString(),prompt)
        .directory(model.parentFile).redirectError(File("/dev/null")).start()}
    try{
        val reader=async(Dispatchers.IO){process.inputStream.bufferedReader().use{input->
            val output=StringBuilder()
            val buffer=CharArray(512)
            var start=-1
            while(true){
                val count=input.read(buffer)
                if(count<0)break
                output.append(buffer,0,count)
                if(start<0){val i=output.indexOf(prefix);if(i>=0)start=i+prefix.length}
                if(start>=0){val visible=output.substring(start);withContext(Dispatchers.Main){partial(visible)}}
            }
            if(start<0)"" else output.substring(start).trim()
        }}
        while(process.isAlive)delay(100)
        require(process.exitValue()==0){"Inference stopped. Try a smaller model or close other apps."}
        reader.await().also{require(it.isNotBlank()){"Empty model response"}}
    }finally{process.destroyForcibly()}
}
