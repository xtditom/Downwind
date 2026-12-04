package me.ditom.downwind.probe

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.os.CancellationSignal
import android.widget.Toast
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import me.ditom.downwind.download.DownloadJob
import me.ditom.downwind.download.DownloadOutcome
import me.ditom.downwind.download.DownloadResult
import me.ditom.downwind.download.DownloadStage
import me.ditom.downwind.download.DownloadStart
import me.ditom.downwind.download.DownloadUpdate
import me.ditom.downwind.storage.MediaPublisher
import me.ditom.downwind.transfer.TransferFailure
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
                var showDownload by remember { mutableStateOf(false) }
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
                        modifier = Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Embedded Python probe", style = MaterialTheme.typography.headlineSmall)
                        Button(onClick = { showDownload = !showDownload }, enabled = !running) {
                            Text(if (showDownload) "Back to probes" else "Controlled Download and Save")
                        }
                        if (showDownload) {
                            ControlledDownloadPanel { running = it }
                        } else if (!showMetadata) {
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
                        if (!showDownload) {
                            Button(onClick = { showMetadata = !showMetadata }, enabled = !running) {
                                Text("Metadata Preflight")
                            }
                        }
                        if (!showDownload && showMetadata) {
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
                        if (!showDownload) {
                            Text(text = report, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun ControlledDownloadPanel(onRunning: (Boolean) -> Unit) {
        var job by remember { mutableStateOf<DownloadJob?>(null) }
        var update by remember { mutableStateOf<DownloadUpdate?>(null) }
        var result by remember { mutableStateOf<DownloadResult?>(null) }
        var used by remember { mutableStateOf(ControlledDownload.used(applicationContext)) }
        var startMessage by remember { mutableStateOf<String?>(null) }
        var cancelling by remember { mutableStateOf(false) }
        var disposed by remember { mutableStateOf(false) }
        DisposableEffect(Unit) {
            onDispose {
                disposed = true
                job?.cancel()
            }
        }

        Text(ControlledDownload.FILE_NAME, style = MaterialTheme.typography.titleMedium)
        Button(enabled = job == null && !used, onClick = {
            result = null
            startMessage = null
            update = DownloadUpdate(DownloadStage.PREPARING)
            when (val start = ControlledDownload.start(applicationContext, { event ->
                runOnUiThread { if (!disposed && !isDestroyed) update = event }
            }, { completed ->
                runOnUiThread {
                    if (!disposed && !isDestroyed) {
                        result = completed
                        used = ControlledDownload.used(applicationContext)
                        job = null
                        cancelling = false
                        onRunning(false)
                    }
                }
            })) {
                is DownloadStart.Accepted -> {
                    job = start.job
                    onRunning(true)
                }
                DownloadStart.Busy -> startMessage = "A download is already running."
                DownloadStart.Unavailable -> startMessage = "The download worker is unavailable."
            }
        }) { Text("Download and Save Reference") }

        if (job != null) {
            val stage = when (update?.stage) {
                DownloadStage.TRANSFERRING -> "Downloading"
                DownloadStage.VALIDATING -> "Checking SHA-256 and media"
                DownloadStage.PROCESSING -> "Processing media"
                DownloadStage.PUBLISHING -> "Saving to Downloads"
                else -> "Preparing Python and download engine"
            }
            Text(if (cancelling) "Cancelling…" else stage)
            update?.progress?.let { progress ->
                val total = progress.totalBytes
                Text(if (total != null) "${progress.downloadedBytes} / $total bytes" else "${progress.downloadedBytes} bytes")
            }
            Button(enabled = !cancelling, onClick = { cancelling = true; job?.cancel() }) { Text("Cancel Download") }
        } else if (result == null) {
            Text(startMessage ?: if (used) "The controlled attempt has been used." else "Ready for the approved transfer.")
        }

        result?.let { completed ->
            val outcome = completed.outcome
            Text(when (outcome) {
                is DownloadOutcome.Saved -> "Saved ${outcome.publication.displayName} to ${MediaPublisher.DESTINATION}"
                is DownloadOutcome.SavedWithoutMetadata -> "Saved to ${MediaPublisher.DESTINATION} (final filename unavailable)"
                is DownloadOutcome.Cancelled -> "Download cancelled."
                is DownloadOutcome.TransferFailed -> when (outcome.reason) {
                    TransferFailure.TLS -> "Could not verify the HTTPS connection."
                    TransferFailure.ARTIFACT_MISMATCH -> "The reference file did not match the expected artifact."
                    TransferFailure.DEADLINE -> "The download timed out."
                    TransferFailure.POLICY_DENIED -> "The reference request was denied or its approval was already used."
                    else -> "Transfer failed (${outcome.reason.name.lowercase().replace('_', ' ')})."
                }
                is DownloadOutcome.PublicationFailed -> "Could not save to Downloads (${outcome.failure.reason.name.lowercase().replace('_', ' ')})."
                is DownloadOutcome.PostprocessingFailed -> "Could not process media (${outcome.failure.reason.name.lowercase().replace('_', ' ')})."
            })
            if (completed.stagingCleanupFailed) Text("Private staging cleanup could not be confirmed.")
            if ((outcome is DownloadOutcome.Cancelled && outcome.pendingCleanupUnconfirmed != null) ||
                (outcome is DownloadOutcome.PublicationFailed && outcome.failure.cleanupUnconfirmed != null)
            ) Text("Pending Downloads entry cleanup could not be confirmed.")
            val publication = (outcome as? DownloadOutcome.Saved)?.publication
            if (publication != null) {
                Text("${publication.bytes} bytes")
                Button(onClick = {
                    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(publication.uri, publication.mimeType)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    try {
                        startActivity(intent)
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(this, "Open the file from Downloads.", Toast.LENGTH_SHORT).show()
                    } catch (_: SecurityException) {
                        Toast.makeText(this, "Open the file from Downloads.", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Open Saved File") }
            }
        }
    }
}
