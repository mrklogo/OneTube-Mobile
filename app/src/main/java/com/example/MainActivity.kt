package com.example

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.ui.OneTubeApp
import com.example.ui.OneTubeViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private val viewModel: OneTubeViewModel by viewModels {
        OneTubeViewModel.factory((application as OneTubeApplication).container)
    }

    private val _isInPiPMode = MutableStateFlow(false)
    val isInPiPMode = _isInPiPMode.asStateFlow()

    private var pipReceiverRegistered = false

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_PIP_PLAY_PAUSE -> viewModel.playerController.togglePlayPause()
                ACTION_PIP_NEXT -> viewModel.playerController.playNextInQueue()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val filter = IntentFilter().apply {
                addAction(ACTION_PIP_PLAY_PAUSE)
                addAction(ACTION_PIP_NEXT)
            }
            ContextCompat.registerReceiver(
                this,
                pipActionReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            pipReceiverRegistered = true
        }

        // Keep PiP parameters (aspect ratio, auto-enter on API 31+, Play/Pause & Next actions) synced with playback
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            lifecycleScope.launch {
                viewModel.playerController.state.collect { st ->
                    val autoEnter = st.currentVideoId != null && st.isPlaying && !st.isMinimized
                    val hasNext = st.queue.size > 1 && st.queueIndex + 1 < st.queue.size
                    updatePipParams(autoEnter = autoEnter, isPlaying = st.isPlaying, hasNext = hasNext)
                }
            }
        }

        setContent {
            OneTubeApp(
                viewModel = viewModel,
                isInPiPModeFlow = isInPiPMode,
                onRequestPiP = { enterSystemPiP() }
            )
        }
    }

    override fun onDestroy() {
        if (pipReceiverRegistered) {
            runCatching { unregisterReceiver(pipActionReceiver) }
            pipReceiverRegistered = false
        }
        super.onDestroy()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O until Build.VERSION_CODES.S) {
            val st = viewModel.playerController.state.value
            if (st.currentVideoId != null && st.isPlaying && !st.isMinimized) {
                enterSystemPiP()
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        _isInPiPMode.value = isInPictureInPictureMode
    }

    private fun supportsPiP(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    private fun buildPipParams(
        autoEnter: Boolean,
        isPlaying: Boolean,
        hasNext: Boolean
    ): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null

        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val playPauseIntent = PendingIntent.getBroadcast(
            this,
            1001,
            Intent(ACTION_PIP_PLAY_PAUSE).setPackage(packageName),
            flags
        )
        val playPauseLabel = getString(if (isPlaying) R.string.player_pause else R.string.player_play)
        val playPauseIcon = Icon.createWithResource(
            this,
            if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )

        val actions = mutableListOf(
            RemoteAction(playPauseIcon, playPauseLabel, playPauseLabel, playPauseIntent)
        )

        if (hasNext) {
            val nextIntent = PendingIntent.getBroadcast(
                this,
                1002,
                Intent(ACTION_PIP_NEXT).setPackage(packageName),
                flags
            )
            val nextLabel = getString(R.string.player_next)
            actions.add(
                RemoteAction(
                    Icon.createWithResource(this, android.R.drawable.ic_media_next),
                    nextLabel,
                    nextLabel,
                    nextIntent
                )
            )
        }

        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(actions)
        val decor = window?.decorView
        if (decor != null && decor.width > 0 && decor.height > 0) {
            val videoHeight = (decor.width * 9 / 16).coerceAtMost(decor.height)
            builder.setSourceRectHint(Rect(0, 0, decor.width, videoHeight))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun updatePipParams(autoEnter: Boolean, isPlaying: Boolean, hasNext: Boolean) {
        if (!supportsPiP() || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val params = buildPipParams(autoEnter, isPlaying, hasNext) ?: return
        runCatching { setPictureInPictureParams(params) }
    }

    fun enterSystemPiP() {
        if (!supportsPiP() || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val st = viewModel.playerController.state.value
        val hasNext = st.queue.size > 1 && st.queueIndex + 1 < st.queue.size
        val params = buildPipParams(autoEnter = true, isPlaying = st.isPlaying, hasNext = hasNext) ?: return
        runCatching { enterPictureInPictureMode(params) }
    }

    companion object {
        private const val ACTION_PIP_PLAY_PAUSE = "com.example.onetube.PIP_PLAY_PAUSE"
        private const val ACTION_PIP_NEXT = "com.example.onetube.PIP_NEXT"
    }
}
