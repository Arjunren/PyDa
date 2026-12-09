package dev.pystudio

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class NetworkTest {
    @Test fun downloadRuntimeAndInstallFromPyPI() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("network")=="true")
        val device=InstrumentationRegistry.getInstrumentation()
        val app=device.targetContext
        val root=File(app.cacheDir,"network-test-"+System.nanoTime()).apply {mkdirs()}
        val term=Terminal(app,2)
        try {
            val spec=RuntimeStore(app).catalog.last()
            python(app).getModule("distributions").callAttr("install",root.path,spec.description.toString(),spec.abi)
            assertTrue(root.resolve(spec.release).resolve("integrity.json").isFile)
            device.runOnMainSync {term.send(root,"pip install colorama==0.4.6")}
            val deadline=android.os.SystemClock.elapsedRealtime()+90000
            while(term.busy && android.os.SystemClock.elapsedRealtime()<deadline)Thread.sleep(100)
            assertEquals(term.output,"Exit 0",term.status)
            assertTrue(root.resolve(".packages/colorama").isDirectory)
        } finally {
            device.runOnMainSync {term.stop()}
            root.deleteRecursively()
        }
    }
}
