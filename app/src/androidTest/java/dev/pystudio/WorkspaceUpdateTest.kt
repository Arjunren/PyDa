package dev.pystudio

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.file.Files
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WorkspaceUpdateTest {
    @Test fun installedModelGeneratesOffline(){
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val model=modelCatalog[1]
        val file=ctx.filesDir.resolve("ai-models").resolve(model.file)
        org.junit.Assume.assumeTrue("Install the optional model fixture",file.length()==model.bytes)
        var streamed=""
        val result=kotlinx.coroutines.runBlocking{generate(ctx,file,"What is 2 + 2? Answer with a number.",8){streamed=it}}
        assertTrue(result.isNotBlank() && streamed.trim()==result)
    }
    @Test fun reviewRenameRestoreAndQueryPlan(){
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val sandbox=Files.createTempDirectory(ctx.cacheDir.toPath(),"workbench").toFile()
        try{
            val root=sandbox.resolve("project").apply{mkdir()}
            val file=root.resolve("calc.py").apply{writeText("def twice(n):\n    return n*2\n")}
            val caller=root.resolve("main.py").apply{writeText("from calc import twice\nprint(twice(3))\n")}
            val py=python(ctx)
            val tools=py.getModule("workspace_tools")
            val snapshots=sandbox.resolve("snapshots")
            tools.callAttr("snapshot",root.path,snapshots.path,"Baseline")
            val preview=JSONObject(tools.callAttr("refactor",root.path,"calc.py",5,"double","").toString())
            assertTrue(preview.getString("diff").contains("main.py"))
            tools.callAttr("refactor",root.path,"calc.py",5,"double",preview.getString("hash"))
            assertTrue(caller.readText().contains("double(3)"))
            tools.callAttr("restore",root.path,snapshots.listFiles()!!.single().resolve("files").path,"")
            assertTrue(file.readText().contains("twice(n)"))
            assertTrue(caller.readText().contains("twice(3)"))
            val git=py.getModule("gittools")
            fun command(value:String)=git.callAttr("terminal",root.path,value,"","tester").toString()
            command("git init");command("git add calc.py");command("git commit -m initial")
            file.appendText("# changed\n")
            assertTrue(command("git diff").contains("changed"))
            assertTrue(command("git log").contains("initial"))
            val db=root.resolve("local.db")
            fun query(action:String,sql:String,preview:String="")=JSONObject(py.getModule("database").callAttr("request",
                db.path,JSONObject().put("action",action).put("sql",sql).put("preview",preview).toString()).toString())
            query("sql","CREATE TABLE notes(id INTEGER PRIMARY KEY)")
            val ddl="ALTER TABLE notes ADD COLUMN title TEXT"
            val schema=query("migrationPreview",ddl).getString("message")
            assertFalse(query("sql","PRAGMA table_info(notes)").toString().contains("title"))
            query("migrationApply",ddl,schema)
            assertTrue(root.listFiles()!!.any{it.name.startsWith("local-before-")})
            assertTrue(query("plan","SELECT * FROM notes").getString("message").contains("SCAN"))
        }finally{sandbox.deleteRecursively()}
    }
}
