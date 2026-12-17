package com.novaplayer.offline

import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var historyStore: HistoryStore
    private lateinit var listView: ListView
    private lateinit var adapter: VideoAdapter
    private lateinit var searchBox: EditText
    private lateinit var countText: TextView
    private var allVideos: List<VideoItem> = emptyList()
    private var visibleVideos: List<VideoItem> = emptyList()
    private var activeFilter = FILTER_ALL

    private val chooseVideo = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) { }
            val title = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "Video pilihan" } ?: "Video pilihan"
            val selected = VideoItem(uri, title, 0L, 0L, System.currentTimeMillis() / 1000L, "File pilihan")
            openPlayer(listOf(selected), 0)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        historyStore = HistoryStore(this)
        buildScreen()
        ensureVideoPermissionAndLoad()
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
        })
        headingColumn.addView(TextView(this).apply {
            text = "Pemutar video lokal · tanpa internet"
            textSize = 12f
            setTextColor(Color.rgb(159, 166, 186))
        })
        header.addView(headingColumn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(makeButton("＋ Pilih video") { chooseVideo.launch(arrayOf("video/*")) })
        root.addView(header)

        searchBox = EditText(this).apply {
            hint = "Cari nama video..."
            setHintTextColor(Color.rgb(125, 132, 151))
            setTextColor(Color.WHITE)
            textSize = 14f
            singleLine = true
            setPadding(dp(14), 0, dp(14), 0)
            background = roundedBackground(Color.rgb(25, 29, 41), 14)
        }
        val searchParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
        searchParams.topMargin = dp(18)
        root.addView(searchBox, searchParams)

        val filters = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        filters.addView(makeButton("Semua") { activeFilter = FILTER_ALL; refreshList() }, weightParams())
        filters.addView(makeButton("Favorit") { activeFilter = FILTER_FAVORITES; refreshList() }, weightParams())
        filters.addView(makeButton("Riwayat") { activeFilter = FILTER_HISTORY; refreshList() }, weightParams())
        val filterParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44))
        filterParams.topMargin = dp(10)
        root.addView(filters, filterParams)

        countText = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.rgb(159, 166, 186))
            setPadding(dp(2), dp(12), 0, dp(8))
        }
        root.addView(countText)
        listView = ListView(this).apply {
            divider = null
            dividerHeight = dp(7)
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            cacheColorHint = Color.TRANSPARENT
        }
        adapter = VideoAdapter()
        listView.adapter = adapter
        listView.setOnItemClickListener { _, _, position, _ -> openPlayer(visibleVideos, position) }
        root.addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refreshList()
            override fun afterTextChanged(s: Editable?) = Unit
        })
        setContentView(root)
    }

    private fun ensureVideoPermissionAndLoad() {
        if (Build.VERSION.SDK_INT >= 34) {
            val hasFull = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
            val hasSelected = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
            if (hasFull || hasSelected) loadVideos()
            else ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED), REQUEST_VIDEO_PERMISSION)
        } else {
            val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
            if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) loadVideos()
            else ActivityCompat.requestPermissions(this, arrayOf(permission), REQUEST_VIDEO_PERMISSION)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_VIDEO_PERMISSION) {
            if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) loadVideos()
            else {
                countText.text = "Izin pustaka video belum diberikan. Gunakan tombol Pilih video untuk membuka file secara manual."
                Toast.makeText(this, "Akses seluruh daftar video ditolak", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun loadVideos() {
        countText.text = "Memuat video dari perangkat..."
        worker.execute {
            val result = mutableListOf<VideoItem>()
            val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(
                MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DURATION, MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.BUCKET_DISPLAY_NAME
            )
            val sort = "${MediaStore.Video.Media.DATE_ADDED} DESC"
            var cursor: Cursor? = null
            try {
                cursor = contentResolver.query(collection, projection, null, null, sort)
                cursor?.use { c ->
                    val idCol = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val nameCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val durationCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val sizeCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                    val dateCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                    val folderCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                    while (c.moveToNext()) {
                        val id = c.getLong(idCol)
                        val uri = ContentUris.withAppendedId(collection, id)
                        result.add(VideoItem(
                            uri = uri,
                            title = c.getString(nameCol) ?: "Video tanpa nama",
                            durationMs = c.getLong(durationCol),
                            sizeBytes = c.getLong(sizeCol),
                            dateAdded = c.getLong(dateCol),
                            folder = c.getString(folderCol) ?: "Penyimpanan"
                        ))
                    }
                }
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
            runOnUiThread {
                allVideos = result
                refreshList()
                if (result.isEmpty()) countText.text = "Belum ada video yang dapat ditampilkan. Tekan Pilih video untuk membuka file lokal."
            }
        }
    }

    private fun refreshList() {
        if (!::adapter.isInitialized) return
        val query = if (::searchBox.isInitialized) searchBox.text.toString().trim().lowercase() else ""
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
        visibleVideos = if (activeFilter == FILTER_HISTORY) filtered.sortedByDescending { history.indexOf(it.uri.toString()) } else filtered
        adapter.notifyDataSetChanged()
        countText.text = "${visibleVideos.size} video"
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

    private inner class VideoAdapter : BaseAdapter() {
        override fun getCount(): Int = visibleVideos.size
        override fun getItem(position: Int): VideoItem = visibleVideos[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val item = getItem(position)
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(10), dp(10))
                background = roundedBackground(Color.rgb(20, 24, 34), 14)
            }
            val icon = TextView(this@MainActivity).apply {
                text = "▶"
                textSize = 18f
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(196, 181, 253))
                background = roundedBackground(Color.rgb(43, 35, 68), 12)
            }
            row.addView(icon, LinearLayout.LayoutParams(dp(48), dp(48)))
            val details = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(11), 0, dp(6), 0)
            }
            details.addView(TextView(this@MainActivity).apply {
                text = item.title
                textSize = 14f
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(Color.WHITE)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            details.addView(TextView(this@MainActivity).apply {
                text = "${formatDuration(item.durationMs)}  ·  ${formatFileSize(item.sizeBytes)}  ·  ${item.folder}"
                textSize = 11f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(Color.rgb(153, 160, 179))
            })
            row.addView(details, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val favoriteButton = TextView(this@MainActivity).apply {
                text = if (historyStore.favorites().contains(item.uri.toString())) "★" else "☆"
                textSize = 23f
                gravity = Gravity.CENTER
                setTextColor(Color.rgb(196, 181, 253))
                setPadding(dp(8), dp(4), dp(4), dp(4))
                setOnClickListener {
                    historyStore.toggleFavorite(item.uri)
                    refreshList()
                }
            }
            row.addView(favoriteButton, LinearLayout.LayoutParams(dp(42), dp(48)))
            return row
        }
    }

    private fun makeButton(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 11f
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = roundedBackground(Color.rgb(42, 34, 67), 12)
        setPadding(dp(7), 0, dp(7), 0)
        setOnClickListener { action() }
    }

    private fun weightParams() = LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(6) }

    private fun roundedBackground(color: Int, radiusDp: Int): android.graphics.drawable.Drawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_VIDEO_PERMISSION = 410
        private const val FILTER_ALL = 0
        private const val FILTER_FAVORITES = 1
        private const val FILTER_HISTORY = 2
    }
}