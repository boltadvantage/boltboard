// SPDX-License-Identifier: GPL-3.0-only
// BoltBoard: one-time setup for voice typing (microphone permission + speech model download).
package helium314.keyboard.latin.voice

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.Theme
import kotlin.concurrent.thread

class VoiceSetupActivity : ComponentActivity() {
    private var micGranted by mutableStateOf(false)
    private var modelReady by mutableStateOf(false)
    private var downloading by mutableStateOf(false)
    private var progress by mutableFloatStateOf(0f)
    private var error by mutableStateOf<String?>(null)
    @Volatile private var cancelled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        refresh()
        enableEdgeToEdge()
        setContent {
            Theme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
                    Column(
                        modifier = Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(stringResource(R.string.boltboard_voice_setup_title), style = MaterialTheme.typography.headlineMedium)
                        Text(stringResource(R.string.boltboard_voice_setup_info))
                        if (micGranted) Text(stringResource(R.string.boltboard_voice_mic_granted))
                        else Button(onClick = { launcher.launch(Manifest.permission.RECORD_AUDIO) }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.boltboard_voice_mic_permission))
                        }
                        when {
                            modelReady -> Text(stringResource(R.string.boltboard_voice_downloaded))
                            downloading -> {
                                Text(stringResource(R.string.boltboard_voice_downloading, (progress * 100).toInt()))
                                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                            }
                            else -> Button(onClick = { startDownload() }, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.boltboard_voice_download))
                            }
                        }
                        error?.let { Text(stringResource(R.string.boltboard_voice_download_failed, it), color = MaterialTheme.colorScheme.error) }
                        if (micGranted && modelReady) {
                            Text(stringResource(R.string.boltboard_voice_ready), style = MaterialTheme.typography.titleMedium)
                            Button(onClick = { finish() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(android.R.string.ok)) }
                        }
                        if (modelReady) OutlinedButton(onClick = {
                            VoiceEngine.release()
                            VoiceModel.delete(this@VoiceSetupActivity)
                            refresh()
                        }) { Text(stringResource(R.string.boltboard_voice_delete_model)) }
                        Text(stringResource(R.string.boltboard_voice_credits), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        cancelled = true
        super.onDestroy()
    }

    private fun refresh() {
        micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        modelReady = VoiceModel.isReady(this)
    }

    private fun startDownload() {
        if (downloading) return
        downloading = true
        error = null
        progress = 0f
        cancelled = false
        thread(name = "boltboard-voice-download") {
            var lastPct = -1
            val result = runCatching {
                VoiceModel.download(applicationContext, progress = { p ->
                    val pct = (p * 100).toInt()
                    if (pct != lastPct) {
                        lastPct = pct
                        runOnUiThread { progress = p }
                    }
                }, isCancelled = { cancelled })
            }
            runOnUiThread {
                downloading = false
                result.onFailure {
                    Log.w("VoiceSetup", "download failed", it)
                    error = it.message ?: it.javaClass.simpleName
                }
                refresh()
            }
        }
    }
}
