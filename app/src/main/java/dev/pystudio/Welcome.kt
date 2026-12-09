package dev.pystudio

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable fun Welcome(s: Studio) {
    var dark by rememberSaveable { mutableStateOf(s.dark) }
    var font by rememberSaveable { mutableIntStateOf(s.font) }
    var indent by rememberSaveable { mutableStateOf(s.indent) }
    fun finish(applyChoices: Boolean) {
        if (applyChoices) {
            s.dark = dark
            s.font = font
            s.indent = indent
            s.settings()
        }
        s.prefs.edit().putBoolean("welcomeComplete", true).apply()
        s.welcome = false
    }
    AlertDialog(onDismissRequest = { finish(false) },
        title = { Text("Welcome to PyDa") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Make this Python workspace yours. You can change these choices later in Settings.")
            Label("Theme")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(dark, { dark = true }, { Text("Dark") })
                FilterChip(!dark, { dark = false }, { Text("Light") })
            }
            Text("Editor font · $font sp")
            Slider(font.toFloat(), { font = it.toInt() }, valueRange = 10f..26f, steps = 15)
            Text("print('Hello, PyDa')", fontFamily = mono, fontSize = font.sp)
            Label("Indentation")
            Column {
                listOf("  ", "    ", "        ", "\t").chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pair.forEach { value ->
                            FilterChip(indent == value, { indent = value },
                                { Text(if (value == "\t") "Tab" else "${value.length} spaces") })
                        }
                    }
                }
            }
        } },
        confirmButton = { Button({ finish(true) }) { Text("Open workspace") } },
        dismissButton = { TextButton({ finish(false) }) { Text("Skip setup") } })
}
