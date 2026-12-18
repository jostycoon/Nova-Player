package com.novaplayer.offline

import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val thumbnailWorker = Executors.newFixedThreadPool(2)
    private val thumbnailCache = object : LruCache<String, Bitmap>(8 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    private lateinit var historyStore: HistoryStore
    private lateinit var listView: ListView
    private lateinit var adapter: VideoAdapter
    private lateinit var searchBox: EditText
    private lateinit var countText: TextView
    private lateinit var emptyState: LinearLayout
    private var allVideos: List<VideoItem> = emptyList()
    private var visibleVideos: List<VideoItem> = emptyList()
    private var activeFilter = FILTER_ALL
    private var activeSort = SORT_NEWEST

    private val requestVideoPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        if (results.values.any { it }) {
            loadVideos()
        } else {
            showEmptyState("Akses video belum diberikan", "Kamu tetap bisa membuka satu video melalui tombol Pilih video.")
            Toast.makeText(this, "Akses daftar video ditolak", Toast.LENGTH_SHORT).show()
        }
    }

    private val chooseVideo = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) { }
            val title = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "Video pilihan" } ?: "Video pilihan"
            openPlayer(listOf(VideoItem(uri, title, 0L, 0L, System.currentTimeMillis() / 1000L, "File pilihan")), 0)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        historyStore = HistoryStore(this)
        buildScreen()
        ensureVideoPermissionAndLoad()
    }

    override fun onResume() {
        super.onResume()
        if (::adapter.isInitialized) refreshList()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(10))
            setBackgroundColor(Color.rgb(9, 11, 16))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val headingColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        headingColumn.addView(TextView(this).apply {
            text = "NOVA PLAYER"
            textSize = 23f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.04f
        })
        headingColumn.addView(TextView(this).apply {
            text = "Video kamu, tersimpan di perangkat"
            textSize = 12f
            setTextColor(Color.rgb(159, 166, 186))
        })
        header.addView(headingColumn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(makeButton("Urutkan  ↕") { showSortSheet() })
        root.addView(header)

        searchBox = EditText(this).apply {
            hint = "Cari judul atau folder video"
            setHintTextColor(Color.rgb(125, 132, 151))
            setTextColor(Color.WHITE)
            textSize = 14f
            setSingleLine(true)
            setPadding(dp(14), 0, dp(14), 0)
            background = roundedBackground(Color.rgb(25, 29, 41), 15)
            compoundDrawablePadding = dp(8)
        }
        val searchParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(49))
        searchParams.topMargin = dp(17)
        root.addView(searchBox, searchParams)

        val filters = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        filters.addView(makeFilterButton("Semua", FILTER_ALL), filterWeightParams())
        filters.addView(makeFilterButton("Favorit", FILTER_FAVORITES), filterWeightParams())
        filters.addView(makeFilterButton("Riwayat", FILTER_HISTORY), filterWeightParams())
        val filterParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(43))
        filterParams.topMargin = dp(10)
        root.addView(filters, filterParams)

        countText = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.rgb(159, 166, 186))
            setPadding(dp(2), dp(13), 0, dp(9))
        }
        root.addView(countText)

        listView = ListView(this).apply {
            divider = null
            dividerHeight = dp(8)
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            cacheColorHint = Color.TRANSPARENT
            isVerticalScrollBarEnabled = false
        }
        adapter = VideoAdapter()
        listView.adapter = adapter
        listView.setOnItemClickListener { _, _, position, _ -> openPlayer(visibleVideos, position) }
        listView.setOnItemLongClickListener { _, _, position, _ ->
            showVideoDetails(visibleVideos[position])
            true
        }
        root.addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        emptyState = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(28), dp(24), dp(28))
            visibility = View.GONE
            background = roundedBackground(Color.rgb(20, 24, 34), 20)
        }
        val emptyIcon = TextView(this).apply {
            text = "▣"
            textSize = 36f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(196, 181, 253))
        }
        emptyState.addView(emptyIcon)
        val emptyTitle = TextView(this).apply {
            tag = "empty_title"
            text = "Belum ada video"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(0, dp(8), 0, dp(4))
        }
        emptyState.addView(emptyTitle)
        emptyState.addView(TextView(this).apply {
            tag = "empty_message"
            text = "Pilih video dari penyimpanan perangkat untuk mulai menonton."
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(159, 166, 186))
        })
        emptyState.addView(makeButton("＋  Pilih video") { chooseVideo.launch(arrayOf("video/*")) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply {
            topMargin = dp(16)
        })
        root.addView(emptyState, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val footer = TextView(this).apply {
            text = "OFFLINE PLAYER  ·  File tetap berada di perangkatmu"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(103, 111, 132))
            setPadding(0, dp(8), 0, dp(3))
        }
        root.addView(footer)

        searchBox.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refreshList()
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })
        setContentView(root)
    }

    private fun ensureVideoPermissionAndLoad() {
        if (Build.VERSION.SDK_INT >= 34) {
            val hasFull = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
            val hasSelected = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
            if (hasFull || hasSelected) loadVideos()
            else requestVideoPermissions.launch(arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED))
        } else {
            val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
            if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) loadVideos()
            else requestVideoPermissions.launch(arrayOf(permission))
        }
    }

    private fun loadVideos() {
        countText.text = "Memindai video di perangkat..."
        worker.execute {
            val result = mutableListOf<VideoItem>()
            val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(
                MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.BUCKET_DISPLAY_NAME
            )
            val sort = "${MediaStore.Video.Media.DATE_ADDED} DESC"
            try {
                contentResolver.query(collection, projection, null, null, sort)?.use { cursor: Cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                    val folderCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                    while (cursor.moveToNext()) {
                        val uri = ContentUris.withAppendedId(collection, cursor.getLong(idCol))
                        result.add(VideoItem(
                            uri = uri,
                            title = cursor.getString(nameCol) ?: "Video tanpa nama",
                            durationMs = cursor.getLong(durationCol),
                            sizeBytes = cursor.getLong(sizeCol),
                            dateAdded = cursor.getLong(dateCol),
                            folder = cursor.getString(folderCol) ?: "Penyimpanan"
                        ))
                    }
                }
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
            runOnUiThread {
                allVideos = result
                refreshList()
                if (result.isEmpty()) showEmptyState("Belum ada video", "Pilih video lokal dari penyimpanan untuk mulai menonton.")
            }
        }
    }

    private fun refreshList() {
        if (!::adapter.isInitialized) return
        val query = searchBox.text.toString().trim().lowercase()
        val favorites = historyStore.favorites()
        val history = historyStore.historyUris()
        val filtered = allVideos.filter { video ->
            val matchesSearch = video.title.lowercase().contains(query) || video.folder.lowercase().contains(query)
            val matchesFilter = when (activeFilter) {
                FILTER_FAVORITES -> favorites.contains(video.uri.toString())
                FILTER_HISTORY -> history.contains(video.uri.toString())
                else -> true
            }
            matchesSearch && matchesFilter
        }
        visibleVideos = when (activeFilter) {
            FILTER_HISTORY -> filtered.sortedByDescending { history.indexOf(it.uri.toString()) }
            else -> when (activeSort) {
                SORT_NAME -> filtered.sortedBy { it.title.lowercase() }
                SORT_OLDEST -> filtered.sortedBy { it.dateAdded }
                SORT_DURATION -> filtered.sortedByDescending { it.durationMs }
                else -> filtered.sortedByDescending { it.dateAdded }
            }
        }
        adapter.notifyDataSetChanged()
        countText.text = when (activeFilter) {
            FILTER_FAVORITES -> "${visibleVideos.size} video favorit"
            FILTER_HISTORY -> "${visibleVideos.size} video di riwayat"
            else -> "${visibleVideos.size} video tersimpan"
        }
        val showEmpty = visibleVideos.isEmpty()
        listView.visibility = if (showEmpty) View.GONE else View.VISIBLE
        emptyState.visibility = if (showEmpty) View.VISIBLE else View.GONE
        if (showEmpty && ::emptyState.isInitialized) {
            val title = emptyState.findViewWithTag<TextView>("empty_title")
            val message = emptyState.findViewWithTag<TextView>("empty_message")
            if (allVideos.isEmpty()) {
                title.text = "Belum ada video"
                message.text = "Pilih video lokal dari perangkat untuk mulai menonton."
            } else if (query.isNotBlank()) {
                title.text = "Video tidak ditemukan"
                message.text = "Coba kata kunci lain atau hapus pencarian."
            } else {
                title.text = if (activeFilter == FILTER_FAVORITES) "Belum ada favorit" else "Belum ada riwayat"
                message.text = "Video yang kamu tandai atau tonton akan muncul di sini."
            }
        }
    }

    private fun showEmptyState(title: String, message: String) {
        if (!::emptyState.isInitialized) return
        emptyState.visibility = View.VISIBLE
        listView.visibility = View.GONE
        emptyState.findViewWithTag<TextView>("empty_title").text = title
        emptyState.findViewWithTag<TextView>("empty_message").text = message
    }

    private fun showSortSheet() {
        val options = listOf(
            "Paling baru" to SORT_NEWEST,
            "Paling lama" to SORT_OLDEST,
            "Nama A–Z" to SORT_NAME,
            "Durasi terpanjang" to SORT_DURATION
        )
        NovaActionSheet.show(this, "Urutkan video", "Pilih cara menyusun daftar video.", options.map { (label, value) ->
            NovaActionSheet.Action(label, selected = activeSort == value) {
                activeSort = value
                refreshList()
            }
        })
    }

    private fun showVideoDetails(video: VideoItem) {
        val addedDate = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(video.dateAdded * 1000L))
        val details = "Durasi: ${formatDuration(video.durationMs)}\nUkuran: ${formatFileSize(video.sizeBytes)}\nFolder: ${video.folder}\nDitambahkan: $addedDate"
        NovaActionSheet.show(
            this,
            video.title,
            details,
            listOf(
                NovaActionSheet.Action("Putar video", "Buka pemutar NOVA Player") {
                    openPlayer(listOf(video), 0)
                },
                NovaActionSheet.Action(
                    if (historyStore.favorites().contains(video.uri.toString())) "Hapus dari favorit" else "Tambahkan ke favorit",
                    "Simpan video ini di daftar favorit"
                ) {
                    historyStore.toggleFavorite(video.uri)
                    refreshList()
                }
            )
        )
    }

    private fun makeFilterButton(label: String, filter: Int): Button = Button(this).apply {
        text = label
        textSize = 11f
        isAllCaps = false
        setTextColor(if (activeFilter == filter) Color.WHITE else Color.rgb(164, 171, 190))
        background = roundedBackground(
            if (activeFilter == filter) Color.rgb(73, 59, 112) else Color.rgb(25, 29, 41),
            13
        )
        setPadding(dp(5), 0, dp(5), 0)
        setOnClickListener {
            activeFilter = filter
            (parent as? LinearLayout)?.let { row ->
                for (index in 0 until row.childCount) {
                    val button = row.getChildAt(index) as? Button ?: continue
                    val selected = index == filter
                    button.setTextColor(if (selected) Color.WHITE else Color.rgb(164, 171, 190))
                    button.background = roundedBackground(
                        if (selected) Color.rgb(73, 59, 112) else Color.rgb(25, 29, 41), 13
                    )
                }
            }
            refreshList()
        }
    }

    private inner class VideoAdapter : BaseAdapter() {
        override fun getCount(): Int = visibleVideos.size
        override fun getItem(position: Int): VideoItem = visibleVideos[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val item = getItem(position)
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(9), dp(9), dp(9))
                background = roundedBackground(Color.rgb(20, 24, 34), 15)
            }
            val thumbnail = ImageView(this@MainActivity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(Color.rgb(43, 35, 68))
                clipToOutline = true
                tag = item.uri.toString()
                setImageResource(android.R.drawable.ic_media_play)
            }
            row.addView(thumbnail, LinearLayout.LayoutParams(dp(92), dp(66)))
            loadThumbnail(item, thumbnail)

            val details = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(11), 0, dp(5), 0)
            }
            details.addView(TextView(this@MainActivity).apply {
                text = item.title
                textSize = 13f
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(Color.WHITE)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            val bookmark = historyStore.playbackBookmark(item.uri)
            details.addView(TextView(this@MainActivity).apply {
                text = if (bookmark != null) "Lanjutkan · ${formatDuration(bookmark.positionMs)}" else "${formatDuration(item.durationMs)}  ·  ${formatFileSize(item.sizeBytes)}"
                textSize = 10f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(Color.rgb(153, 160, 179))
                setPadding(0, dp(4), 0, 0)
            })
            row.addView(details, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            val favoriteButton = TextView(this@MainActivity).apply {
                text = if (historyStore.favorites().contains(item.uri.toString())) "★" else "☆"
                textSize = 22f
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(196, 181, 253))
                setPadding(dp(5), dp(5), dp(5), dp(5))
                setOnClickListener {
                    historyStore.toggleFavorite(item.uri)
                    refreshList()
                }
            }
            row.addView(favoriteButton, LinearLayout.LayoutParams(dp(38), dp(52)))
            return row
        }
    }

    private fun loadThumbnail(item: VideoItem, target: ImageView) {
        val key = item.uri.toString()
        val cached = thumbnailCache.get(key)
        if (cached != null) {
            target.setImageBitmap(cached)
            return
        }
        thumbnailWorker.execute {
            val bitmap = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    contentResolver.loadThumbnail(item.uri, Size(240, 160), null)
                } else {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(this, item.uri)
                        retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    } finally {
                        retriever.release()
                    }
                }
            } catch (_: Exception) {
                null
            }
            if (bitmap != null) {
                thumbnailCache.put(key, bitmap)
                runOnUiThread {
                    if (target.tag == key) target.setImageBitmap(bitmap)
                }
            }
        }
    }

    private fun openPlayer(videos: List<VideoItem>, index: Int) {
        if (videos.isEmpty()) return
        val intent = Intent(this, PlayerActivity::class.java).apply {
            putStringArrayListExtra(PlayerActivity.EXTRA_URIS, ArrayList(videos.map { it.uri.toString() }))
            putStringArrayListExtra(PlayerActivity.EXTRA_TITLES, ArrayList(videos.map { it.title }))
            putExtra(PlayerActivity.EXTRA_INDEX, index)
        }
        startActivity(intent)
    }

    private fun makeButton(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 11f
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = roundedBackground(Color.rgb(42, 34, 67), 12)
        setPadding(dp(9), 0, dp(9), 0)
        setOnClickListener { action() }
    }

    private fun filterWeightParams() = LinearLayout.LayoutParams(0, dp(41), 1f).apply { marginEnd = dp(7) }

    private fun roundedBackground(color: Int, radiusDp: Int): android.graphics.drawable.Drawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        worker.shutdownNow()
        thumbnailWorker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val FILTER_ALL = 0
        private const val FILTER_FAVORITES = 1
        private const val FILTER_HISTORY = 2
        private const val SORT_NEWEST = 0
        private const val SORT_OLDEST = 1
        private const val SORT_NAME = 2
        private const val SORT_DURATION = 3
    }
}
