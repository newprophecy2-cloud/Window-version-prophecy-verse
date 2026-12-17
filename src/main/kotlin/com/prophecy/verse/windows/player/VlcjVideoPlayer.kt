package com.prophecy.verse.windows.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery
import uk.co.caprica.vlcj.player.base.TrackDescription
import uk.co.caprica.vlcj.player.component.EmbeddedMediaPlayerComponent
import java.io.File

class DesktopMediaController {
    private var component: EmbeddedMediaPlayerComponent? = null
    var vlcAvailable: Boolean = false
        private set

    fun attachOrCreate(): EmbeddedMediaPlayerComponent? {
        if (component != null) return component
        return runCatching {
            NativeDiscovery().discover()
            val c = EmbeddedMediaPlayerComponent()
            component = c
            vlcAvailable = true
            c
        }.getOrNull()
    }

    fun play(mrl: String, subtitleFile: File? = null) {
        val player = component?.mediaPlayer() ?: return
        if (subtitleFile != null && subtitleFile.exists()) {
            player.media().play(mrl, ":sub-file=${subtitleFile.absolutePath}")
        } else {
            player.media().play(mrl)
        }
    }

    fun togglePause() {
        component?.mediaPlayer()?.controls()?.pause()
    }

    fun stop() {
        component?.mediaPlayer()?.controls()?.stop()
    }

    fun seekTo(ms: Long) {
        runCatching { component?.mediaPlayer()?.controls()?.setTime(ms.coerceAtLeast(0L)) }
    }

    fun positionMs(): Long =
        runCatching { component?.mediaPlayer()?.status()?.time() ?: 0L }.getOrDefault(0L)

    fun durationMs(): Long =
        runCatching { component?.mediaPlayer()?.status()?.length() ?: 0L }.getOrDefault(0L)

    fun isPlaying(): Boolean =
        runCatching { component?.mediaPlayer()?.status()?.isPlaying ?: false }.getOrDefault(false)

    fun setVolume(vol: Int) {
        component?.mediaPlayer()?.audio()?.setVolume(vol.coerceIn(0, 150))
    }

    fun audioTracks(): List<TrackDescription> =
        runCatching { component?.mediaPlayer()?.audio()?.trackDescriptions().orEmpty() }.getOrDefault(emptyList())

    fun setAudioTrack(id: Int) {
        runCatching { component?.mediaPlayer()?.audio()?.setTrack(id) }
    }

    fun subtitleTracks(): List<TrackDescription> =
        runCatching { component?.mediaPlayer()?.subpictures()?.trackDescriptions().orEmpty() }.getOrDefault(emptyList())

    fun setSubtitleTrack(id: Int) {
        runCatching { component?.mediaPlayer()?.subpictures()?.setTrack(id) }
    }

    fun release() {
        runCatching { component?.release() }
        component = null
    }
}

@Composable
fun VlcjPlayerSurface(
    mrl: String,
    controller: DesktopMediaController,
    modifier: Modifier = Modifier,
) {
    var initError by remember { mutableStateOf<String?>(null) }
    val swingComp = remember(controller) {
        controller.attachOrCreate().also {
            if (it == null) {
                initError = "libVLC native library not detected. Install VLC Media Player (64-bit) or bundle libvlc alongside ProphecyVerse.exe."
            }
        }
    }

    DisposableEffect(mrl, swingComp) {
        if (swingComp != null && mrl.isNotBlank()) {
            controller.play(mrl)
        }
        onDispose {
            controller.stop()
        }
    }

    if (swingComp != null && initError == null) {
        SwingPanel(
            background = Color.Black,
            modifier = modifier.fillMaxSize(),
            factory = { swingComp },
        )
    } else {
        Box(
            modifier = modifier.fillMaxSize().background(Color(0xFF0A0B0F)).padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("VLCJ Playback Engine", color = Color(0xFF00E599), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Spacer(Modifier.height(8.dp))
                Text(
                    initError ?: "Initializing libVLC...",
                    color = Color(0xFFB4B8C4),
                    fontSize = 12.sp,
                )
            }
        }
    }
}
