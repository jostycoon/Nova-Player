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
    private lateinit var videoAdapter: VideoAdapter
    private lateinit var albumAdapter: AlbumAdapter
    private lateinit var searchBox: EditText
    private lateinit var countText: TextView
    private lateinit var emptyState: LinearLayout
    private lateinit var headingSubtitle: TextView
    private lateinit var albumBackButton: Button

    private var allVideos: List<VideoItem> = emptyList()
    private var visibleVideos: List<VideoItem> = emptyList()
    private var visibleAlbums: List<AlbumItem> = emptyList()
    private var activeFilter = FILTER_ALL
    private var activeSort = SORT_NEWEST
    private var activeAlbumSort = SORT_ALBUM_NAME
    private var selectedAlbumId: String? = null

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
        if (::videoAdapter.isInitialized) refreshList()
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
        headingSubtitle = TextView(this).apply {
            text = "Video kamu, tersimpan di perangkat"
            textSize = 12f
            setTextColor(Color.rgb(159, 166, 186))
        }
        headingColumn.addView(headingSubtitle)
        header.addView(headingColumn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        albumBackButton = makeButton("‹ Album") {
            selectedAlbumId = null
            searchBox.setText("")
            refreshList()
        }.apply {
            visibility = View.GONE
        }
        header.addView(albumBackButton)
        header.addView(makeButton("Urutkan  ↕") { showSortSheet() })
        root.addView(header)

        searchBox = EditText(this).apply {
            hint = "Cari judul video atau nama folder"
            setHintTextColor(Color.rgb(125, 132, 151))
            setTextColor(Color.WHITE)
            textSize = 14f
            setSingleLine(true)
            setPadding(dp(14), 0, dp(14), 0)
            background = roundedBackground(Color.rgb(25, 29, 41), 15)
        }
        val searchParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(49))
        searchParams.topMargin = dp(17)
        root.addView(searchBox, searchParams)

        val filters = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            tag = "filter_row"
        }
        filters.addView(makeFilterButton("Video", FILTER_ALL), filterWeightParams())
        filters.addView(makeFilterButton("Album", FILTER_ALBUMS), filterWeightParams())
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
        videoAdapter = VideoAdapter()
        albumAdapter = AlbumAdapter()
        listView.adapter = videoAdapter
        listView.setOnItemClickListener { _, _, position, _ ->
            if (activeFilter == FILTER_ALBUMS && selectedAlbumId == null) {
                val album = visibleAlbums.getOrNull(position) ?: return@setOnItemClickListener
                selectedAlbumId = album.id
                searchBox.setText("")
                refreshList()
            } else {
                openPlayer(visibleVideos, position)
            }
        }
        listView.setOnItemLongClickListener { _, _, position, _ ->
            if (activeFilter == FILTER_ALBUMS && selectedAlbumId == null) {
                visibleAlbums.getOrNull(position)?.let { showAlbumDetails(it) }
            } else {
                visibleVideos.getOrNull(position)?.let { showVideoDetails(it) }
            }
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
        emptyState.addView(TextView(this).apply {
            text = "▣"
            textSize = 36f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(196, 181, 253))
        })
        emptyState.addView(TextView(this).apply {
            tag = "empty_title"
            text = "Belum ada video"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(0, dp(8), 0, dp(4))
        })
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

        root.addView(TextView(this).apply {
            text = "OFFLINE PLAYER  ·  File tetap berada di perangkatmu"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(103, 111, 132))
            setPadding(0, dp(8), 0, dp(3))
        })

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
        countText.text = "Memindai video dan folder di perangkat..."
        worker.execute {
            val result = mutableListOf<VideoItem>()
            val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val projection = mutableListOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.DATE_ADDED,
                MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
                MediaStore.Video.Media.BUCKET_ID
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                projection.add(MediaStore.MediaColumns.RELATIVE_PATH)
            }
            val sort = "${MediaStore.Video.Media.DATE_ADDED} DESC"
            try {
                contentResolver.query(collection, projection.toTypedArray(), null, null, sort)?.use { cursor: Cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                    val folderCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                    val bucketIdCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_ID)
                    val relativePathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    } else -1

                    while (cursor.moveToNext()) {
                        val uri = ContentUris.withAppendedId(collection, cursor.getLong(idCol))
                        val folder = cursor.getString(folderCol)?.takeIf { it.isNotBlank() } ?: "Folder tanpa nama"
                        val relativePath = if (relativePathCol >= 0) {
                            cursor.getString(relativePathCol)?.trimEnd('/')?.takeIf { it.isNotBlank() } ?: folder
                        } else folder
                        val bucketId = if (bucketIdCol >= 0) cursor.getString(bucketIdCol).orEmpty() else ""
                        val albumId = when {
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                                relativePathCol >= 0 && relativePath.isNotBlank() ->
                                "path:$relativePath|bucket:$bucketId"
                            bucketId.isNotBlank() -> "bucket:$bucketId"
                            else -> "folder:$folder"
                        }

                        result.add(VideoItem(
                            uri = uri,
                            title = cursor.getString(nameCol) ?: "Video tanpa nama",
                            durationMs = cursor.getLong(durationCol),
                            sizeBytes = cursor.getLong(sizeCol),
                            dateAdded = cursor.getLong(dateCol),
                            folder = folder,
                            albumId = albumId,
                            relativePath = relativePath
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
        if (!::videoAdapter.isInitialized) return
        val query = searchBox.text.toString().trim().lowercase()
        val favorites = historyStore.favorites()
        val history = historyStore.historyUris()
        val albumMode = activeFilter == FILTER_ALBUMS

        albumBackButton.visibility = if (albumMode && selectedAlbumId != null) View.VISIBLE else View.GONE

        if (albumMode && selectedAlbumId == null) {
            headingSubtitle.text = "Album otomatis berdasarkan folder video"
            val grouped = allVideos.groupBy { it.albumId }
            val albums = grouped.map { (id, videos) ->
                val newestFirst = videos.sortedByDescending { it.dateAdded }
                val cover = newestFirst.first()
                AlbumItem(id, cover.folder, cover.relativePath, newestFirst)
            }.filter { album ->
                album.name.lowercase().contains(query) || album.relativePath.lowercase().contains(query)
            }
            visibleAlbums = when (activeAlbumSort) {
                SORT_ALBUM_COUNT_DESC -> albums.sortedWith(compareByDescending<AlbumItem> { it.videoCount }.thenBy { it.name.lowercase() })
                SORT_ALBUM_COUNT_ASC -> albums.sortedWith(compareBy<AlbumItem> { it.videoCount }.thenBy { it.name.lowercase() })
                else -> albums.sortedBy { it.name.lowercase() }
            }
            visibleVideos = emptyList()
            if (listView.adapter !== albumAdapter) listView.adapter = albumAdapter
            albumAdapter.notifyDataSetChanged()
            countText.text = "${visibleAlbums.size} album · ${allVideos.size} video"
            updateEmptyState(visibleAlbums.isEmpty(), query, true, false)
            return
        }

        val baseVideos = when {
            albumMode && selectedAlbumId != null -> allVideos.filter { it.albumId == selectedAlbumId }
            activeFilter == FILTER_FAVORITES -> allVideos.filter { favorites.contains(it.uri.toString()) }
            activeFilter == FILTER_HISTORY -> allVideos.filter { history.contains(it.uri.toString()) }
            else -> allVideos
        }
        val filtered = baseVideos.filter { video ->
            video.title.lowercase().contains(query) ||
                video.folder.lowercase().contains(query) ||
                video.relativePath.lowercase().contains(query)
        }
        visibleVideos = when {
            activeFilter == FILTER_HISTORY -> filtered.sortedByDescending { history.indexOf(it.uri.toString()) }
            activeSort == SORT_NAME -> filtered.sortedBy { it.title.lowercase() }
            activeSort == SORT_OLDEST -> filtered.sortedBy { it.dateAdded }
            activeSort == SORT_DURATION -> filtered.sortedByDescending { it.durationMs }
            else -> filtered.sortedByDescending { it.dateAdded }
        }
        visibleAlbums = emptyList()
        if (listView.adapter !== videoAdapter) listView.adapter = videoAdapter
        videoAdapter.notifyDataSetChanged()

        if (albumMode && selectedAlbumId != null) {
            val selectedAlbum = allVideos.firstOrNull { it.albumId == selectedAlbumId }
            headingSubtitle.text = selectedAlbum?.folder?.let { "Album · $it" } ?: "Album"
            countText.text = "${visibleVideos.size} video dalam album"
        } else {
            headingSubtitle.text = "Video kamu, tersimpan di perangkat"
            countText.text = when (activeFilter) {
                FILTER_FAVORITES -> "${visibleVideos.size} video favorit"
                FILTER_HISTORY -> "${visibleVideos.size} video di riwayat"
                else -> "${visibleVideos.size} video tersimpan"
            }
        }
        updateEmptyState(visibleVideos.isEmpty(), query, false, albumMode)
    }

    private fun updateEmptyState(isEmpty: Boolean, query: String, isAlbumList: Boolean, albumMode: Boolean) {
        listView.visibility = if (isEmpty) View.GONE else View.VISIBLE
        emptyState.visibility = if (isEmpty) View.VISIBLE else View.GONE
        if (!isEmpty || !::emptyState.isInitialized) return

        val title = emptyState.findViewWithTag<TextView>("empty_title")
        val message = emptyState.findViewWithTag<TextView>("empty_message")
        when {
            allVideos.isEmpty() -> {
                title.text = "Belum ada video"
                message.text = "Pilih video lokal dari perangkat untuk mulai menonton."
            }
            query.isNotBlank() -> {
                title.text = if (isAlbumList) "Album tidak ditemukan" else "Video tidak ditemukan"
                message.text = "Coba kata kunci lain atau hapus pencarian."
            }
            isAlbumList -> {
                title.text = "Belum ada album"
                message.text = "Album dibuat otomatis saat NOVA menemukan video di folder perangkat."
            }
            albumMode -> {
                title.text = "Folder ini kosong"
                message.text = "Belum ada video yang dapat ditampilkan di album ini."
            }
            activeFilter == FILTER_FAVORITES -> {
                title.text = "Belum ada favorit"
                message.text = "Video yang kamu tandai akan muncul di sini."
            }
            activeFilter == FILTER_HISTORY -> {
                title.text = "Belum ada riwayat"
                message.text = "Video yang kamu tonton akan muncul di sini."
            }
            else -> {
                title.text = "Belum ada video"
                message.text = "Pilih video lokal dari perangkat untuk mulai menonton."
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

    private fun selectFilter(filter: Int) {
        activeFilter = filter
        selectedAlbumId = null
        searchBox.setText("")
        val row = (listView.parent as? ViewGroup)?.let { parent ->
            parent.findViewWithTag<LinearLayout>("filter_row")
        }
        row?.let {
            for (index in 0 until it.childCount) {
                val button = it.getChildAt(index) as? Button ?: continue
                val selected = (button.tag as? Int) == filter
                button.setTextColor(if (selected) Color.WHITE else Color.rgb(164, 171, 190))
                button.background = roundedBackground(
                    if (selected) Color.rgb(73, 59, 112) else Color.rgb(25, 29, 41), 13
                )
            }
        }
        refreshList()
    }

    private fun showSortSheet() {
        if (activeFilter == FILTER_ALBUMS && selectedAlbumId == null) {
            val options = listOf(
                "Nama folder A–Z" to SORT_ALBUM_NAME,
                "Video terbanyak" to SORT_ALBUM_COUNT_DESC,
                "Video paling sedikit" to SORT_ALBUM_COUNT_ASC
            )
            NovaActionSheet.show(this, "Urutkan album", "Atur urutan folder video.", options.map { (label, value) ->
                NovaActionSheet.Action(label, selected = activeAlbumSort == value) {
                    activeAlbumSort = value
                    refreshList()
                }
            })
        } else {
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
    }

    private fun showAlbumDetails(album: AlbumItem) {
        NovaActionSheet.show(
            this,
            album.name,
            "${album.videoCount} video\nFolder: ${album.relativePath}\nTotal ukuran: ${formatFileSize(album.totalSizeBytes)}",
            listOf(
                NovaActionSheet.Action("Buka album", "Lihat semua video di folder ini", selected = true) {
                    activeFilter = FILTER_ALBUMS
                    selectedAlbumId = album.id
                    searchBox.setText("")
                    refreshList()
                },
                NovaActionSheet.Action("Putar semua", "Mulai memutar daftar album") {
                    openPlayer(album.videos, 0)
                }
            )
        )
    }

    private fun showVideoDetails(video: VideoItem) {
        val addedDate = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(video.dateAdded * 1000L))
        val details = "Durasi: ${formatDuration(video.durationMs)}\nUkuran: ${formatFileSize(video.sizeBytes)}\nFolder: ${video.relativePath}\nDitambahkan: $addedDate"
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
        tag = filter
        textSize = 10f
        isAllCaps = false
        setTextColor(if (activeFilter == filter) Color.WHITE else Color.rgb(164, 171, 190))
        background = roundedBackground(
            if (activeFilter == filter) Color.rgb(73, 59, 112) else Color.rgb(25, 29, 41),
            13
        )
        setPadding(dp(3), 0, dp(3), 0)
        setOnClickListener { selectFilter(filter) }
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

            row.addView(TextView(this@MainActivity).apply {
                text = if (historyStore.favorites().contains(item.uri.toString())) "★" else "☆"
                textSize = 22f
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(196, 181, 253))
                setPadding(dp(5), dp(5), dp(5), dp(5))
                setOnClickListener {
                    historyStore.toggleFavorite(item.uri)
                    refreshList()
                }
            }, LinearLayout.LayoutParams(dp(38), dp(52)))
            return row
        }
    }

    private inner class AlbumAdapter : BaseAdapter() {
        override fun getCount(): Int = visibleAlbums.size
        override fun getItem(position: Int): AlbumItem = visibleAlbums[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val album = getItem(position)
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(10), dp(10), dp(10))
                background = roundedBackground(Color.rgb(20, 24, 34), 16)
            }
            val cover = ImageView(this@MainActivity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(Color.rgb(43, 35, 68))
                clipToOutline = true
                tag = album.id
                setImageResource(android.R.drawable.ic_menu_gallery)
            }
            row.addView(cover, LinearLayout.LayoutParams(dp(92), dp(74)))
            album.coverVideo?.let { loadThumbnail(it, cover, album.id) }

            val details = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), 0, dp(6), 0)
            }
            details.addView(TextView(this@MainActivity).apply {
                text = album.name
                textSize = 14f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(Color.WHITE)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            details.addView(TextView(this@MainActivity).apply {
                text = "${album.videoCount} video"
                textSize = 11f
                setTextColor(Color.rgb(196, 181, 253))
                setPadding(0, dp(4), 0, 0)
            })
            details.addView(TextView(this@MainActivity).apply {
                text = album.relativePath
                textSize = 10f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                setTextColor(Color.rgb(147, 154, 173))
                setPadding(0, dp(3), 0, 0)
            })
            row.addView(details, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this@MainActivity).apply {
                text = "›"
                textSize = 25f
                setTextColor(Color.rgb(147, 154, 173))
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(dp(25), ViewGroup.LayoutParams.MATCH_PARENT))
            return row
        }
    }

    private fun loadThumbnail(item: VideoItem, target: ImageView, tagKey: String = item.uri.toString()) {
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
                    if (target.tag == tagKey || target.tag == key) target.setImageBitmap(bitmap)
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

    private fun filterWeightParams() = LinearLayout.LayoutParams(0, dp(41), 1f).apply { marginEnd = dp(6) }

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
        private const val FILTER_ALBUMS = 1
        private const val FILTER_FAVORITES = 2
        private const val FILTER_HISTORY = 3

        private const val SORT_NEWEST = 0
        private const val SORT_OLDEST = 1
        private const val SORT_NAME = 2
        private const val SORT_DURATION = 3

        private const val SORT_ALBUM_NAME = 0
        private const val SORT_ALBUM_COUNT_DESC = 1
        private const val SORT_ALBUM_COUNT_ASC = 2
    }
}
