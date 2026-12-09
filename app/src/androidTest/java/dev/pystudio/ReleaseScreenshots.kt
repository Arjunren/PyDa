package dev.pystudio

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Opt-in gallery capture using the same Activity and runtime as an ordinary project. */
class ReleaseScreenshots {
    @Test fun capture() {
        val inst=InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("gallery")=="true")
        val activity=ActivityScenario.launch(MainActivity::class.java)
        lateinit var studio:Studio
        lateinit var original:File
        lateinit var project:File
        fun capture(name:String){
            inst.waitForIdleSync()
            SystemClock.sleep(850)
            val image=checkNotNull(inst.uiAutomation.takeScreenshot())
            inst.targetContext.cacheDir.resolve("gallery-$name.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG,100,it))
            }
            image.recycle()
        }
        try{
            activity.onActivity{
                studio=ViewModelProvider(it)[Studio::class.java]
                original=studio.root
                project=studio.store.create("Field Notes", """import sqlite3

def readings():
    with sqlite3.connect("field.db") as db:
        return db.execute(
            "SELECT label, temp FROM readings"
        ).fetchall()

for label, temp in readings():
    print(f"{label:<10} {temp:.1f} °C")
""")
                studio.select(project)
                studio.open(project.resolve("main.py"))
            }
            val file=project.resolve("field.db")
            android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file,null).use{
                it.execSQL("CREATE TABLE readings(label TEXT PRIMARY KEY, temp REAL)")
                it.execSQL("INSERT INTO readings VALUES ('North',18.4),('Ridge',14.1),('Valley',20.8)")
            }
            activity.onActivity{studio.run("python main.py",true)}
            val until=SystemClock.elapsedRealtime()+20000
            while(studio.terminal.busy && SystemClock.elapsedRealtime()<until)SystemClock.sleep(100)
            check(studio.terminal.output.contains("18.4"))
            capture("editor")
            activity.onActivity{studio.page=Page.Terminal}
            capture("terminal")
            activity.onActivity{studio.db=file;studio.page=Page.Data}
            capture("database")
            activity.onActivity{studio.page=Page.Home}
            capture("home")
        }finally{
            activity.onActivity{studio.sessions.forEach{it.stop()};studio.select(original)}
            activity.close();project.deleteRecursively()
        }
    }
}
