package com.novaplayer.offline

import android.app.AlertDialog
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
    private lateinit var playerView: PlayerView
    private lateinit var titleText: TextView
    private var player: ExoPlayer? = null
    private var mediaUris: ArrayList<String> = arrayListOf()
    private var mediaTitles: ArrayList<String> = arrayListOf()
    private var startIndex: Int = 0
    private var pickingSubtitle = false
    private lateinit var historyStore: HistoryStore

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
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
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
            setPadding(dp(8), dp(6), dp(8), dp(6))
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
            setPadding(dp(8), 0, dp(6), 0)
        }
        toolbar.addView(titleText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        toolbar.addView(makeButton("Subs") { showTrackPicker(C.TRACK_TYPE_TEXT) })
        toolbar.addView(makeButton("File") {
            pickingSubtitle = true
            chooseSubtitle.launch(arrayOf("text/*", "application/*"))
        })
        toolbar.addView(makeButton("Audio") { showTrackPicker(C.TRACK_TYPE_AUDIO) })
        toolbar.addView(makeButton("Speed") { showSpeedPicker() })
        toolbar.addView(makeButton("Fit") { showResizePicker() })
        root.addView(toolbar)
        playerView = PlayerView(this).apply {
            useController = true
            controllerShowTimeoutMs = 3500
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            setBackgroundColor(Color.BLACK)
        }
        root.addView(playerView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun initializePlayer() {
        val exoPlayer = ExoPlayer.Builder(this)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .build()
        player = exoPlayer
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
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                Toast.makeText(this@PlayerActivity, "Video tidak dapat diputar: ${error.errorCodeName}", Toast.LENGTH_LONG).show()
            }
        })
        exoPlayer.setMediaItems(mediaItems, startIndex, 0L)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        mediaUris.getOrNull(startIndex)?.let { historyStore.add(Uri.parse(it)) }

        val gestureDetector = android.view.GestureDetector(this,
            object : android.view.GestureDetector.SimpleOnGestureListener() {
                override fun onDoubleTap(event: android.view.MotionEvent): Boolean {
                    val current = player ?: return false
                    if (event.x < playerView.width / 2f) {
                        current.seekBack()
                        Toast.makeText(this@PlayerActivity, "Mundur 10 detik", Toast.LENGTH_SHORT).show()
                    } else {
                        current.seekForward()
                        Toast.makeText(this@PlayerActivity, "Maju 10 detik", Toast.LENGTH_SHORT).show()
                    }
                    return true
                }
            })
        playerView.setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event)
            false
        }
    }

    private fun showSpeedPicker() {
        val speeds = floatArrayOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
        val labels = speeds.map { if (it == 1f) "Normal (1.0×)" else "${it}×" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Kecepatan pemutaran")
            .setItems(labels) { _, which -> player?.playbackParameters = PlaybackParameters(speeds[which]) }
            .show()
    }

    private fun showResizePicker() {
        val labels = arrayOf("Sesuai layar", "Zoom / potong tepi", "Rentangkan")
        val modes = intArrayOf(
            AspectRatioFrameLayout.RESIZE_MODE_FIT,
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
            AspectRatioFrameLayout.RESIZE_MODE_FILL
        )
        AlertDialog.Builder(this).setTitle("Ukuran video")
            .setItems(labels) { _, which -> playerView.resizeMode = modes[which] }
            .show()
    }

    private fun showTrackPicker(trackType: Int) {
        val current = player ?: return
        val groups = current.currentTracks.groups.filter { it.type == trackType }
        val options = mutableListOf<TrackOption>()
        options.add(TrackOption("Otomatis", null, null))
        if (trackType == C.TRACK_TYPE_TEXT) options.add(TrackOption("Matikan subtitle", null, null, disable = true))
        groups.forEachIndexed { groupIndex, group ->
            for (trackIndex in 0 until group.length) {
                if (!group.isTrackSupported(trackIndex)) continue
                val format = group.getTrackFormat(trackIndex)
                val language = format.language?.takeIf { it.isNotBlank() && it != "und" }
                val label = format.label?.takeIf { it.isNotBlank() } ?: language ?: format.sampleMimeType ?: "Trek ${trackIndex + 1}"
                val selected = group.isTrackSelected(trackIndex)
                options.add(TrackOption("$label${if (selected) "  ✓" else ""}", groupIndex, trackIndex))
            }
        }
        val title = if (trackType == C.TRACK_TYPE_AUDIO) "Pilih trek audio" else "Pilih subtitle"
        AlertDialog.Builder(this).setTitle(title)
            .setItems(options.map { it.label }.toTypedArray()) { _, which ->
                val option = options[which]
                val builder = current.trackSelectionParameters.buildUpon()
                builder.clearOverridesOfType(trackType)
                builder.setTrackTypeDisabled(trackType, option.disable)
                if (option.groupIndex != null && option.trackIndex != null) {
                    val group = groups[option.groupIndex]
                    builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
                }
                current.trackSelectionParameters = builder.build()
            }
            .show()
    }

    private fun attachExternalSubtitle(uri: Uri) {
        pickingSubtitle = false
        val current = player ?: return
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) { }
        val mime = when {
            contentResolver.getType(uri)?.contains("vtt", ignoreCase = true) == true -> MimeTypes.TEXT_VTT
            contentResolver.getType(uri)?.contains("ttml", ignoreCase = true) == true -> MimeTypes.APPLICATION_TTML
            uri.lastPathSegment?.endsWith(".vtt", true) == true -> MimeTypes.TEXT_VTT
            uri.lastPathSegment?.endsWith(".ttml", true) == true -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.APPLICATION_SUBRIP
        }
        val subtitle = MediaItem.SubtitleConfiguration.Builder(uri)
            .setMimeType(mime).setLanguage("und").setLabel("Subtitle lokal").build()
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
                val params = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
                enterPictureInPictureMode(params)
            } catch (_: IllegalStateException) { }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        toolbar.visibility = if (isInPictureInPictureMode) View.GONE else View.VISIBLE
        playerView.useController = !isInPictureInPictureMode
    }

    override fun onStop() {
        super.onStop()
        if (!pickingSubtitle && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !isInPictureInPictureMode)) releasePlayer()
    }

    override fun onDestroy() {
        releasePlayer()
        super.onDestroy()
    }

    private fun releasePlayer() {
        if (::playerView.isInitialized) playerView.player = null
        player?.release()
        player = null
    }

    private fun makeButton(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 10f
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(Color.rgb(43, 35, 68))
            cornerRadius = dp(10).toFloat()
        }
        setPadding(dp(5), 0, dp(5), 0)
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40))
        params.marginStart = dp(4)
        layoutParams = params
        setOnClickListener { action() }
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