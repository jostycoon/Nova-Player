package com.novaplayer.offline

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.media.audiofx.Equalizer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Rational
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

@UnstableApi
class PlayerActivity : ComponentActivity() {
    private lateinit var root: LinearLayout
    private lateinit var toolbar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var playerView: PlayerView
    private lateinit var titleText: TextView
    private lateinit var repeatButton: Button
    private lateinit var timerButton: Button
    private lateinit var orientationButton: Button
    private var player: ExoPlayer? = null
    private var mediaUris: ArrayList<String> = arrayListOf()
    private var mediaTitles: ArrayList<String> = arrayListOf()
    private var startIndex: Int = 0
    private var pickingSubtitle = false
    private var lastResumePromptUri: String? = null
    private var sleepTimerRunnable: Runnable? = null
    private var sleepTimerMinutes: Int = 0
    private var equalizer: Equalizer? = null
    private lateinit var historyStore: HistoryStore

    private val progressHandler = Handler(Looper.getMainLooper())
    private val sleepHandler = Handler(Looper.getMainLooper())
    private val saveProgressRunnable = object : Runnable {
        override fun run() {
            savePlaybackProgress()
            if (player != null) progressHandler.postDelayed(this, 5_000L)
        }
    }

    private val chooseSubtitle = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) attachExternalSubtitle(uri) else pickingSubtitle = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        historyStore = HistoryStore(this)
        mediaUris = intent.getStringArrayListExtra(EXTRA_URIS) ?: arrayListOf()
        mediaTitles = intent.getStringArrayListExtra(EXTRA_TITLES) ?: arrayListOf()
        startIndex = intent.getIntExtra(EXTRA_INDEX, 0).coerceIn(0, (mediaUris.size - 1).coerceAtLeast(0))
        if (mediaUris.isEmpty()) {
            finish()
            return
        }
        // Respect the Android user's screen-rotation setting when playback opens.
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
        buildPlayerScreen()
        initializePlayer()
    }

    private fun buildPlayerScreen() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }

        toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(11), dp(7), dp(11), dp(7))
            setBackgroundColor(Color.rgb(13, 15, 23))
        }
        toolbar.addView(makeButton("‹") { finish() }, LinearLayout.LayoutParams(dp(42), dp(42)))
        titleText = TextView(this).apply {
            text = mediaTitles.getOrNull(startIndex) ?: "NOVA Player"
            textSize = 14f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(dp(10), 0, dp(8), 0)
        }
        toolbar.addView(titleText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        toolbar.addView(makeButton("⋯") { showMoreSheet() }, LinearLayout.LayoutParams(dp(46), dp(42)))
        root.addView(toolbar)

        playerView = PlayerView(this).apply {
            useController = true
            controllerShowTimeoutMs = 4_000
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            setBackgroundColor(Color.BLACK)
            keepScreenOn = true
            setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility ->
                setPlaybackChromeVisibility(visibility == View.VISIBLE)
            })
        }
        root.addView(playerView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(7), dp(10), dp(7))
            setBackgroundColor(Color.rgb(13, 15, 23))
        }
        bottomBar.addView(makeButton("Daftar") { showQueueSheet() }, bottomButtonParams())
        bottomBar.addView(makeButton("Zoom") { showResizeSheet() }, bottomButtonParams())
        orientationButton = makeButton("Lanskap ↻") { toggleScreenOrientation() }
        bottomBar.addView(orientationButton, bottomButtonParams())
        repeatButton = makeButton("Ulang: Mati") { cycleRepeatMode() }
        bottomBar.addView(repeatButton, bottomButtonParams())
        timerButton = makeButton("Timer") { showSleepTimerSheet() }
        bottomBar.addView(timerButton, bottomButtonParams())
        updateOrientationButton()
        root.addView(bottomBar)
        setContentView(root)
    }

    /**
     * Keeps the app toolbar and bottom actions in sync with Media3's playback controls.
     * A tap on the empty player surface toggles the Media3 controller, which calls the listener above.
     */
    private fun setPlaybackChromeVisibility(controllerVisible: Boolean) {
        val shouldShow = controllerVisible && !isInPictureInPictureMode
        toolbar.visibility = if (shouldShow) View.VISIBLE else View.GONE
        if (::bottomBar.isInitialized) {
            bottomBar.visibility = if (shouldShow) View.VISIBLE else View.GONE
        }
    }

    private fun initializePlayer() {
        val exoPlayer = ExoPlayer.Builder(this)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .build()
        player = exoPlayer
        // In the default repeat-off mode, pause at each video's end instead of auto-advancing.
        exoPlayer.setPauseAtEndOfMediaItems(true)
        playerView.player = exoPlayer

        val mediaItems = mediaUris.mapIndexed { index, uriString ->
            MediaItem.Builder()
                .setUri(Uri.parse(uriString))
                .setMediaId(index.toString())
                .setMediaMetadata(
                    androidx.media3.common.MediaMetadata.Builder()
                        .setTitle(mediaTitles.getOrNull(index) ?: "Video ${index + 1}")
                        .build()
                )
                .build()
        }

        exoPlayer.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val index = exoPlayer.currentMediaItemIndex
                titleText.text = mediaTitles.getOrNull(index) ?: mediaItem?.mediaMetadata?.title ?: "NOVA Player"
                mediaItem?.localConfiguration?.uri?.let { historyStore.add(it) }
                lastResumePromptUri = null
                updatePlaybackButtons()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) maybePromptResume()
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                updatePlaybackButtons()
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                updatePlaybackButtons()
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                Toast.makeText(this@PlayerActivity, "Video tidak dapat diputar: ${error.errorCodeName}", Toast.LENGTH_LONG).show()
            }
        })

        exoPlayer.setMediaItems(mediaItems, startIndex, 0L)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        playerView.showController()
        mediaUris.getOrNull(startIndex)?.let {
            historyStore.add(Uri.parse(it))
            lastResumePromptUri = null
        }
        updatePlaybackButtons()
        progressHandler.removeCallbacks(saveProgressRunnable)
        progressHandler.postDelayed(saveProgressRunnable, 5_000L)
    }

    private fun maybePromptResume() {
        val current = player ?: return
        val uri = mediaUris.getOrNull(current.currentMediaItemIndex)?.let(Uri::parse) ?: return
        val key = uri.toString()
        if (lastResumePromptUri == key) return
        lastResumePromptUri = key
        val bookmark = historyStore.playbackBookmark(uri) ?: return
        val duration = current.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: bookmark.durationMs
        if (duration > 0L && duration - bookmark.positionMs < 15_000L) return
        NovaActionSheet.show(
            this,
            "Lanjutkan menonton?",
            "Terakhir berhenti di ${formatDuration(bookmark.positionMs)}.",
            listOf(
                NovaActionSheet.Action("Lanjutkan video", "Mulai dari posisi terakhir", selected = true) {
                    current.seekTo(bookmark.positionMs)
                    current.playWhenReady = true
                },
                NovaActionSheet.Action("Mulai dari awal", "Putar video dari detik pertama") {
                    historyStore.clearPlaybackPosition(uri)
                    current.seekTo(0L)
                    current.playWhenReady = true
                }
            )
        )
    }

    private fun savePlaybackProgress() {
        val current = player ?: return
        val index = current.currentMediaItemIndex
        val rawUri = mediaUris.getOrNull(index) ?: return
        val duration = current.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        historyStore.savePlaybackPosition(Uri.parse(rawUri), current.currentPosition, duration)
    }

    private fun showMoreSheet() {
        val current = player ?: return
        val speed = current.playbackParameters.speed
        val repeatLabel = when (current.repeatMode) {
            Player.REPEAT_MODE_ONE -> "Satu video"
            Player.REPEAT_MODE_ALL -> "Semua video"
            else -> "Mati"
        }
        val actions = listOf(
            NovaActionSheet.Action("Subtitle video", "Pilih subtitle yang tersedia di dalam video") { showTrackPicker(C.TRACK_TYPE_TEXT) },
            NovaActionSheet.Action("Tambahkan subtitle lokal", "Buka file SRT, VTT, atau TTML dari perangkat") {
                pickingSubtitle = true
                chooseSubtitle.launch(arrayOf("text/*", "application/*"))
            },
            NovaActionSheet.Action("Trek audio", "Ganti bahasa audio jika tersedia") { showTrackPicker(C.TRACK_TYPE_AUDIO) },
            NovaActionSheet.Action("Kecepatan pemutaran", "Sekarang ${"%.2f".format(speed)}×") { showSpeedSheet() },
            NovaActionSheet.Action("Ukuran dan zoom video", "Sesuaikan video dengan layar") { showResizeSheet() },
            NovaActionSheet.Action("Putar posisi layar", "Sekarang ${if (isCurrentLandscape()) "lanskap" else "potret"}; tekan untuk beralih") { toggleScreenOrientation() },
            NovaActionSheet.Action("Ikuti pengaturan rotasi sistem", "Gunakan pengaturan Auto-rotate Android") { followSystemOrientation() },
            NovaActionSheet.Action("Mode pengulangan", "Sekarang: $repeatLabel") { showRepeatSheet() },
            NovaActionSheet.Action(if (current.shuffleModeEnabled) "Matikan acak" else "Acak daftar putar", if (current.shuffleModeEnabled) "Urutan acak sedang aktif" else "Putar video dalam urutan acak", selected = current.shuffleModeEnabled) {
                current.shuffleModeEnabled = !current.shuffleModeEnabled
                updatePlaybackButtons()
            },
            NovaActionSheet.Action("Pengatur waktu", if (sleepTimerMinutes > 0) "Berhenti dalam $sleepTimerMinutes menit" else "Matikan pemutaran otomatis setelah waktu tertentu") { showSleepTimerSheet() },
            NovaActionSheet.Action("Equalizer", "Pilih preset suara jika perangkat mendukung") { showEqualizerSheet() },
            NovaActionSheet.Action("Daftar putar", "Lihat video berikutnya") { showQueueSheet() },
            NovaActionSheet.Action("Informasi video", "Judul, posisi, dan durasi pemutaran") { showCurrentVideoInfo() }
        )
        NovaActionSheet.show(this, "Pengaturan pemutar", "Semua pengaturan berlaku secara lokal.", actions)
    }

    private fun showSpeedSheet() {
        val current = player ?: return
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        NovaActionSheet.show(this, "Kecepatan pemutaran", "Pilih kecepatan yang nyaman.", speeds.map { speed ->
            val label = if (speed == 1.0f) "Normal · 1.0×" else "${speed}×"
            NovaActionSheet.Action(label, selected = current.playbackParameters.speed == speed) {
                current.playbackParameters = PlaybackParameters(speed)
            }
        })
    }

    private fun showResizeSheet() {
        val modes = listOf(
            Triple("Sesuaikan layar (Fit)", "Seluruh video terlihat. Rasio asli dipertahankan; bisa ada ruang kosong di sisi layar.", AspectRatioFrameLayout.RESIZE_MODE_FIT),
            Triple("Perbesar memenuhi layar (Crop / Zoom)", "Video memenuhi area pemutar. Sebagian tepi dapat terpotong agar tidak gepeng.", AspectRatioFrameLayout.RESIZE_MODE_ZOOM),
            Triple("Isi seluruh area (Stretch)", "Memenuhi area pemutar tanpa memotong, tetapi bentuk gambar bisa berubah.", AspectRatioFrameLayout.RESIZE_MODE_FILL)
        )
        NovaActionSheet.show(this, "Ukuran dan zoom video", "Pilih sesuai bentuk layar dan kenyamananmu. Kamu dapat menggantinya kapan saja.", modes.map { (label, detail, mode) ->
            NovaActionSheet.Action(label, detail, selected = playerView.resizeMode == mode) {
                playerView.resizeMode = mode
                Toast.makeText(this, "$label diterapkan", Toast.LENGTH_SHORT).show()
            }
        })
    }

    private fun showRepeatSheet() {
        val current = player ?: return
        val options = listOf(
            Triple("Mati", "Daftar berhenti setelah video terakhir", Player.REPEAT_MODE_OFF),
            Triple("Ulang satu video", "Video saat ini diputar berulang", Player.REPEAT_MODE_ONE),
            Triple("Ulang semua", "Daftar diputar kembali dari awal", Player.REPEAT_MODE_ALL)
        )
        NovaActionSheet.show(this, "Mode pengulangan", "Pilih cara daftar video diulang.", options.map { (label, detail, mode) ->
            NovaActionSheet.Action(label, detail, selected = current.repeatMode == mode) {
                setRepeatMode(mode)
            }
        })
    }

    private fun isCurrentLandscape(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /**
     * Quick manual rotation: portrait <-> landscape.
     * The user can return to Android's system rotation policy from the More menu.
     */
    private fun toggleScreenOrientation() {
        val target = if (isCurrentLandscape()) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        requestedOrientation = target
        Toast.makeText(
            this,
            if (target == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE) "Mode lanskap diaktifkan" else "Mode potret diaktifkan",
            Toast.LENGTH_SHORT
        ).show()
        updateOrientationButton()
    }

    private fun followSystemOrientation() {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
        updateOrientationButton()
        Toast.makeText(this, "Rotasi mengikuti pengaturan sistem", Toast.LENGTH_SHORT).show()
    }

    private fun updateOrientationButton() {
        if (!::orientationButton.isInitialized) return
        orientationButton.text = if (isCurrentLandscape()) "Potret ↻" else "Lanskap ↻"
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateOrientationButton()
        if (::playerView.isInitialized) playerView.post { playerView.requestLayout() }
    }

    private fun cycleRepeatMode() {
        val current = player ?: return
        val nextMode = when (current.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL
            else -> Player.REPEAT_MODE_OFF
        }
        setRepeatMode(nextMode)
    }

    private fun setRepeatMode(mode: Int) {
        val current = player ?: return
        current.repeatMode = mode
        // Explicit repeat modes override the default pause-at-end behavior.
        current.setPauseAtEndOfMediaItems(mode == Player.REPEAT_MODE_OFF)
        updatePlaybackButtons()
    }

    private fun updatePlaybackButtons() {
        if (::repeatButton.isInitialized) {
            repeatButton.text = "Ulang: " + when (player?.repeatMode) {
                Player.REPEAT_MODE_ONE -> "1"
                Player.REPEAT_MODE_ALL -> "Semua"
                else -> "Mati"
            }
        }
        if (::timerButton.isInitialized) {
            timerButton.text = if (sleepTimerMinutes > 0) "${sleepTimerMinutes} mnt" else "Timer"
        }
    }

    private fun showSleepTimerSheet() {
        val options = listOf(0, 15, 30, 45, 60, 90)
        NovaActionSheet.show(this, "Pengatur waktu", "Pemutar akan berhenti otomatis setelah waktu yang dipilih.", options.map { minutes ->
            val label = if (minutes == 0) "Matikan timer" else "$minutes menit"
            NovaActionSheet.Action(label, selected = sleepTimerMinutes == minutes) {
                setSleepTimer(minutes)
            }
        })
    }

    private fun setSleepTimer(minutes: Int) {
        sleepTimerRunnable?.let { sleepHandler.removeCallbacks(it) }
        sleepTimerRunnable = null
        sleepTimerMinutes = minutes
        if (minutes > 0) {
            val task = Runnable {
                player?.pause()
                sleepTimerMinutes = 0
                sleepTimerRunnable = null
                updatePlaybackButtons()
                Toast.makeText(this, "Timer selesai. Video dijeda.", Toast.LENGTH_LONG).show()
            }
            sleepTimerRunnable = task
            sleepHandler.postDelayed(task, minutes * 60_000L)
        }
        updatePlaybackButtons()
        Toast.makeText(this, if (minutes == 0) "Timer dimatikan" else "Timer $minutes menit diaktifkan", Toast.LENGTH_SHORT).show()
    }

    private fun showQueueSheet() {
        val current = player ?: return
        val items = mediaTitles.mapIndexed { index, title ->
            NovaActionSheet.Action(
                title = title,
                subtitle = if (index == current.currentMediaItemIndex) "Sedang diputar" else "Video ${index + 1}",
                selected = index == current.currentMediaItemIndex
            ) {
                current.seekTo(index, 0L)
                current.playWhenReady = true
            }
        }
        NovaActionSheet.show(this, "Daftar putar", "${mediaUris.size} video dalam antrean.", items)
    }

    private fun showCurrentVideoInfo() {
        val current = player ?: return
        val index = current.currentMediaItemIndex.coerceIn(0, (mediaTitles.size - 1).coerceAtLeast(0))
        val title = mediaTitles.getOrNull(index) ?: "Video"
        val position = current.currentPosition
        val duration = current.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        val uri = mediaUris.getOrNull(index).orEmpty()
        val details = "Posisi: ${formatDuration(position)}\nDurasi: ${if (duration > 0L) formatDuration(duration) else "Tidak tersedia"}\nSumber lokal: ${uri.substringBefore("?").take(120)}"
        NovaActionSheet.show(
            this,
            title,
            details,
            listOf(NovaActionSheet.Action("Mengerti", "Kembali ke pemutar video", onClick = {}))
        )
    }

    private fun showEqualizerSheet() {
        val current = player ?: return
        try {
            val sessionId = current.audioSessionId
            if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId == 0) {
                Toast.makeText(this, "Equalizer belum tersedia. Mulai putar video terlebih dahulu.", Toast.LENGTH_LONG).show()
                return
            }
            val effect = equalizer ?: Equalizer(0, sessionId).also {
                equalizer = it
                it.enabled = true
            }
            val actions = mutableListOf(
                NovaActionSheet.Action("Matikan equalizer", "Nonaktifkan efek suara", selected = !effect.enabled) {
                    effect.enabled = false
                }
            )
            for (index in 0 until effect.numberOfPresets.toInt()) {
                val presetName = try { effect.getPresetName(index.toShort()).toString() } catch (_: Exception) { "Preset ${index + 1}" }
                actions.add(NovaActionSheet.Action(presetName, selected = effect.enabled && effect.currentPreset.toInt() == index) {
                    effect.enabled = true
                    effect.usePreset(index.toShort())
                })
            }
            if (actions.size == 1) {
                Toast.makeText(this, "Preset equalizer tidak tersedia di perangkat ini.", Toast.LENGTH_LONG).show()
            } else {
                NovaActionSheet.show(this, "Equalizer", "Preset bawaan perangkat. Ketersediaan tergantung HP.", actions)
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Equalizer tidak didukung oleh perangkat ini.", Toast.LENGTH_LONG).show()
        }
    }

    private fun showTrackPicker(trackType: Int) {
        val current = player ?: return
        val groups = current.currentTracks.groups.filter { it.type == trackType }
        val options = mutableListOf<TrackOption>()
        options.add(TrackOption("Otomatis", null, null))
        if (trackType == C.TRACK_TYPE_TEXT) {
            options.add(TrackOption("Matikan subtitle", null, null, disable = true))
        }
        groups.forEachIndexed { groupIndex, group ->
            for (trackIndex in 0 until group.length) {
                if (!group.isTrackSupported(trackIndex)) continue
                val format = group.getTrackFormat(trackIndex)
                val language = format.language?.takeIf { it.isNotBlank() && it != "und" }
                val label = format.label?.takeIf { it.isNotBlank() } ?: language ?: format.sampleMimeType ?: "Trek ${trackIndex + 1}"
                val selected = group.isTrackSelected(trackIndex)
                options.add(TrackOption("$label${if (selected) " · Aktif" else ""}", groupIndex, trackIndex))
            }
        }
        if (options.size == 1 && groups.isEmpty()) {
            NovaActionSheet.show(
                this,
                if (trackType == C.TRACK_TYPE_AUDIO) "Trek audio" else "Subtitle",
                "Tidak ada pilihan tambahan di video ini.",
                listOf(NovaActionSheet.Action("Mengerti", onClick = {}))
            )
            return
        }
        val title = if (trackType == C.TRACK_TYPE_AUDIO) "Pilih trek audio" else "Pilih subtitle"
        NovaActionSheet.show(this, title, "Pilihan bergantung pada trek yang tersedia di video.", options.map { option ->
            NovaActionSheet.Action(option.label, selected = option.label.contains("Aktif")) {
                val builder = current.trackSelectionParameters.buildUpon()
                builder.clearOverridesOfType(trackType)
                builder.setTrackTypeDisabled(trackType, option.disable)
                if (option.groupIndex != null && option.trackIndex != null) {
                    val group = groups[option.groupIndex]
                    builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
                }
                current.trackSelectionParameters = builder.build()
            }
        })
    }

    private fun attachExternalSubtitle(uri: Uri) {
        pickingSubtitle = false
        val current = player ?: return
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) { }
        val path = uri.lastPathSegment.orEmpty()
        val contentType = contentResolver.getType(uri).orEmpty()
        val mime = when {
            contentType.contains("vtt", ignoreCase = true) || path.endsWith(".vtt", true) -> MimeTypes.TEXT_VTT
            contentType.contains("ttml", ignoreCase = true) || path.endsWith(".ttml", true) -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
        val subtitle = MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(mime)
            .setLanguage("und")
            .setLabel("Subtitle lokal")
            .build()
        val index = current.currentMediaItemIndex.coerceAtLeast(0)
        val position = current.currentPosition
        val wasPlaying = current.playWhenReady
        val updatedItems = (0 until current.mediaItemCount).map { itemIndex ->
            val old = current.getMediaItemAt(itemIndex)
            if (itemIndex == index) old.buildUpon().setSubtitleConfigurations(listOf(subtitle)).build() else old
        }
        current.setMediaItems(updatedItems, index, position)
        current.prepare()
        current.playWhenReady = wasPlaying
        Toast.makeText(this, "Subtitle lokal ditambahkan", Toast.LENGTH_SHORT).show()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val current = player ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && current.isPlaying) {
            try {
                enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build())
            } catch (_: IllegalStateException) { }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        playerView.useController = !isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            setPlaybackChromeVisibility(false)
        } else {
            playerView.showController()
            setPlaybackChromeVisibility(true)
        }
    }

    override fun onStop() {
        savePlaybackProgress()
        super.onStop()
        if (!pickingSubtitle && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !isInPictureInPictureMode)) releasePlayer()
    }

    override fun onDestroy() {
        releasePlayer()
        super.onDestroy()
    }

    private fun releasePlayer() {
        progressHandler.removeCallbacks(saveProgressRunnable)
        sleepTimerRunnable?.let { sleepHandler.removeCallbacks(it) }
        sleepTimerRunnable = null
        savePlaybackProgress()
        try { equalizer?.release() } catch (_: Exception) { }
        equalizer = null
        if (::playerView.isInitialized) playerView.player = null
        player?.release()
        player = null
    }

    private fun makeButton(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 11f
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(Color.rgb(43, 35, 68))
            cornerRadius = dp(12).toFloat()
        }
        setPadding(dp(7), 0, dp(7), 0)
        setOnClickListener { action() }
    }

    private fun bottomButtonParams() =
        LinearLayout.LayoutParams(0, dp(42), 1f).apply {
            marginStart = dp(2)
            marginEnd = dp(2)
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private data class TrackOption(
        val label: String,
        val groupIndex: Int?,
        val trackIndex: Int?,
        val disable: Boolean = false
    )

    companion object {
        const val EXTRA_URIS = "nova_media_uris"
        const val EXTRA_TITLES = "nova_media_titles"
        const val EXTRA_INDEX = "nova_start_index"
    }
}
