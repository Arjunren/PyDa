package dev.pystudio

import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WorkspaceUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun find(label:String, timeout:Long=12000): AccessibilityNodeInfo {
        fun walk(node:AccessibilityNodeInfo):AccessibilityNodeInfo? {
            if(node.text?.toString().equals(label,ignoreCase=true) || node.contentDescription?.toString()==label)return node
            for(i in 0 until node.childCount) {
                node.getChild(i)?.let { child -> walk(child)?.let { return it } }
            }
            return null
        }
        val until=SystemClock.elapsedRealtime()+timeout
        do {
            if(android.os.Build.VERSION.SDK_INT>=33)instrumentation.uiAutomation.clearCache()
            instrumentation.uiAutomation.rootInActiveWindow?.let { root -> walk(root)?.let{return it} }
            SystemClock.sleep(120)
        } while(SystemClock.elapsedRealtime()<until)
        val labels=mutableListOf<String>()
        fun describe(node:AccessibilityNodeInfo) {
            node.text?.toString()?.let(labels::add)
            node.contentDescription?.toString()?.let(labels::add)
            for(i in 0 until node.childCount)node.getChild(i)?.let(::describe)
        }
        instrumentation.uiAutomation.rootInActiveWindow?.let(::describe)
        throw AssertionError("Missing UI element $label. Visible values: ${labels.joinToString()}")
    }

    private fun tap(label:String) {
        var node:AccessibilityNodeInfo?=find(label)
        while(node!=null){
            if(node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK))return
            node=node.parent
        }
        throw AssertionError("Cannot activate $label")
    }

    @Test fun welcomeAndUpdateReminderSurviveRelaunch() {
        val context=instrumentation.targetContext
        val prefs=context.getSharedPreferences("studio",0)
        val updates=context.getSharedPreferences("release-alerts",0)
        val theme=prefs.getBoolean("dark",true)
        val indent=prefs.getString("indent","    ")
        val welcome=prefs.getBoolean("welcomeComplete",true)
        val now=System.currentTimeMillis()
        prefs.edit().putBoolean("welcomeComplete",false).commit()
        // A cached stable release exercises the same UI while the device is offline.
        updates.edit().clear().putString("latest","v9.0.0").putLong("checked",now).commit()
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                find("Welcome to PyDa")
                tap("Light");tap("2 spaces");tap("Open workspace")
                find("PyDa 9.0.0 is available")
                tap("Remind me later")
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity {
                    val studio=ViewModelProvider(it)[Studio::class.java]
                    assertTrue(!studio.welcome && !studio.dark && studio.indent=="  ")
                }
                val releases=ReleaseUpdates(context)
                assertTrue(releases.available(now+1000,"0.4.0")==null)
                assertTrue(releases.available(now+CHECK_INTERVAL+60000,"0.4.0")=="v9.0.0")
                assertTrue(releases.available(now+CHECK_INTERVAL+60000,"9.0.0")==null)
            }
        } finally {
            prefs.edit().putBoolean("welcomeComplete",welcome).putBoolean("dark",theme).putString("indent",indent).commit()
            updates.edit().clear().commit()
        }
    }

    @Test fun paletteAndTerminalGit() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var studio:Studio
            lateinit var original:File
            lateinit var project:File
            scenario.onActivity {
                studio=ViewModelProvider(it)[Studio::class.java]
                studio.welcome=false
                original=studio.root
                project=studio.store.create("Palette-"+System.nanoTime(),"broken = (\n")
                studio.select(project)
                studio.run("git init")
            }
            try{
                val deadline=SystemClock.elapsedRealtime()+15000
                var ready=false
                while(!ready && SystemClock.elapsedRealtime()<deadline){
                    scenario.onActivity{ready=studio.terminal.status=="Exit 0"}
                    SystemClock.sleep(100)
                }
                assertTrue("Terminal git init failed",ready && project.resolve(".git").isDirectory)
                tap("Command palette");find("Find commands, projects or files")
                scenario.onActivity{studio.page=Page.Problems}
                find("1 problem");tap("main.py · 1")
                scenario.onActivity{assertTrue(studio.active?.file?.name=="main.py")}
            }finally{
                scenario.onActivity{studio.sessions.forEach{it.stop()};studio.select(original)}
                project.deleteRecursively()
            }
        }
    }

    @Test fun projectToolsAndLoopbackPreview() {
        val scenario=ActivityScenario.launch(MainActivity::class.java)
        lateinit var studio:Studio
        lateinit var project:File
        lateinit var original:File
        try{
            scenario.onActivity{
                studio=ViewModelProvider(it)[Studio::class.java]
                studio.welcome=false
                original=studio.root
                project=studio.store.create("Tools-"+System.nanoTime(),"print('before')\n")
                studio.select(project)
                project.resolve("test_sample.py").writeText("import unittest\nclass Check(unittest.TestCase):\n def test_ok(self): self.assertTrue(True)\n")
                studio.open(project.resolve("main.py"))
                val doc=studio.active!!
                doc.text="print('after')\n";studio.save(doc)
                assertTrue(studio.historyStore.versions(doc.file).first().readText().contains("before"))
                studio.page=Page.Tests
            }
            tap("Run all tests")
            find("Passed",25000)
            tap("Run test");find("Run all tests")
            scenario.onActivity{
                project.resolve("index.html").writeText("<html><body><h1>PyDa preview verified</h1></body></html>")
                studio.page=Page.Preview
            }
            tap("Start server")
            val until=SystemClock.elapsedRealtime()+16000
            var ready=false
            while(!ready && SystemClock.elapsedRealtime()<until){
                ready=runCatching{java.net.URL("http://127.0.0.1:8000/").readText().contains("PyDa preview verified")}.getOrDefault(false)
                if(!ready)SystemClock.sleep(150)
            }
            assertTrue("Python HTTP server did not start",ready)
            tap("Open / reload");find("PyDa preview verified",18000)
            scenario.onActivity{studio.page=Page.GitHub}
            find("Sign in with token")
        }finally{
            scenario.onActivity{studio.sessions.forEach{it.stop()};studio.select(original)}
            scenario.close();project.deleteRecursively()
        }
    }

    @Test fun runFromEditorAndBrowseItsDatabase() {
        val scenario=ActivityScenario.launch(MainActivity::class.java)
        lateinit var previous:File
        lateinit var project:File
        try {
            scenario.onActivity { activity ->
                val studio=ViewModelProvider(activity)[Studio::class.java]
                studio.welcome=false
                previous=studio.root
                project=studio.store.create("UITest-"+System.nanoTime(),
                    "import sqlite3\n\nwith sqlite3.connect('records.db') as con:\n    con.execute('create table records(name text)')\n    con.execute(\"insert into records values ('offline record')\")\nprint('committed')\n")
                studio.select(project)
                studio.open(project.resolve("main.py"))
            }
            tap("Run Python")
            val until=SystemClock.elapsedRealtime()+20000
            while(!project.resolve("records.db").exists() && SystemClock.elapsedRealtime()<until)SystemClock.sleep(100)
            assertTrue(project.resolve("records.db").isFile)
            val wide=instrumentation.targetContext.resources.configuration.screenWidthDp>=740
            tap(if(wide)"Databases" else "Data")
            tap("records.db")
            find("offline record")
            tap("Schema")
            find("Column")
            find("TEXT")
        } catch(e:AssertionError) {
            val output=instrumentation.targetContext.cacheDir.resolve("ui-test-screen.png")
            output.outputStream().use {
                instrumentation.uiAutomation.takeScreenshot()?.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
            }
            throw e
        } finally {
            scenario.onActivity{activity ->
                val studio=ViewModelProvider(activity)[Studio::class.java]
                studio.sessions.forEach{it.stop()}
                studio.select(previous)
            }
            scenario.close()
            project.deleteRecursively()
        }
    }
}
