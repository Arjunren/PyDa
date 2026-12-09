package dev.pystudio

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class StudioTest {
    @Test fun blocks() {
        for (unit in listOf("  ","    ","        ","\t")) {
            assertEquals(unit,indentation("if True:",unit))
            assertEquals(unit+unit,indentation(unit+"def f():  # suite",unit))
            assertEquals(unit,indentation("numbers = [",unit))
            assertEquals("",indentation(unit+"return 7",unit))
        }
    }
    @Test fun files() {
        val base=Files.createTempDirectory("studio").toFile()
        try {
            val root=ProjectStore(base).create("work","print(1)")
            val script=root.child("main.py")
            assertEquals("print(1)",script.readText())
            script.writeSafe("print(2)")
            assertEquals("print(2)",script.readText())
            assertTrue(runCatching{root.child("../secret")}.isFailure)
            assertTrue(runCatching{root.fresh("main.py")}.isFailure)
        } finally {base.deleteRecursively()}
    }
}
