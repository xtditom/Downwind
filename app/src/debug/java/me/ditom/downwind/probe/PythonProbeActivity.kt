package me.ditom.downwind.probe

import android.os.Bundle
import android.os.CancellationSignal
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import me.ditom.downwind.ui.theme.DownwindTheme

class PythonProbeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DownwindTheme {
                var running by remember { mutableStateOf(false) }
                var report by remember { mutableStateOf("Ready. Python is idle.") }
                var showMetadata by remember { mutableStateOf(false) }
                var metadataUrl by remember { mutableStateOf("") }
                var metadataCancellation by remember { mutableStateOf<CancellationSignal?>(null) }
                val showResult: (String) -> Unit = { result ->
                    runOnUiThread {
                        if (!isDestroyed) {
                            report = result
                            running = false
                            metadataCancellation = null
                        }
                    }
                }
                Scaffold { insets ->
                    Column(
                        modifier = Modifier.fillMaxSize().padding(insets).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Embedded Python probe", style = MaterialTheme.typography.headlineSmall)
                        if (!showMetadata) {
                            Button(
                                enabled = !running,
                                onClick = {
                                    running = true
                                    report = "Running Python probe…"
                                    PythonProbe.run(applicationContext, showResult)
                                },
                            ) {
                                Text("Run Probe")
                            }
                            Button(
                                enabled = !running,
                                onClick = {
                                    running = true
                                    report = "Running media probe…"
                                    PythonProbe.runMedia(applicationContext, showResult)
                                },
                            ) {
                                Text("Run Media Probe")
                            }
                            Button(
                                enabled = !running,
                                onClick = {
                                    running = true
                                    report = "Running JavaScript probe…"
                                    PythonProbe.runJavaScript(applicationContext, showResult)
                                },
                            ) {
                                Text("Run JavaScript Probe")
                            }
                            Button(
                                enabled = !running,
                                onClick = {
                                    running = true
                                    report = "Running TLS probe…"
                                    PythonProbe.runTls(applicationContext, showResult)
                                },
                            ) {
                                Text("Run TLS Probe")
                            }
                            Button(
                                enabled = !running,
                                onClick = {
                                    running = true
                                    report = "Running HTTPS probe…"
                                    PythonProbe.runHttps(applicationContext, showResult)
                                },
                            ) {
                                Text("Run HTTPS Probe")
                            }
                            Button(
                                enabled = !running,
                                onClick = {
                                    running = true
                                    report = "Running engine probe…"
                                    PythonProbe.runEngine(applicationContext, showResult)
                                },
                            ) {
                                Text("Run Engine Probe")
                            }
                            Button(
                                enabled = !running,
                                onClick = {
                                    running = true
                                    report = "Running isolation probe…"
                                    IsolationProbe.run(applicationContext, showResult)
                                },
                            ) {
                                Text("Run Isolation Probe")
                            }
                            Button(
                                enabled = !running,
                                onClick = {
                                    running = true
                                    report = "Running isolated engine probe…"
                                    PythonProbe.runIsolatedEngine(applicationContext, showResult)
                                },
                            ) {
                                Text("Run Isolated Engine Probe")
                            }
                        }
                        Button(onClick = { showMetadata = !showMetadata }, enabled = !running) {
                            Text("Metadata Preflight")
                        }
                        if (showMetadata) {
                            OutlinedTextField(
                                value = metadataUrl,
                                onValueChange = { metadataUrl = it.take(1024) },
                                label = { Text("Public YouTube video URL") },
                                enabled = !running,
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                            )
                            fun runMetadata(url: String?) {
                                val signal = CancellationSignal()
                                metadataCancellation = signal
                                running = true
                                report = "Running metadata preflight…"
                                PythonProbe.runMetadataPreflight(applicationContext, url, signal, showResult)
                            }
                            Button(enabled = !running, onClick = { runMetadata(null) }) {
                                Text("Run Offline Metadata Probe")
                            }
                            Button(enabled = !running && metadataUrl.isNotBlank(), onClick = { runMetadata(metadataUrl) }) {
                                Text("Check Live Request Gate")
                            }
                            metadataCancellation?.let { signal ->
                                Button(onClick = signal::cancel) { Text("Cancel Metadata Probe") }
                            }
                        }
                        Text(
                            text = report,
                            modifier = Modifier.verticalScroll(rememberScrollState()),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}
