package com.abdii.tv

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.io.HttpURLConnection
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.concurrent.thread

data class Channel(
    val name: String,
    val url: String,
    val group: String = "عام",
    val logo: String = "",
    val epgId: String = ""
)

data class Programme(
    val channelId: String,
    val start: Long,
    val stop: Long,
    val title: String,
    val detail: String = ""
)

class MainActivity : AppCompatActivity() {

    private val gold = Color.rgb(239, 191, 45)
    private val purple = Color.rgb(157, 47, 255)
    private val bg = Color.rgb(5, 5, 5)
    private val card = Color.rgb(22, 19, 12)

    private val prefs by lazy {
        getSharedPreferences("abdii_pro", Context.MODE_PRIVATE)
    }

    private var all = mutableListOf<Channel>()
    private var shown = mutableListOf<Channel>()
    private var favourites = mutableSetOf<String>()
    private var epg = mutableListOf<Programme>()
    private var category = "الكل"
    private var sortMode = "الافتراضي"
    private var searchText = ""

    private var player: ExoPlayer? = null

    private lateinit var base: FrameLayout
    private lateinit var page: LinearLayout
    private lateinit var playerLayer: FrameLayout
    private lateinit var playerView: PlayerView
    private lateinit var info: TextView
    private lateinit var channelList: LinearLayout
    private lateinit var titleBar: TextView
    private lateinit var searchInput: EditText
    private lateinit var groupList: LinearLayout
    private lateinit var contentList: LinearLayout

    private var selectedGroup = "الكل"

    private fun label(value: String, size: Int, color: Int): TextView {
        return TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            gravity = Gravity.CENTER_VERTICAL
        }
    }

    private fun button(
        value: String,
        focusable: Boolean,
        action: () -> Unit
    ): TextView {
        return TextView(this).apply {
            text = value
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            // إبقاء جميع أزرار الواجهة قابلة للاختيار بالريموت.
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(10, 6, 10, 6)
            background = rounded(Color.rgb(42, 31, 15), 10)

            setOnFocusChangeListener { v, focused ->
                v.background = rounded(
                    if (focused) gold else Color.rgb(42, 31, 15),
                    10
                )
                (v as TextView).setTextColor(
                    if (focused) Color.BLACK else Color.WHITE
                )
            }

            setOnClickListener { action() }
        }
    }

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = radiusDp.toFloat() *
                resources.displayMetrics.density
        }
    }

    private fun saveCatalog(items: List<Channel>) {
        try {
            val array = JSONArray()

            items.forEach { c ->
                array.put(
                    JSONObject()
                        .put("name", c.name)
                        .put("url", c.url)
                        .put("group", c.group)
                        .put("logo", c.logo)
                        .put("epgId", c.epgId)
                )
            }

            val temp = File(filesDir, "abdii_catalog.json.tmp")
            temp.writeText(array.toString(), Charsets.UTF_8)

            val target = File(filesDir, "abdii_catalog.json")
            if (!temp.renameTo(target)) {
                target.writeText(temp.readText(Charsets.UTF_8), Charsets.UTF_8)
                temp.delete()
            }
        } catch (e: Exception) {
            Log.e("AbdiiTV", "Catalog save failed", e)
        }
    }

    private fun restoreCatalog(): List<Channel> {
        try {
            val raw = openFileInput("abdii_catalog.json")
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }

            val array = JSONArray(raw)
            val restored = mutableListOf<Channel>()

            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val name = item.optString("name")
                val url = item.optString("url")

                if (name.isNotBlank() && url.isNotBlank()) {
                    restored.add(
                        Channel(
                            name,
                            url,
                            item.optString("group", "عام"),
                            item.optString("logo", ""),
                            item.optString("epgId", "")
                        )
                    )
                }
            }

            if (restored.isNotEmpty()) return restored
        } catch (e: Exception) {
            Log.e("AbdiiTV", "Catalog restore failed", e)
        }

        return prefs.getString("m3u", null)?.let {
            parseM3u(it)
        } ?: emptyList()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.setBackgroundColor(bg)

        favourites = prefs.getStringSet("favorites", emptySet())
            ?.toMutableSet() ?: mutableSetOf()

        buildHome()

        all = restoreCatalog().toMutableList()

        if (all.isNotEmpty()) {
            renderChannels()
            info.text = "تم استعادة ${all.size} عنصر من الاشتراك المحفوظ"
        }

        prefs.getString("epg_xml", null)?.let {
            epg = parseEpg(it).toMutableList()
            renderChannels()
        }
    }

    private fun buildHome() {
        base = FrameLayout(this)

        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 10, 18, 12)
            setBackgroundColor(Color.rgb(7, 12, 24))
        }

        base.addView(page, FrameLayout.LayoutParams(-1, -1))

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val logo = ImageView(this).apply {
            setImageResource(R.drawable.abdii_logo)
            scaleType = ImageView.ScaleType.FIT_START
        }

        header.addView(logo, LinearLayout.LayoutParams(145, 54))
        header.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        listOf(
            "الصفحة الرئيسية",
            "مباشر",
            "أفلام",
            "مسلسلات",
            "المفضلة"
        ).forEach { n ->
            header.addView(
                button(n, true) {
                    if (n == "الصفحة الرئيسية") {
                        category = "الكل"
                    } else {
                        selectCategory(n)
                    }
                    selectedGroup = "الكل"
                    renderChannels()
                },
                LinearLayout.LayoutParams(0, 48, 1f).apply {
                    setMargins(3, 0, 3, 0)
                }
            )
        }

        page.addView(header)

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 8, 0, 8)
        }

        searchInput = EditText(this).apply {
            hint = "بحث عن قناة أو فيلم أو مسلسل…"
            textSize = 14f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            isSingleLine = true
            setPadding(12, 4, 12, 4)
            background = rounded(Color.rgb(25, 35, 52), 8)

            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int
                ) {}

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int
                ) {
                    searchText = s?.toString().orEmpty()
                    renderChannels()
                }

                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }

        controls.addView(searchInput, LinearLayout.LayoutParams(0, 44, 1f))
        controls.addView(
            button("ترتيب ↕", false) { sortDialog() },
            LinearLayout.LayoutParams(105, 44)
        )
        controls.addView(
            button("EPG", false) { showEpgDialog() },
            LinearLayout.LayoutParams(85, 44)
        )
        controls.addView(
            button("الإعدادات ⚙", false) { settings() },
            LinearLayout.LayoutParams(120, 44)
        )

        page.addView(controls)

        info = label("أضف قائمة IPTV من الإعدادات", 13, Color.LTGRAY)
        page.addView(info, LinearLayout.LayoutParams(-1, 30))

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.rgb(10, 17, 30))
        }

        val leftScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
        }

        groupList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(4, 4, 4, 4)
        }

        leftScroll.addView(groupList)
        body.addView(
            leftScroll,
            LinearLayout.LayoutParams(0, -1, 0.34f).apply {
                setMargins(0, 0, 8, 0)
            }
        )

        val rightScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
        }

        contentList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(6, 4, 6, 4)
        }

        rightScroll.addView(contentList)
        body.addView(rightScroll, LinearLayout.LayoutParams(0, -1, 0.66f))
        page.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))

        playerLayer = FrameLayout(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.BLACK)
        }

        playerView = PlayerView(this).apply {
            useController = true
            controllerShowTimeoutMs = 5000
            resizeMode =
                androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
        }

        playerLayer.addView(playerView, FrameLayout.LayoutParams(-1, -1))

        titleBar = label("", 18, Color.WHITE).apply {
            setPadding(20, 16, 20, 16)
            setBackgroundColor(0x99000000.toInt())
        }

        playerLayer.addView(
            titleBar,
            FrameLayout.LayoutParams(-1, -2, Gravity.TOP)
        )

        base.addView(playerLayer, FrameLayout.LayoutParams(-1, -1))
        setContentView(base)
        renderChannels()
    }

    private fun groupButton(
        name: String,
        count: Int,
        selected: Boolean,
        action: () -> Unit
    ): TextView {
        return button("$name   $count", true, action).apply {
            textSize = 13f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12, 8, 8, 8)
            background = rounded(
                if (selected) gold else Color.rgb(27, 39, 57),
                7
            )
            setTextColor(if (selected) Color.BLACK else Color.WHITE)

            setOnFocusChangeListener { v, focused ->
                (v as TextView).apply {
                    background = rounded(
                        if (focused || selected) gold
                        else Color.rgb(27, 39, 57),
                        7
                    )
                    setTextColor(
                        if (focused || selected) Color.BLACK
                        else Color.WHITE
                    )
                }
            }
        }
    }

    private fun posterCard(ch: Channel): LinearLayout {
        val cardView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(Color.rgb(25, 36, 54), 9)
            isFocusable = true
            isFocusableInTouchMode = true
            setPadding(5, 5, 5, 5)
        }

        val poster = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.rgb(17, 25, 40))
        }

        cardView.addView(poster, LinearLayout.LayoutParams(-1, 145))
        if (ch.logo.isNotBlank()) loadLogo(ch.logo, poster)

        cardView.addView(
            label(ch.name, 12, Color.WHITE).apply {
                maxLines = 2
                gravity = Gravity.CENTER
                setPadding(3, 5, 3, 2)
            },
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        cardView.addView(
            label(
                if (ch.group.contains("مسلسلات")) "مسلسل" else "فيلم",
                10,
                gold
            ).apply {
                gravity = Gravity.CENTER
            }
        )

        cardView.setOnClickListener { play(ch) }
        cardView.setOnFocusChangeListener { v, focused ->
            v.background = rounded(
                if (focused) gold else Color.rgb(25, 36, 54),
                9
            )
        }

        return cardView
    }

    private fun liveRow(ch: Channel): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(9, 5, 9, 5)
            background = rounded(Color.rgb(27, 39, 57), 7)
            isFocusable = true
            isFocusableInTouchMode = true
        }

        val logo = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setBackgroundColor(Color.rgb(18, 27, 42))
        }

        row.addView(logo, LinearLayout.LayoutParams(48, 42))
        if (ch.logo.isNotBlank()) loadLogo(ch.logo, logo)

        row.addView(
            label(ch.name, 13, Color.WHITE).apply {
                maxLines = 1
            },
            LinearLayout.LayoutParams(0, 48, 1f).apply {
                setMargins(9, 0, 4, 0)
            }
        )

        row.addView(label(if (isFav(ch)) "★" else "☆", 18, gold))
        row.setOnClickListener { play(ch) }

        row.setOnFocusChangeListener { v, focused ->
            v.background = rounded(
                if (focused) gold else Color.rgb(27, 39, 57),
                7
            )
        }

        return row
    }

    private fun renderChannels() {
        if (!::groupList.isInitialized || !::contentList.isInitialized) return

        groupList.removeAllViews()
        contentList.removeAllViews()

        var list = filterChannels()

        if (searchText.isNotBlank()) {
            list = list.filter {
                it.name.contains(searchText, true) ||
                    it.group.contains(searchText, true) ||
                    epg.any { p ->
                        p.title.contains(searchText, true) &&
                            (p.channelId == it.epgId || p.channelId == it.name)
                    }
            }
        }

        list = when (sortMode) {
            "الاسم" -> list.sortedBy { it.name.lowercase(Locale.ROOT) }
            "المجموعة" -> list.sortedBy { it.group.lowercase(Locale.ROOT) }
            "المفضلة أولاً" -> list.sortedByDescending { isFav(it) }
            else -> list
        }

        shown = list.toMutableList()

        val isVOD = category == "أفلام" || category == "مسلسلات"
        val groups = list.groupBy {
            it.group.ifBlank { "عام" }
        }.toSortedMap()

        val groupCounts = linkedMapOf("الكل" to list.size)
        groups.forEach { (g, items) -> groupCounts[g] = items.size }

        if (category == "المفضلة") {
            groupCounts["المفضلة"] = list.size
        }

        if (selectedGroup !in groupCounts.keys) {
            selectedGroup = "الكل"
        }

        groupCounts.forEach { (g, count) ->
            groupList.addView(
                groupButton(g, count, selectedGroup == g) {
                    selectedGroup = g
                    renderChannels()
                },
                LinearLayout.LayoutParams(-1, 48).apply {
                    setMargins(2, 3, 2, 3)
                }
            )
        }

        val chosen = if (
            selectedGroup == "الكل" || selectedGroup == "المفضلة"
        ) {
            list
        } else {
            list.filter { it.group == selectedGroup }
        }

        contentList.addView(
            label(
                "${if (category == "أفلام") "الأفلام" else if (category == "مسلسلات") "المسلسلات" else if (category == "مباشر") "القنوات المباشرة" else "المحتوى"}  •  ${chosen.size}",
                16,
                gold
            ).apply {
                setTypeface(null, Typeface.BOLD)
                setPadding(6, 8, 6, 12)
            }
        )

        if (chosen.isEmpty()) {
            contentList.addView(
                label(
                    if (list.isEmpty()) "لا توجد عناصر في هذا القسم"
                    else "لا توجد عناصر في هذا التصنيف",
                    14,
                    Color.LTGRAY
                ).apply {
                    setPadding(15, 25, 15, 25)
                }
            )
        } else if (isVOD) {
            chosen.chunked(3).forEach { chunk ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.TOP
                }

                chunk.forEach { ch ->
                    row.addView(
                        posterCard(ch),
                        LinearLayout.LayoutParams(0, 205, 1f).apply {
                            setMargins(4, 4, 4, 9)
                        }
                    )
                }

                repeat(3 - chunk.size) {
                    row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                }

                contentList.addView(row)
            }
        } else {
            chosen.take(500).forEach { ch ->
                contentList.addView(
                    liveRow(ch),
                    LinearLayout.LayoutParams(-1, 54).apply {
                        setMargins(2, 3, 2, 3)
                    }
                )
            }
        }

        info.text = if (all.isEmpty()) {
            "لا توجد قائمة — افتح الإعدادات لإضافة اشتراك"
        } else {
            "${list.size} نتيجة • ${all.size} عنصر • ${epg.size} برنامج EPG"
        }
    }

    private fun loadLogo(url: String, view: ImageView) {
        thread {
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 6000
                conn.readTimeout = 6000
                conn.setRequestProperty("User-Agent", "AbdiiTV")
                val bmp = android.graphics.BitmapFactory.decodeStream(conn.inputStream)
                conn.disconnect()

                if (bmp != null) {
                    runOnUiThread { view.setImageBitmap(bmp) }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun isFav(c: Channel) = favourites.contains(c.url)

    private fun toggleFav(c: Channel) {
        if (isFav(c)) favourites.remove(c.url) else favourites.add(c.url)
        prefs.edit().putStringSet("favorites", favourites.toSet()).apply()
    }

    private fun programmeNow(c: Channel): Programme? {
        val id = c.epgId.ifBlank { c.name }
        val now = System.currentTimeMillis()

        return epg.firstOrNull {
            (it.channelId == id ||
                it.channelId == c.epgId ||
                it.channelId == c.name) &&
                now >= it.start && now < it.stop
        }
    }

    // تصنيف الأفلام والمسلسلات حسب نوع الرابط والمجموعة،
    // حتى لا تظهر عناصر المسلسلات ضمن القنوات المباشرة.
    private fun filterChannels(): List<Channel> {
        return when (category) {
            "رياضة" -> all.filter {
                val t = (it.group + " " + it.name).lowercase(Locale.ROOT)
                t.contains("sport") ||
                    t.contains("رياض") ||
                    t.contains("football") ||
                    t.contains("soccer") ||
                    t.contains("bein")
            }

            "أفلام" -> all.filter {
                it.group.startsWith("أفلام •") &&
                    !it.url.startsWith("series:")
            }

            "مسلسلات" -> all.filter {
                it.url.startsWith("series:") ||
                    it.group.startsWith("مسلسلات •")
            }

            "مباشر" -> all.filter {
                it.group.startsWith("مباشر •") ||
                    (!it.group.startsWith("أفلام •") &&
                        !it.group.startsWith("مسلسلات •") &&
                        !it.url.startsWith("series:"))
            }

            "المفضلة" -> all.filter { isFav(it) }

            "متابعة" -> all.filter {
                it.url == prefs.getString("last_channel_url", null)
            }

            else -> all
        }
    }

    private fun selectCategory(n: String) {
        category = n
        selectedGroup = "الكل"
        renderChannels()
    }

    private fun sortDialog() {
        AlertDialog.Builder(this)
            .setTitle("ترتيب القنوات")
            .setItems(
                arrayOf("الافتراضي", "الاسم", "المجموعة", "المفضلة أولاً")
            ) { _, which ->
                sortMode = arrayOf(
                    "الافتراضي",
                    "الاسم",
                    "المجموعة",
                    "المفضلة أولاً"
                )[which]
                renderChannels()
            }
            .show()
    }

    private fun showEpgDialog() {
        val url = EditText(this).apply {
            hint = "رابط XMLTV / EPG"
            setText(prefs.getString("epg_url", ""))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }

        AlertDialog.Builder(this)
            .setTitle("دليل البرامج EPG")
            .setView(url)
            .setPositiveButton("تحميل") { _, _ ->
                loadEpg(url.text.toString().trim())
            }
            .setNeutralButton("عرض الآن") { _, _ -> showEpgNow() }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun loadEpg(url: String) {
        if (url.isBlank()) {
            showEpgNow()
            return
        }

        info.text = "تحميل دليل البرامج…"

        thread {
            try {
                val xml = URL(url).openStream().bufferedReader().use {
                    it.readText()
                }

                val parsed = parseEpg(xml)

                runOnUiThread {
                    epg = parsed.toMutableList()
                    prefs.edit()
                        .putString("epg_xml", xml)
                        .putString("epg_url", url)
                        .apply()

                    renderChannels()
                    Toast.makeText(
                        this,
                        "تم تحميل ${epg.size} برنامج",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    info.text = "تعذر تحميل EPG: ${e.message}"
                }
            }
        }
    }

    private fun parseEpg(xml: String): List<Programme> {
        val out = mutableListOf<Programme>()

        try {
            val parser = XmlPullParserFactory.newInstance().newPullParser()
            parser.setInput(xml.reader())

            var event = parser.eventType
            var ch = ""
            var start = 0L
            var stop = 0L
            var title = ""
            var desc = ""

            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "programme" -> {
                            ch = parser.getAttributeValue(null, "channel") ?: ""
                            start = parseXmlTime(
                                parser.getAttributeValue(null, "start") ?: ""
                            )
                            stop = parseXmlTime(
                                parser.getAttributeValue(null, "stop") ?: ""
                            )
                            title = ""
                            desc = ""
                        }

                        "title" -> title = parser.nextText()
                        "desc" -> desc = parser.nextText()
                    }
                } else if (
                    event == XmlPullParser.END_TAG &&
                    parser.name == "programme" &&
                    title.isNotBlank()
                ) {
                    out.add(Programme(ch, start, stop, title, desc))
                }

                event = parser.next()
            }
        } catch (_: Exception) {
        }

        return out
    }

    private fun parseXmlTime(raw: String): Long {
        try {
            val format = SimpleDateFormat(
                "yyyyMMddHHmmss Z",
                Locale.US
            )
            return format.parse(raw.trim())?.time ?: 0
        } catch (_: Exception) {
            try {
                val fmt = SimpleDateFormat(
                    "yyyyMMddHHmmss",
                    Locale.US
                )
                fmt.timeZone = TimeZone.getTimeZone("UTC")
                return fmt.parse(raw.take(14))?.time ?: 0
            } catch (_: Exception) {
                return 0
            }
        }
    }

    private fun showEpgNow() {
        val now = System.currentTimeMillis()
        val entries = epg.filter {
            now >= it.start && now < it.stop
        }.take(50)

        val text = entries.joinToString("\n\n") { p ->
            "${channelName(p.channelId)}\n${p.title}\n${p.detail}"
        }

        AlertDialog.Builder(this)
            .setTitle("يعرض الآن")
            .setMessage(
                if (text.isBlank()) {
                    "لا يوجد دليل برامج حالياً. حمّل ملف XMLTV."
                } else {
                    text
                }
            )
            .setPositiveButton("حسناً", null)
            .show()
    }

    private fun channelName(id: String) =
        all.firstOrNull {
            it.epgId == id || it.name == id
        }?.name ?: id

    private fun settings() {
        val url = EditText(this).apply {
            hint = "رابط M3U / Xtream"
            setText(prefs.getString("url", ""))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }

        val user = EditText(this).apply {
            hint = "اسم المستخدم (اختياري)"
            setText(prefs.getString("username", ""))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }

        val pass = EditText(this).apply {
            hint = "كلمة المرور (اختياري)"
            inputType =
                android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("password", ""))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }

        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(15, 8, 15, 8)
            addView(url)
            addView(user)
            addView(pass)
            addView(
                label(
                    "يمكن إدخال رابط M3U مباشر أو بيانات مستخدم إذا كان رابط المزود يدعمها.",
                    12,
                    Color.LTGRAY
                )
            )
        }

        AlertDialog.Builder(this)
            .setTitle("إعدادات قائمة IPTV")
            .setView(form)
            .setPositiveButton("تحميل") { _, _ ->
                prefs.edit()
                    .putString("url", url.text.toString())
                    .putString("username", user.text.toString())
                    .putString("password", pass.text.toString())
                    .apply()

                loadPlaylist(
                    url.text.toString().trim(),
                    user.text.toString().trim(),
                    pass.text.toString()
                )
            }
            .setNeutralButton("اختيار ملف M3U") { _, _ -> pickFile() }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun requestText(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 20000
            instanceFollowRedirects = true
            setRequestProperty(
                "Accept",
                "application/json, text/plain, */*"
            )
            setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 10; Android TV) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
            )
            setRequestProperty("Connection", "close")
        }

        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) {
                conn.inputStream
            } else {
                conn.errorStream
            }

            val body = stream?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }.orEmpty()

            if (code !in 200..299) {
                throw Exception(
                    "HTTP $code${if (body.isNotBlank()) ": ${body.take(180)}" else ""}"
                )
            }

            body
        } finally {
            conn.disconnect()
        }
    }

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")

    private fun loadPlaylist(
        url: String,
        username: String,
        password: String
    ) {
        if (url.isBlank()) {
            info.text = "أدخل عنوان الخادم"
            return
        }

        info.text = "جارٍ الاتصال بالخادم والتحقق من الاشتراك…"

        thread {
            try {
                val clean = url.trim().trimEnd('/')
                val base = clean
                    .substringBefore("/get.php")
                    .substringBefore("/player_api.php")
                    .substringBefore("?")
                    .trimEnd('/')

                val u = enc(username)
                val p = enc(password)

                if (username.isNotBlank() && password.isNotBlank()) {
                    val api = "$base/player_api.php?username=$u&password=$p"
                    val auth = JSONObject(requestText(api))

                    val userInfo = auth.optJSONObject("user_info")
                        ?: throw Exception(
                            "استجابة الخادم غير متوافقة مع Xtream Codes"
                        )

                    val authValue = userInfo.opt("auth")
                    val authenticated = when (authValue) {
                        is Boolean -> authValue
                        is Number -> authValue.toInt() == 1
                        else -> authValue?.toString() == "1"
                    }

                    if (!authenticated) {
                        throw Exception(
                            "رفض الخادم بيانات الاشتراك أو صلاحية الحساب"
                        )
                    }

                    val status = userInfo.optString("status", "")
                    if (
                        status.equals("Disabled", true) ||
                        status.equals("Expired", true)
                    ) {
                        throw Exception(
                            "الاشتراك موقوف أو منتهي لدى مزود الخدمة"
                        )
                    }

                    val loaded = mutableListOf<Channel>()

                    fun categoryNames(action: String): Map<String, String> {
                        return try {
                            val arr = JSONArray(
                                requestText("$api&action=$action")
                            )

                            buildMap {
                                for (i in 0 until arr.length()) {
                                    val item = arr.optJSONObject(i) ?: continue
                                    val id = item.optString("category_id")
                                    val name = item.optString("category_name")

                                    if (id.isNotBlank() && name.isNotBlank()) {
                                        put(id, name)
                                    }
                                }
                            }
                        } catch (_: Exception) {
                            emptyMap()
                        }
                    }

                    val liveCategories =
                        categoryNames("get_live_categories")
                    val vodCategories =
                        categoryNames("get_vod_categories")
                    val seriesCategories =
                        categoryNames("get_series_categories")

                    fun append(
                        action: String,
                        kind: String,
                        categories: Map<String, String>
                    ) {
                        val arr = JSONArray(
                            requestText("$api&action=$action")
                        )

                        Log.d(
                            "AbdiiTV",
                            "$action returned ${arr.length()} items"
                        )

                        for (i in 0 until arr.length()) {
                            val item = arr.optJSONObject(i) ?: continue

                            val id = item.optString(
                                "stream_id",
                                item.optString("series_id", "")
                            )

                            val name = item.optString(
                                "name",
                                item.optString("title", "")
                            )

                            if (id.isBlank() || name.isBlank()) continue

                            val logo = item.optString(
                                "stream_icon",
                                item.optString("cover", "")
                            )

                            val defaultExt = if (kind == "live") "ts" else "mp4"
                            val ext = item.optString(
                                "container_extension",
                                defaultExt
                            ).ifBlank { defaultExt }

                            val streamUrl = when (kind) {
                                "live" -> "$base/live/$u/$p/$id.$ext"
                                "movie" -> "$base/movie/$u/$p/$id.$ext"
                                else -> "series:$id"
                            }

                            val categoryId = item.opt("category_id")
                                ?.toString()
                                ?.takeUnless { it == "null" }
                                .orEmpty()

                            val categoryName =
                                item.optString("category_name")
                                    .takeIf { it.isNotBlank() }
                                    ?: categories[categoryId].orEmpty()

                            val displayGroup = when (kind) {
                                "movie" ->
                                    "أفلام • ${categoryName.ifBlank { "عام" }}"
                                "series" ->
                                    "مسلسلات • ${categoryName.ifBlank { "عام" }}"
                                else ->
                                    "مباشر • ${categoryName.ifBlank { "عام" }}"
                            }

                            loaded.add(
                                Channel(
                                    name,
                                    streamUrl,
                                    displayGroup,
                                    logo,
                                    item.optString("epg_channel_id", "")
                                )
                            )
                        }
                    }

                    append(
                        "get_live_streams",
                        "live",
                        liveCategories
                    )
                    append(
                        "get_vod_streams",
                        "movie",
                        vodCategories
                    )
                    append(
                        "get_series",
                        "series",
                        seriesCategories
                    )

                    if (loaded.isEmpty()) {
                        throw Exception(
                            "تم الاتصال بالخادم لكن لم يرجع أي قنوات أو محتوى. راجع صلاحيات API لدى المزود."
                        )
                    }

                    val m3u = buildString {
                        append("#EXTM3U\n")

                        loaded.forEach { c ->
                            append(
                                "#EXTINF:-1 tvg-logo=\"${c.logo}\" group-title=\"${c.group}\",${c.name}\n"
                            )
                            append(c.url).append('\n')
                        }
                    }

                    saveCatalog(loaded)

                    runOnUiThread {
                        all = loaded
                        prefs.edit()
                            .putString("url", url)
                            .putString("username", username)
                            .putString("password", password)
                            .putString("m3u", m3u)
                            .apply()

                        category = "الكل"
                        selectedGroup = "الكل"
                        renderChannels()

                        info.text =
                            "تم الاتصال بنجاح • ${loaded.size} عنصر (مباشر وأفلام ومسلسلات)"

                        Toast.makeText(
                            this,
                            "تم تحميل ${loaded.size} عنصر",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                } else {
                    val target = if (clean.contains("get.php", true)) {
                        clean
                    } else {
                        "$base/get.php"
                    }

                    val full = if (target.contains("?")) {
                        target
                    } else {
                        "$target?type=m3u_plus&output=ts"
                    }

                    val body = requestText(full)
                    val parsed = parseM3u(body)

                    if (parsed.isEmpty()) {
                        throw Exception(
                            "الرابط استجاب لكن لم يعرض قائمة M3U صالحة"
                        )
                    }

                    runOnUiThread {
                        savePlaylist(body)
                        info.text = "تم تحميل ${parsed.size} قناة"
                    }
                }
            } catch (e: Exception) {
                val msg = when {
                    e.message?.contains("HTTP 403") == true ->
                        "الخادم رفض طلب التطبيق (403). بياناتك تعمل في التطبيق الآخر؛ نحتاج مطابقة طريقة API التي يستخدمها مزودك."

                    e.message?.contains("UnknownHost", true) == true ->
                        "تعذر العثور على عنوان الخادم. تحقق من اسم النطاق والإنترنت."

                    else ->
                        "فشل تحميل الاشتراك: ${e.message ?: "خطأ غير معروف"}"
                }

                runOnUiThread {
                    info.text = msg
                    AlertDialog.Builder(this)
                        .setTitle("تعذر تحميل الاشتراك")
                        .setMessage(msg)
                        .setPositiveButton("حسناً", null)
                        .show()
                }
            }
        }
    }

    private fun pickFile() {
        val i = android.content.Intent(
            android.content.Intent.ACTION_OPEN_DOCUMENT
        ).apply {
            type = "*/*"
            addCategory(android.content.Intent.CATEGORY_OPENABLE)
        }

        startActivityForResult(i, 404)
    }

    @Deprecated("Legacy result handler")
    override fun onActivityResult(
        req: Int,
        res: Int,
        data: android.content.Intent?
    ) {
        super.onActivityResult(req, res, data)

        if (req == 404 && res == RESULT_OK && data?.data != null) {
            try {
                contentResolver.openInputStream(data.data!!)
                    ?.bufferedReader()
                    ?.use { savePlaylist(it.readText()) }
            } catch (e: Exception) {
                Toast.makeText(
                    this,
                    "تعذر قراءة الملف",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun savePlaylist(text: String) {
        all = parseM3u(text).toMutableList()
        saveCatalog(all)
        prefs.edit().putString("m3u", text).apply()
        category = "الكل"
        selectedGroup = "الكل"
        renderChannels()
    }

    private fun parseM3u(text: String): List<Channel> {
        val out = mutableListOf<Channel>()
        var n = "قناة"
        var g = "عام"
        var logo = ""
        var epgid = ""

        text.lines().forEach { raw ->
            val line = raw.trim()

            if (line.startsWith("#EXTINF", true)) {
                n = line.substringAfter(",", "قناة").trim()

                g = Regex(
                    "group-title=\"([^\"]*)\"",
                    RegexOption.IGNORE_CASE
                ).find(line)?.groupValues?.get(1) ?: "عام"

                logo = Regex(
                    "tvg-logo=\"([^\"]*)\"",
                    RegexOption.IGNORE_CASE
                ).find(line)?.groupValues?.get(1) ?: ""

                epgid = Regex(
                    "tvg-id=\"([^\"]*)\"",
                    RegexOption.IGNORE_CASE
                ).find(line)?.groupValues?.get(1) ?: ""
            } else if (line.isNotBlank() && !line.startsWith("#")) {
                out.add(Channel(n, line, g, logo, epgid))
                n = "قناة"
                g = "عام"
                logo = ""
                epgid = ""
            }
        }

        return out
    }

    private fun openSeries(seriesId: String, seriesName: String) {
        info.text = "جارٍ تحميل حلقات $seriesName…"

        thread {
            try {
                val base = (prefs.getString("url", "") ?: "")
                    .trim()
                    .trimEnd('/')
                    .substringBefore("?")
                    .substringBefore("/player_api.php")

                val user = enc(prefs.getString("username", "") ?: "")
                val pass = enc(prefs.getString("password", "") ?: "")

                val json = JSONObject(
                    requestText(
                        "$base/player_api.php?username=$user&password=$pass&action=get_series_info&series_id=${enc(seriesId)}"
                    )
                )

                val seasons = json.optJSONObject("episodes")
                    ?: throw Exception(
                        "لم يُرجع الخادم حلقات لهذا المسلسل"
                    )

                val labels = mutableListOf<String>()
                val urls = mutableListOf<String>()
                val keys = seasons.keys()

                while (keys.hasNext()) {
                    val season = keys.next()
                    val episodes = seasons.optJSONArray(season) ?: continue

                    for (i in 0 until episodes.length()) {
                        val ep = episodes.optJSONObject(i) ?: continue
                        val id = ep.optString("id")

                        if (id.isBlank()) continue

                        val title = ep.optString(
                            "title",
                            ep.optString("episode_num", "حلقة ${i + 1}")
                        )

                        val ext = ep.optString(
                            "container_extension",
                            "mp4"
                        ).ifBlank { "mp4" }

                        labels.add("الموسم $season • $title")
                        urls.add("$base/series/$user/$pass/$id.$ext")
                    }
                }

                runOnUiThread {
                    info.text =
                        "تم تحميل ${labels.size} حلقة من $seriesName"

                    if (labels.isEmpty()) {
                        AlertDialog.Builder(this)
                            .setTitle(seriesName)
                            .setMessage("لا توجد حلقات متاحة من الخادم.")
                            .setPositiveButton("حسناً", null)
                            .show()
                    } else {
                        AlertDialog.Builder(this)
                            .setTitle(seriesName)
                            .setItems(labels.toTypedArray()) { _, which ->
                                play(
                                    Channel(
                                        labels[which],
                                        urls[which],
                                        "مسلسلات"
                                    )
                                )
                            }
                            .setNegativeButton("إغلاق", null)
                            .show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    info.text = "تعذر تحميل الحلقات: ${e.message}"

                    AlertDialog.Builder(this)
                        .setTitle("تعذر تحميل المسلسل")
                        .setMessage(e.message ?: "خطأ غير معروف")
                        .setPositiveButton("حسناً", null)
                        .show()
                }
            }
        }
    }

    // مشغل موحّد للقنوات والأفلام والحلقات، مع دعم HTTP وإعادة التوجيه.
    private fun play(ch: Channel) {
        if (ch.url.startsWith("series:")) {
            openSeries(ch.url.substringAfter("series:"), ch.name)
            return
        }

        prefs.edit()
            .putString("last_channel_url", ch.url)
            .apply()

        playerLayer.visibility = View.VISIBLE
        page.visibility = View.GONE
        titleBar.text = "العبدي TV • ${ch.name}"

        if (player == null) {
            val httpFactory = DefaultHttpDataSource.Factory()
                .setUserAgent(
                    "Mozilla/5.0 (Linux; Android TV) AppleWebKit/537.36 Chrome/120.0 Safari/537.36"
                )
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(30000)

            player = ExoPlayer.Builder(this)
                .setMediaSourceFactory(
                    DefaultMediaSourceFactory(httpFactory)
                )
                .build()

            playerView.player = player

            player?.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    Log.e(
                        "AbdiiTV",
                        "Playback error: ${error.errorCodeName}",
                        error
                    )

                    Toast.makeText(
                        this@MainActivity,
                        "تعذر تشغيل الفيديو: ${error.errorCodeName}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            })
        }

        player?.apply {
            stop()
            clearMediaItems()
            setMediaItem(MediaItem.fromUri(Uri.parse(ch.url)))
            prepare()
            playWhenReady = true
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (
            playerLayer.visibility == View.VISIBLE &&
            keyCode == KeyEvent.KEYCODE_BACK
        ) {
            player?.pause()
            playerLayer.visibility = View.GONE
            page.visibility = View.VISIBLE
            renderChannels()
            return true
        }

        return super.onKeyDown(keyCode, event)
    }

    override fun onStop() {
        player?.pause()
        super.onStop()
    }

    override fun onDestroy() {
        player?.release()
        player = null
        super.onDestroy()
    }
}
