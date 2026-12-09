package dev.pystudio

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry

class OfflineTest {
    @Test fun secureConnectionProfile() {
        val profiles=CloudProfiles(app)
        val name="test-"+System.nanoTime()
        val remote=Remote(Provider.Supabase,"https://example.supabase.co","sb_publishable_test","ephemeral")
        try {
            profiles.save(name,remote,"tasks")
            assertTrue(name in profiles.names(Provider.Supabase))
            val loaded=profiles.load(Provider.Supabase,name)
            assertEquals(remote.key,loaded.getString("key"))
            assertFalse(loaded.toString().contains("ephemeral"))
            val stored=app.getSharedPreferences("cloud-profiles",0).all.values.joinToString()
            assertFalse(stored.contains(remote.key))
        } finally {profiles.delete(Provider.Supabase,name)}
    }
    @Test fun alternateRuntimes() {
        val store = RuntimeStore(app)
        val assets = device.context.assets
        val specs = store.catalog
        org.junit.Assume.assumeTrue("Supply -PruntimeTestArchives for offline runtime integration tests",
            specs.isNotEmpty() && assets.list("").orEmpty().any { it.startsWith("target-") })
        val project = File(app.cacheDir,"alternate-"+System.nanoTime()).apply{mkdirs()}
        val terminal = Terminal(app,4)
        val prefs = app.getSharedPreferences("studio",0)
        try {
            for (spec in specs) {
                for (part in listOf(spec.abi,"stdlib-pyc")) {
                    val name = spec.description.getJSONObject("files").getJSONObject(part).getString("name")
                    assets.open(name).use { input -> project.resolve(name).outputStream().use {input.copyTo(it)} }
                }
                if (!store.installed(spec)) store.install(spec,project)
                assertTrue(store.verify(spec).contains("Verified"))
                prefs.edit().putString("runtime:"+project.path,spec.release).commit()
                project.resolve("check.py").writeText("import sqlite3, sys, ssl\nprint(sys.version.split()[0])\nprint(sqlite3.connect(':memory:').execute('select 77').fetchone())\nprint(input('value?'))")
                ui{terminal.send(project,"python check.py")}
                waitFor{!terminal.busy || terminal.output.contains("value?")}
                assertTrue(terminal.output,terminal.busy)
                ui{terminal.send(project,"received")}
                waitFor{!terminal.busy}
                assertEquals(terminal.output,"Exit 0",terminal.status)
                assertTrue(terminal.output,terminal.output.contains(spec.version))
                assertTrue(terminal.output,terminal.output.contains("(77,)"))
                assertTrue(terminal.output,terminal.output.contains("received"))
                ui{terminal.output=""}
                Thread.sleep(450)
            }
        } finally {
            ui{terminal.stop()}
            prefs.edit().remove("runtime:"+project.path).commit()
            project.deleteRecursively()
        }
    }
    @Test fun gitAndMarkdown() {
        val root=File(app.cacheDir,"git-"+System.nanoTime()).apply{mkdirs()}
        try {
            val git=python(app).getModule("gittools")
            fun call(op:String,value:String="")=git.callAttr("command",root.path,op,value,"Test <test@example.invalid>").toString()
            call("Init")
            root.resolve("example.py").writeText("print(123)")
            assertTrue(call("Status").contains("example.py"))
            call("Stage","example.py")
            call("Commit","Initial commit")
            assertTrue(call("History").contains("Initial commit"))
            assertTrue(python(app).getModule("markdown").callAttr("markdown","# Title").toString().contains("<h1>"))
        } finally {root.deleteRecursively()}
    }
    @Test fun edit() {
        ui {
            val v=CodeView(app)
            v.load("def f():",8)
            v.insert("\n")
            assertEquals("def f():\n    ",v.text.toString())
            v.insert("(")
            assertTrue(v.text.toString().endsWith("()"))
        }
    }
    @Test fun badConnections() {
        assertFalse(publicKey("sb_secret_forbidden"))
        assertTrue(runCatching{Remote(Provider.Supabase,"http://invalid","sb_publishable_test").request("users","")}.isFailure)
        assertTrue(runCatching{Remote(Provider.Firestore,"../bad","AIzaExample").request("users","")}.isFailure)
        assertTrue(runCatching{Remote(Provider.Realtime,"https://invalid.example","AIzaExample").request("users","")}.isFailure)
    }
    @Test fun installWheel() {
        val root=File(app.cacheDir,"wheel-"+System.nanoTime()).apply{mkdirs()}
        val wheel="localdemo-1.0-py3-none-any.whl"
        val info="localdemo-1.0.dist-info/"
        val t=Terminal(app,3)
        try {
            ZipOutputStream(root.resolve(wheel).outputStream()).use {zip->
                val files=linkedMapOf("localdemo.py" to "value=42\n",info+"METADATA" to "Metadata-Version: 2.1\nName: localdemo\nVersion: 1.0\n",
                    info+"WHEEL" to "Wheel-Version: 1.0\nGenerator: test\nRoot-Is-Purelib: true\nTag: py3-none-any\n")
                files[info+"RECORD"]=(files.keys+listOf(info+"RECORD")).joinToString(""){"$it,,\n"}
                files.forEach{(name,contents)->zip.putNextEntry(ZipEntry(name));zip.write(contents.toByteArray());zip.closeEntry()}
            }
            ui{t.send(root,"pip install --no-index $wheel")}
            waitFor{!t.busy}
            assertEquals(t.output,"Exit 0",t.status)
            Thread.sleep(450)
            ui{t.send(root,"python -c 'import localdemo; print(localdemo.value)'")}
            waitFor{!t.busy}
            assertTrue(t.output,t.output.contains("42\n"))
        } finally {ui{t.stop()};root.deleteRecursively()}
    }
    private val device=InstrumentationRegistry.getInstrumentation()
    private val app=device.targetContext
    private fun ui(fn:()->Unit) = device.runOnMainSync(fn)
    private fun waitFor(condition:()->Boolean) {
        repeat(400) {if(condition())return; Thread.sleep(100)}
        fail("Timed out waiting for Python")
    }
    @Test fun runtime() {
        val assist=python(app).getModule("assist")
        assertTrue(assist.callAttr("verify").toString().contains("3.14"))
        assertTrue(assist.callAttr("format_code","def f(): print('ok')","  ").toString().contains("\n  print"))
        val root=File(app.cacheDir,"tests-"+System.nanoTime()).apply{mkdirs()}
        val a=Terminal(app,0)
        val b=Terminal(app,1)
        try {
            root.resolve("main.py").writeText("import sqlite3\nwith sqlite3.connect('test.db') as c:\n c.execute('create table people(name)')\n c.execute('insert into people values (?)', (input('Name?'),))\nprint('done')")
            ui {a.send(root,"python -c 'while True: pass'");b.send(root,"python main.py")}
            waitFor{b.output.contains("Name?") || !b.busy}
            assertTrue(b.output,b.busy)
            ui{b.send(root,"Ada")}
            waitFor{!b.busy}
            assertTrue(b.output,b.output.contains("done"))
            assertTrue(a.busy)
            ui{a.stop()}
            assertFalse(a.busy)
            val db=python(app).getModule("database")
            val raw=db.callAttr("request",root.resolve("test.db").path,
                JSONObject().put("action","browse").put("table","people").toString()).toString()
            assertTrue(raw,raw.contains("Ada"))
            Thread.sleep(450)
            ui{b.send(root,"pip list")}
            waitFor{!b.busy}
            assertEquals(b.output,"Exit 0",b.status)
        } finally {ui{a.stop();b.stop()};root.deleteRecursively()}
    }
}
