package com.quranalkamil.app

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: SharedPreferences
    private var fontSize = 26f
    private var nightMode = false
    private var bgColor = "#F5F0E8"
    private var textColor = "#1A1A1A"
    private var accentColor = "#1B5E20"
    private var cardColorHex = "#FFFFFF"
    // Parsed color ints (parsed once in updateColors, not on every bind)
    private var bgColorInt = 0
    private var textColorInt = 0
    private var accentColorInt = 0
    private var cardColorInt = 0
    private var borderColorInt = 0
    private var mutedColorInt = 0
    private var buttonColorInt = 0
    private val highlightColorInt = android.graphics.Color.parseColor("#BFE6CE")
    private val DB_ASSET_VER = 1
    // Surah names indexed by (id-1) for O(1) lookup (built at load)
    private var surahNames: List<String> = emptyList()
    // Precompiled normalize patterns (were recompiled for all 6236 verses)
    private val diacriticsRegex = Regex("[\u0640\u064B-\u06ED]")
    private val alefRegex = Regex("[إأآ]")
    private val backStack = mutableListOf<() -> Unit>()

    // Quran data loaded once into memory (no repeated DB opens).
    // Staged startup: surahs first (home shows in well under a second),
    // verses next in the background, search index lazily on first search.
    private var surahs: List<Surah> = emptyList()
    @Volatile private var ayahsBySurah: Map<Int, List<Ayah>> = emptyMap()
    @Volatile private var searchIndex: List<SearchEntry> = emptyList()
    @Volatile private var ayahsLoaded = false
    @Volatile private var searchIndexBuilt = false
    private val searchIndexLock = Any()
    private var readerWaitRetries = 0

    // Reader state.
    private lateinit var pager: ViewPager2
    private lateinit var readerToolbar: LinearLayout
    private lateinit var readerBottom: LinearLayout
    private lateinit var readerTitle: TextView
    private lateinit var readerInfo: TextView
    private lateinit var readerFavBtn: Button
    private var currentPage = 1
    private var pendingHighlight: Pair<Int, Int>? = null
    private var chromeVisible = true
    private var hideRunnable: Runnable? = null
    // Bounded LRU page cache (was unbounded: all 604 pages retained)
    private val pageDataCache = object : LinkedHashMap<Int, PageData>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, PageData>?): Boolean = size > 60
    }

    private data class SearchEntry(val surah: Int, val ayah: Int, val normText: String)
    private data class Seg(val surah: Int, val ayah: Int, val start: Int, val end: Int)
    private data class PageData(val header: String, val body: String, val segs: List<Seg>)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("quran_prefs", Context.MODE_PRIVATE)
        fontSize = prefs.getFloat("font_size", 26f)
        nightMode = prefs.getBoolean("night_mode", false)
        updateColors()
        // Load off the UI thread: show a plain loading screen first so the
        // first frame is instant (6236 verses + normalization used to block
        // onCreate). Db copy is atomic (temp file + rename) and versioned,
        // so an interrupted copy can never leave a corrupt db behind and an
        // updated asset db replaces the old one exactly once.
        val dbFile = File(filesDir, "quran.db")
        val loading = TextView(this).apply {
            text = "جارٍ تحميل المصحف..."
            textSize = 20f
            gravity = android.view.Gravity.CENTER
            setTextColor(textColorInt)
            setBackgroundColor(bgColorInt)
        }
        setContentView(loading)
        Thread {
            try {
                val dbVer = prefs.getInt("db_asset_ver", 0)
                if (dbVer != DB_ASSET_VER || !dbFile.exists()) {
                    val tmp = File(filesDir, "quran.db.tmp")
                    assets.open("quran.db").use { input ->
                        tmp.outputStream().use { output -> input.copyTo(output) }
                    }
                    if (dbFile.exists()) dbFile.delete()
                    tmp.renameTo(dbFile)
                    prefs.edit().putInt("db_asset_ver", DB_ASSET_VER).apply()
                }
            } catch (ignored: Exception) {}
            loadSurahs(dbFile)
            runOnUiThread {
                if (!isFinishing && !isDestroyed) showHome()
            }
            // Verses load right after, still off the UI thread; the reader
            // waits briefly for this flag if tapped immediately.
            loadAyahs(dbFile)
            // Warm MushafMap lazy CSV parsing on this background thread
            try { MushafMap.pageOf(1, 1); MushafMap.juzOf(1, 1) } catch (ignored: Exception) {}
        }.start()
    }

    override fun onBackPressed() {
        if (backStack.isNotEmpty()) {
            val back = backStack.removeAt(backStack.size - 1)
            back.invoke()
        } else {
            super.onBackPressed()
        }
    }

    override fun onPause() {
        super.onPause()
        if (::pager.isInitialized) savePositionForPage(currentPage)
    }

    // ---------- data ----------

    // Stage 1 (fast, ~114 rows): enough to show the home screen.
    private fun loadSurahs(dbFile: File) {
        val db = android.database.sqlite.SQLiteDatabase.openDatabase(dbFile.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
        val surahList = mutableListOf<Surah>()
        db.rawQuery("SELECT id, name, ayah_count FROM surahs ORDER BY id", null).use { c ->
            while (c.moveToNext()) surahList.add(Surah(c.getInt(0), c.getString(1), c.getInt(2)))
        }
        db.close()
        surahs = surahList
        surahNames = surahList.map { it.name }
    }

    // Stage 2: raw verses only (no normalization = the slow part).
    // Builds into a local map and publishes it atomically.
    private fun loadAyahs(dbFile: File) {
        val db = android.database.sqlite.SQLiteDatabase.openDatabase(dbFile.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
        val local = mutableMapOf<Int, MutableList<Ayah>>()
        db.rawQuery("SELECT surah_id, ayah_number, text FROM ayahs ORDER BY surah_id, ayah_number", null).use { c ->
            while (c.moveToNext()) {
                val sid = c.getInt(0); val an = c.getInt(1); val txt = c.getString(2)
                local.getOrPut(sid) { mutableListOf() }.add(Ayah(an, txt))
            }
        }
        db.close()
        ayahsBySurah = local
        ayahsLoaded = true
    }

    // Search normalization is deferred to first search (background thread),
    // so startup never pays for 6236 normalize() passes.
    private fun buildSearchIndex() {
        if (searchIndexBuilt) return
        synchronized(searchIndexLock) {
            if (searchIndexBuilt) return
            var waited = 0
            while (!ayahsLoaded && waited < 200) {
                try { Thread.sleep(10) } catch (ignored: Exception) {}
                waited++
            }
            val built = ArrayList<SearchEntry>(6236)
            val all = ayahsBySurah
            for (s in surahs) {
                val list = all[s.id] ?: continue
                for (a in list) built.add(SearchEntry(s.id, a.number, normalize(a.text)))
            }
            searchIndex = built
            searchIndexBuilt = true
        }
    }

    private fun ayahText(surah: Int, ayah: Int): String = ayahsBySurah[surah]?.getOrNull(ayah - 1)?.text ?: ""

    private fun surahName(surah: Int): String {
        val idx = surah - 1
        if (idx in surahNames.indices && surahs.getOrNull(idx)?.id == surah) return surahNames[idx]
        return surahs.firstOrNull { it.id == surah }?.name ?: "سورة $surah"
    }

    private fun normalize(s: String): String {
        var r = s.replace(diacriticsRegex, "")
        r = r.replace(alefRegex, "ا").replace("ى", "ي").replace("ؤ", "و").replace("ئ", "ي").replace("ة", "ه")
        return r
    }

    // ---------- theme / helpers ----------

    private fun updateColors() {
        // لوحة أخضر/أبيض: فاتح (نعناعي فاتح + زمردي) وليلي (أخضر غامق جداً)
        if (nightMode) {
            bgColor = "#0C1A13"; textColor = "#E9F4EC"; accentColor = "#63CE8F"; cardColorHex = "#142A1E"
            borderColorInt = android.graphics.Color.parseColor("#20513A")
            mutedColorInt = android.graphics.Color.parseColor("#9DB8A6")
            buttonColorInt = android.graphics.Color.parseColor("#15663F")
        } else {
            bgColor = "#F3F8F4"; textColor = "#14231B"; accentColor = "#0B6B44"; cardColorHex = "#FFFFFF"
            borderColorInt = android.graphics.Color.parseColor("#D8EADD")
            mutedColorInt = android.graphics.Color.parseColor("#64796B")
            buttonColorInt = android.graphics.Color.parseColor("#0B6B44")
        }
        bgColorInt = android.graphics.Color.parseColor(bgColor)
        textColorInt = android.graphics.Color.parseColor(textColor)
        accentColorInt = android.graphics.Color.parseColor(accentColor)
        cardColorInt = android.graphics.Color.parseColor(cardColorHex)
    }

    // ---------- خلفيات مرئية (تنسيق فقط) ----------

    private fun roundedBg(fill: Int, stroke: Int, radiusDp: Int): GradientDrawable {
        val d = GradientDrawable()
        d.shape = GradientDrawable.RECTANGLE
        d.cornerRadius = dp(radiusDp).toFloat()
        d.setColor(fill)
        if (stroke != 0) d.setStroke(dp(1), stroke)
        return d
    }

    private fun cardBg(): GradientDrawable = roundedBg(cardColorInt, borderColorInt, 16)

    private fun rippleButtonBg(): RippleDrawable =
        RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), roundedBg(buttonColorInt, 0, 16), null)

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun makeScroll(content: View): ScrollView {
        val sv = ScrollView(this)
        sv.addView(content)
        return sv
    }

    private fun baseLayout(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(24), dp(20), dp(24))
        setBackgroundColor(Color.parseColor(bgColor))
    }

    private fun headerTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 30f
        gravity = Gravity.CENTER
        setPadding(0, 0, 0, dp(8))
        setTextColor(Color.parseColor(accentColor))
        setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun bigButton(text: String, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        textSize = 17f
        isAllCaps = false
        setPadding(dp(14), dp(13), dp(14), dp(13))
        setTextColor(Color.WHITE)
        background = rippleButtonBg()
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(0, dp(4), 0, dp(4))
        }
    }

    private fun buttonRow(a: Pair<String, () -> Unit>, b: Pair<String, () -> Unit>): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lp.setMargins(dp(4), dp(4), dp(4), dp(4))
        row.addView(bigButton(a.first, a.second).apply { layoutParams = lp })
        row.addView(bigButton(b.first, b.second).apply { layoutParams = LinearLayout.LayoutParams(lp) })
        row.setPadding(0, dp(2), 0, dp(2))
        return row
    }

    private fun lastPosition(): Pair<Int, Int> {
        val s = prefs.getInt("last_pos_surah", 0)
        val a = prefs.getInt("last_pos_ayah", 0)
        if (s in 1..114 && a >= 1) return Pair(s, a)
        val ls = prefs.getInt("last_surah", 1)
        val la = prefs.getInt("last_ayah_$ls", 1)
        return Pair(ls.coerceIn(1, 114), la.coerceAtLeast(1))
    }

    private fun savePositionForPage(page: Int) {
        val (s, a) = MushafMap.pageStart(page)
        prefs.edit()
            .putInt("last_page", page)
            .putInt("last_surah", s)
            .putInt("last_ayah_$s", a)
            .putInt("last_pos_surah", s)
            .putInt("last_pos_ayah", a)
            .apply()
    }

    private fun bookmarks(): MutableSet<String> =
        (prefs.getStringSet("bookmarks", mutableSetOf<String>()) ?: mutableSetOf()).toMutableSet()

    private fun saveBookmarks(set: Set<String>) {
        prefs.edit().putStringSet("bookmarks", set).apply()
    }

    private fun readerActive(): Boolean = ::pager.isInitialized && pager.isAttachedToWindow

    // ---------- home ----------

    private fun showHome() {
        val layout = baseLayout()
        layout.addView(headerTitle("القرآن الكريم"))
        layout.addView(TextView(this).apply {
            text = "QURAN AL-KAMIL"
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(20))
            setTextColor(mutedColorInt)
        })

        val (ls, la) = lastPosition()
        val lastPage = MushafMap.pageOf(ls, la)
        val continueCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(16))
            background = cardBg()
        }
        continueCard.addView(TextView(this).apply {
            text = "آخر موضع قراءة"
            textSize = 14f
            setTextColor(mutedColorInt)
        })
        continueCard.addView(TextView(this).apply {
            text = "${surahName(ls)} — آية $la"
            textSize = 22f
            setPadding(0, dp(4), 0, dp(2))
            setTextColor(Color.parseColor(textColor))
        })
        continueCard.addView(TextView(this).apply {
            text = "صفحة $lastPage · الجزء ${MushafMap.juzOf(ls, la)}"
            textSize = 15f
            setPadding(0, 0, 0, dp(8))
            setTextColor(Color.parseColor(accentColor))
        })
        continueCard.addView(bigButton("متابعة القراءة") { jumpToAyah(ls, la, { showHome() }) })
        layout.addView(continueCard)
        layout.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(16)) })

        layout.addView(buttonRow("قائمة السور" to { backStack.add { showHome() }; showSurahList() },
            "البحث في القرآن" to { backStack.add { showHome() }; showSearch() }))
        layout.addView(buttonRow("الأجزاء (30 جزءاً)" to { showJuzPicker() },
            "الانتقال إلى صفحة" to { showPagePicker() }))
        layout.addView(buttonRow("المفضلة" to { backStack.add { showHome() }; showFavorites() },
            "الإعدادات" to { backStack.add { showHome() }; showSettings() }))
        layout.addView(bigButton("حول التطبيق") { backStack.add { showHome() }; showAbout() })

        layout.addView(TextView(this).apply {
            text = "المصحف بالرسم العثماني — ترقيم الصفحات وفق طبعة المدينة المنورة (604 صفحات)"
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, 0)
            setTextColor(mutedColorInt)
        })
        setContentView(makeScroll(layout))
    }

    // ---------- surah list ----------

    private fun showSurahList(backTo: () -> Unit = { showHome() }) {
        val layout = baseLayout()
        layout.addView(headerTitle("سور القرآن الكريم"))

        val filterInput = EditText(this).apply {
            hint = "ابحث باسم السورة..."
            textSize = 17f
            setTextColor(Color.parseColor(textColor))
            background = roundedBg(cardColorInt, borderColorInt, 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        layout.addView(filterInput)
        val listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(listContainer)

        fun render(filter: String) {
            listContainer.removeAllViews()
            val q = normalize(filter.trim())
            for (s in surahs) {
                if (q.isNotEmpty() && !normalize(s.name).contains(q)) continue
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(dp(10), dp(10), dp(10), dp(10))
                    background = cardBg()
                    gravity = Gravity.CENTER_VERTICAL
                }
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.setMargins(0, 0, 0, dp(6))
                row.layoutParams = lp
                val badge = TextView(this).apply {
                    text = s.id.toString()
                    textSize = 16f
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(accentColorInt)
                    }
                    val sz = dp(44)
                    layoutParams = LinearLayout.LayoutParams(sz, sz)
                }
                row.addView(badge)
                val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
                texts.addView(TextView(this).apply {
                    text = s.name
                    textSize = 21f
                    setTextColor(Color.parseColor(textColor))
                })
                texts.addView(TextView(this).apply {
                    text = "${s.ayahCount} آية · ${if (MushafMap.isMakki(s.id)) "مكية" else "مدنية"}"
                    textSize = 14f
                    setTextColor(mutedColorInt)
                })
                row.addView(texts)
                row.setOnClickListener { jumpToAyah(s.id, 1, backTo) }
                listContainer.addView(row)
            }
            if (listContainer.childCount == 0) {
                listContainer.addView(TextView(this).apply {
                    text = "لا نتائج مطابقة"
                    textSize = 17f
                    gravity = Gravity.CENTER
                    setPadding(0, dp(24), 0, 0)
                    setTextColor(Color.parseColor(textColor))
                })
            }
        }
        render("")
        filterInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { render(s?.toString() ?: "") }
        })
        setContentView(makeScroll(layout))
    }

    // ---------- mushaf reader ----------

    private fun showReader(page: Int) {
        if (!ayahsLoaded) {
            // Verses still loading on the background thread (normally
            // well under a second); retry shortly instead of showing
            // empty pages, with a hard cap against a broken db.
            if (readerWaitRetries < 60) {
                readerWaitRetries++
                window.decorView.postDelayed({
                    if (!isFinishing && !isDestroyed) showReader(page)
                }, 50)
                return
            }
            readerWaitRetries = 0
            Toast.makeText(this, "تعذر تحميل بيانات المصحف، أعد فتح التطبيق", Toast.LENGTH_LONG).show()
            showHome()
            return
        }
        readerWaitRetries = 0
        val root = FrameLayout(this).apply {
            // Backdrop visible in the margins around the framed page.
            setBackgroundColor(if (nightMode) Color.parseColor("#0C1A13") else Color.parseColor("#E2F0E7"))
        }

        pager = ViewPager2(this).apply {
            id = View.generateViewId()
            orientation = ViewPager2.ORIENTATION_HORIZONTAL
            offscreenPageLimit = 2
            adapter = PageAdapter()
        }
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                currentPage = position + 1
                updateReaderChrome()
                savePositionForPage(currentPage)
                if (chromeVisible) scheduleHide()
            }
        })
        root.addView(pager, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            // Fixed insets: the framed page never slides under the toolbars,
            // so hiding/showing chrome never reflows the page.
            setMargins(dp(12), dp(64), dp(12), dp(60))
        })

        readerToolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setBackgroundColor(Color.parseColor(if (nightMode) "#E6142A1E" else "#E60B6B44"))
        }
        fun toolBtn(text: String, onClick: () -> Unit): Button = Button(this).apply {
            this.text = text
            textSize = 16f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(48))
        }
        readerToolbar.addView(toolBtn("رجوع") { onBackPressed() })
        readerTitle = TextView(this).apply {
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        readerToolbar.addView(readerTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        readerFavBtn = toolBtn("☆") { toggleFavoriteAtPageStart() }
        readerToolbar.addView(readerFavBtn)
        readerToolbar.addView(toolBtn("تنقّل") { showNavDialog() })
        root.addView(readerToolbar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.TOP })

        readerBottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setBackgroundColor(Color.parseColor(if (nightMode) "#E6142A1E" else "#E60B6B44"))
        }
        val prevBtn = Button(this).apply {
            text = "السابق"
            textSize = 16f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { if (currentPage > 1) pager.setCurrentItem(currentPage - 2, true) }
        }
        readerInfo = TextView(this).apply {
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        }
        val nextBtn = Button(this).apply {
            text = "التالي"
            textSize = 16f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { if (currentPage < MushafMap.PAGE_COUNT) pager.setCurrentItem(currentPage, true) }
        }
        readerBottom.addView(prevBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        readerBottom.addView(readerInfo, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f))
        readerBottom.addView(nextBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(readerBottom, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.BOTTOM })

        setContentView(root)
        currentPage = page.coerceIn(1, MushafMap.PAGE_COUNT)
        pager.setCurrentItem(currentPage - 1, false)
        chromeVisible = true
        updateReaderChrome()
        savePositionForPage(currentPage)
        scheduleHide()
    }

    private fun updateReaderChrome() {
        if (!::readerTitle.isInitialized) return
        val (fs, fa) = MushafMap.pageStart(currentPage)
        val lastIdx = MushafMap.pageLastGlobalIndex(currentPage)
        val (ls, _) = MushafMap.surahAyahOf(lastIdx)
        readerTitle.text = if (ls == fs) surahName(fs) else "${surahName(fs)} — ${surahName(ls)}"
        val juz = MushafMap.juzOf(fs, fa)
        readerInfo.text = "صفحة $currentPage / ${MushafMap.PAGE_COUNT} · الجزء $juz"
        val key = "$fs:$fa"
        readerFavBtn.text = if (bookmarks().contains(key)) "⭐" else "☆"
    }

    private fun scheduleHide() {
        if (!prefs.getBoolean("auto_hide", true)) return
        hideRunnable?.let { readerToolbar.removeCallbacks(it) }
        val r = Runnable { if (chromeVisible) toggleChrome() }
        hideRunnable = r
        readerToolbar.postDelayed(r, 3500)
    }

    private fun toggleChrome() {
        chromeVisible = !chromeVisible
        animateChrome()
        if (chromeVisible) scheduleHide() else hideRunnable?.let { readerToolbar.removeCallbacks(it) }
    }

    private fun animateChrome() {
        val views = listOf(readerToolbar, readerBottom)
        for (v in views) {
            v.animate().cancel()
            if (chromeVisible) {
                v.visibility = View.VISIBLE
                v.animate().alpha(1f).translationY(0f).setDuration(250).start()
            } else {
                val dy = if (v == readerToolbar) -v.height.toFloat() else v.height.toFloat()
                v.animate().alpha(0f).translationY(dy).setDuration(250)
                    .withEndAction { if (!chromeVisible) v.visibility = View.GONE }.start()
            }
        }
    }

    private inner class PageAdapter : RecyclerView.Adapter<PageAdapter.PageHolder>() {

        inner class PageHolder(view: View) : RecyclerView.ViewHolder(view)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
            // ViewPager2 requires MATCH_PARENT pages (see crash fix in v7.2 follow-up).
            val frame = FrameLayout(parent.context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                // Decorative mushaf frame: rounded page sheet with a border,
                // so the page reads like a physical page, not full-bleed text.
                val gd = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                    cornerRadius = dp(16).toFloat()
                    setColor(cardColorInt)
                    setStroke(dp(2), borderColorInt)
                }
                background = gd
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: android.graphics.Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, dp(16).toFloat())
                    }
                }
            }
            val scroll = android.widget.ScrollView(parent.context).apply {
                // Tap on empty page area toggles chrome (body click handles text area).
                setOnClickListener { toggleChrome() }
            }
            val body = TextView(parent.context).apply {
                setPadding(dp(20), dp(18), dp(20), dp(18))
                gravity = Gravity.START or Gravity.TOP
                includeFontPadding = false
                // Reliable tap target: child click fires even though the parent
                // pager/scroll handling swallows raw touch listeners.
                setOnClickListener { toggleChrome() }
            }
            scroll.addView(body, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            frame.addView(scroll, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                setMargins(dp(6), dp(6), dp(6), dp(6))
            })
            val holder = PageHolder(frame)
            holder.itemView.tag = intArrayOf(scroll.id, body.id)
            // keep direct refs via tag-less approach: store in holder views by traversal in bind
            return holder
        }

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            val page = position + 1
            val data = pageData(page)
            val frame = holder.itemView as FrameLayout
            val scroll = frame.getChildAt(0) as android.widget.ScrollView
            val body = scroll.getChildAt(0) as TextView

            val builder = SpannableStringBuilder(data.body)
            val hl = pendingHighlight
            if (hl != null) {
                val seg = data.segs.firstOrNull { it.surah == hl.first && it.ayah == hl.second }
                if (seg != null) {
                    builder.setSpan(BackgroundColorSpan(highlightColorInt), seg.start, seg.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            body.setBackgroundColor(bgColorInt)
            body.setTextColor(textColorInt)
            body.textSize = fontSize
            body.text = builder
            scroll.scrollTo(0, 0)
            if (hl != null) {
                val seg = data.segs.firstOrNull { it.surah == hl.first && it.ayah == hl.second }
                if (seg != null) {
                    body.post {
                        try {
                            val line = body.layout.getLineForOffset(seg.start)
                            scroll.scrollTo(0, body.layout.getLineTop(line) - dp(70))
                        } catch (_: Exception) {}
                    }
                }
            }
        }

        override fun getItemCount(): Int = MushafMap.PAGE_COUNT
    }

    private fun pageData(page: Int): PageData {
        pageDataCache[page]?.let { return it }
        val firstIdx = MushafMap.pageFirstGlobalIndex(page)
        val lastIdx = MushafMap.pageLastGlobalIndex(page)
        val (fs, fa) = MushafMap.surahAyahOf(firstIdx)
        val bismillah = ayahText(1, 1)
        val names = LinkedHashSet<String>()
        val sb = StringBuilder()
        val segs = mutableListOf<Seg>()
        for (idx in firstIdx..lastIdx) {
            val (s, a) = MushafMap.surahAyahOf(idx)
            names.add(surahName(s))
            if (a == 1 && s != fs) {
                sb.append("\nسورة ${surahName(s)}\n")
                if (s != 9) sb.append(bismillah).append("\n")
            }
            if (sb.isNotEmpty() && !sb.endsWith("\n")) sb.append(" ")
            val start = sb.length
            sb.append(ayahText(s, a)).append(" ﴿").append(a).append("﴾")
            segs.add(Seg(s, a, start, sb.length))
        }
        val headerNames = names.joinToString("، ")
        val data = PageData(headerNames, sb.toString(), segs)
        pageDataCache[page] = data
        return data
    }

    // ---------- navigation ----------

    private fun jumpToAyah(surah: Int, ayah: Int, backTo: () -> Unit = { showHome() }, highlight: Boolean = true) {
        if (surah !in 1..114) { Toast.makeText(this, "رقم السورة غير صحيح", Toast.LENGTH_SHORT).show(); return }
        val count = surahs.firstOrNull { it.id == surah }?.ayahCount ?: 0
        if (ayah !in 1..count) { Toast.makeText(this, "رقم الآية غير صحيح", Toast.LENGTH_SHORT).show(); return }
        pendingHighlight = if (highlight) Pair(surah, ayah) else null
        val page = MushafMap.pageOf(surah, ayah)
        if (readerActive()) {
            pager.setCurrentItem(page - 1, true)
            currentPage = page
            updateReaderChrome()
            savePositionForPage(page)
        } else {
            backStack.add(backTo)
            showReader(page)
        }
    }

    private fun jumpToPage(page: Int, backTo: () -> Unit = { showHome() }) {
        if (page !in 1..MushafMap.PAGE_COUNT) { Toast.makeText(this, "رقم الصفحة بين 1 و ${MushafMap.PAGE_COUNT}", Toast.LENGTH_SHORT).show(); return }
        pendingHighlight = null
        if (readerActive()) {
            pager.setCurrentItem(page - 1, true)
            currentPage = page
            updateReaderChrome()
            savePositionForPage(page)
        } else {
            backStack.add(backTo)
            showReader(page)
        }
    }

    private fun showNavDialog() {
        val items = arrayOf("الانتقال إلى سورة", "الانتقال إلى جزء", "الانتقال إلى صفحة", "الانتقال إلى آية", "الإعدادات")
        AlertDialog.Builder(this)
            .setTitle("تنقّل")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> { backStack.add { showReader(currentPage) }; showSurahList { showReader(currentPage) } }
                    1 -> showJuzPicker()
                    2 -> showPagePicker()
                    3 -> showAyahPicker()
                    4 -> { backStack.add { showReader(currentPage) }; showSettings() }
                }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showJuzPicker() {
        val items = (1..30).map { j ->
            val (s, a) = MushafMap.juzStart(j)
            "الجزء $j — ${surahName(s)} آية $a"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("اختر الجزء")
            .setItems(items) { dialog, which ->
                dialog.dismiss()
                val (s, a) = MushafMap.juzStart(which + 1)
                jumpToAyah(s, a, { showHome() }, highlight = false)
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showPagePicker() {
        val input = EditText(this).apply {
            hint = "رقم الصفحة (1 - ${MushafMap.PAGE_COUNT})"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("الانتقال إلى صفحة")
            .setView(input)
            .setPositiveButton("انتقل") { _, _ ->
                val p = input.text.toString().toIntOrNull()
                if (p == null) Toast.makeText(this, "أدخل رقم صفحة صحيحاً", Toast.LENGTH_SHORT).show()
                else jumpToPage(p)
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showAyahPicker() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        val sInput = EditText(this).apply { hint = "رقم السورة (1-114)"; inputType = android.text.InputType.TYPE_CLASS_NUMBER; setSingleLine(true) }
        val aInput = EditText(this).apply { hint = "رقم الآية"; inputType = android.text.InputType.TYPE_CLASS_NUMBER; setSingleLine(true) }
        layout.addView(sInput); layout.addView(aInput)
        AlertDialog.Builder(this)
            .setTitle("الانتقال إلى آية")
            .setView(layout)
            .setPositiveButton("انتقل") { _, _ ->
                val s = sInput.text.toString().toIntOrNull() ?: -1
                val a = aInput.text.toString().toIntOrNull() ?: -1
                jumpToAyah(s, a)
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    // ---------- favorites ----------

    private fun toggleFavoriteAtPageStart() {
        val (s, a) = MushafMap.pageStart(currentPage)
        val key = "$s:$a"
        val set = bookmarks()
        if (set.contains(key)) {
            set.remove(key)
            Toast.makeText(this, "أُزيلت من المفضلة", Toast.LENGTH_SHORT).show()
        } else {
            set.add(key)
            Toast.makeText(this, "حُفظ الموضع في المفضلة", Toast.LENGTH_SHORT).show()
        }
        saveBookmarks(set)
        updateReaderChrome()
    }

    private fun showFavorites() {
        val layout = baseLayout()
        layout.addView(headerTitle("المفضلة"))
        val entries = bookmarks().mapNotNull { key ->
            val p = key.split(":")
            if (p.size == 2) {
                val s = p[0].toIntOrNull(); val a = p[1].toIntOrNull()
                if (s != null && a != null) Pair(s, a) else null
            } else null
        }.sortedWith(compareBy({ it.first }, { it.second }))

        if (entries.isEmpty()) {
            layout.addView(TextView(this).apply {
                text = "لا توجد عناصر محفوظة بعد.\nافتح المصحف واضغط ☆ لحفظ موضع القراءة."
                textSize = 18f
                gravity = Gravity.CENTER
                setPadding(0, dp(32), 0, 0)
                setTextColor(Color.parseColor(textColor))
            })
        } else {
            for ((s, a) in entries) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = cardBg()
                }
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.setMargins(0, 0, 0, dp(6))
                row.layoutParams = lp
                val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                texts.addView(TextView(this).apply {
                    text = "${surahName(s)} — آية $a"
                    textSize = 19f
                    setTextColor(Color.parseColor(textColor))
                })
                texts.addView(TextView(this).apply {
                    text = "صفحة ${MushafMap.pageOf(s, a)} · الجزء ${MushafMap.juzOf(s, a)}"
                    textSize = 14f
                    setTextColor(mutedColorInt)
                })
                row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(Button(this).apply {
                    text = "حذف"
                    setOnClickListener {
                        val set = bookmarks(); set.remove("$s:$a"); saveBookmarks(set); showFavorites()
                    }
                })
                row.setOnClickListener { jumpToAyah(s, a, { showFavorites() }) }
                layout.addView(row)
            }
        }
        layout.addView(bigButton("رجوع") { onBackPressed() })
        setContentView(makeScroll(layout))
    }

    // ---------- search ----------

    private fun showSearch() {
        val layout = baseLayout()
        layout.addView(headerTitle("البحث في القرآن"))
        val input = EditText(this).apply {
            hint = "ابحث: كلمة، أو سورة، أو مرجع مثل 2:255"
            textSize = 18f
            setTextColor(Color.parseColor(textColor))
            background = roundedBg(cardColorInt, borderColorInt, 12)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        layout.addView(input)
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(bigButton("بحث") {
            doSearch(input.text.toString().trim(), results)
        })
        layout.addView(results)
        layout.addView(bigButton("رجوع") { onBackPressed() })
        setContentView(makeScroll(layout))
    }

    private fun resultRow(title: String, sub: String, onClick: () -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = cardBg()
            setOnClickListener { onClick() }
        }
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.setMargins(0, 0, 0, dp(6))
        row.layoutParams = lp
        row.addView(TextView(this).apply { text = title; textSize = 18f; setTextColor(Color.parseColor(textColor)) })
        if (sub.isNotEmpty()) row.addView(TextView(this).apply { text = sub; textSize = 15f; setTextColor(mutedColorInt) })
        return row
    }

    private fun doSearch(q0: String, container: LinearLayout) {
        container.removeAllViews()
        if (q0.isEmpty()) return
        val ref = Regex("^(\\d+)\\s*[:：]\\s*(\\d+)$").find(q0)
        if (ref != null) {
            val s = ref.groupValues[1].toInt(); val a = ref.groupValues[2].toInt()
            container.addView(resultRow("${surahName(s)} — آية $a", ayahText(s, a).take(120)) { jumpToAyah(s, a, { showSearch() }) })
            return
        }
        if (!searchIndexBuilt) {
            container.addView(TextView(this).apply {
                text = "جارٍ تجهيز فهرس البحث..."
                textSize = 16f
                gravity = Gravity.CENTER
                setPadding(0, dp(16), 0, dp(16))
                setTextColor(Color.parseColor(textColor))
            })
            Thread {
                buildSearchIndex()
                runOnUiThread { doSearch(q0, container) }
            }.start()
            return
        }
        val q = normalize(q0)
        var added = 0
        for (s in surahs) {
            if (normalize(s.name).contains(q)) {
                container.addView(resultRow("سورة ${s.name}", "${s.ayahCount} آية · ${if (MushafMap.isMakki(s.id)) "مكية" else "مدنية"}") { jumpToAyah(s.id, 1, { showSearch() }, highlight = false) })
                added++
                if (added >= 10) break
            }
        }
        var ayahHits = 0
        for (e in searchIndex) {
            if (ayahHits >= 60) break
            if (e.normText.contains(q)) {
                val sn = surahName(e.surah)
                val txt = ayahText(e.surah, e.ayah)
                container.addView(resultRow("$sn — آية ${e.ayah}", txt.take(120)) { jumpToAyah(e.surah, e.ayah, { showSearch() }) })
                ayahHits++
            }
        }
        if (added == 0 && ayahHits == 0) {
            container.addView(TextView(this).apply {
                text = "لا نتائج لبحثك"
                textSize = 17f
                gravity = Gravity.CENTER
                setPadding(0, dp(20), 0, 0)
                setTextColor(Color.parseColor(textColor))
            })
        }
    }

    // ---------- about ----------

    private fun showAbout() {
        val layout = baseLayout()
        layout.addView(headerTitle("حول التطبيق"))

        layout.addView(TextView(this).apply {
            text = "📖"
            textSize = 54f
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(4))
        })
        layout.addView(TextView(this).apply {
            text = "القرآن الكريم الكامل"
            textSize = 24f
            gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(Color.parseColor(accentColor))
            setPadding(0, 0, 0, dp(4))
        })
        val versionText = try {
            val pi = packageManager.getPackageInfo(packageName, 0)
            "الإصدار ${pi.versionName} (رمز البناء ${pi.longVersionCode})"
        } catch (e: Exception) {
            ""
        }
        layout.addView(TextView(this).apply {
            text = versionText
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(mutedColorInt)
            setPadding(0, 0, 0, dp(20))
        })

        fun infoCard(title: String, body: String) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18), dp(14), dp(18), dp(14))
                background = cardBg()
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(0, 0, 0, dp(12))
            card.layoutParams = lp
            card.addView(TextView(this).apply {
                text = title
                textSize = 18f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(Color.parseColor(accentColor))
                setPadding(0, 0, 0, dp(6))
            })
            card.addView(TextView(this).apply {
                text = body
                textSize = 16f
                setTextColor(Color.parseColor(textColor))
            })
            layout.addView(card)
        }

        infoCard("نبذة عن التطبيق",
            "تطبيق مصحف كامل بالرسم العثماني وفق طبعة المدينة المنورة (604 صفحات، 30 جزءاً)، " +
            "مع قائمة سور وأجزاء ومنتقي صفحات وآيات، وبحث فوري في النص بالرسم الإملائي، " +
            "ومفضلة لمواضع القراءة، ووضع ليلي، وتحكم بحجم الخط، وإشعار آية يومية.")
        infoCard("مصدر النص",
            "نص القرآن الكريم بالرسم العثماني: مشروع تنزيل (Tanzil) — CC BY 3.0.\n" +
            "ترقيم الصفحات والأجزاء وفق طبعة المدينة المنورة.")
        infoCard("ملاحظة",
            "تطبيق مستقل لقراءة القرآن الكريم وحفظ مواضع القراءة، ويحتفظ بإعداداتك ومواضعك على جهازك.")

        layout.addView(bigButton("رجوع") { onBackPressed() })
        setContentView(makeScroll(layout))
    }

    // ---------- settings ----------

    private fun showSettings() {
        val layout = baseLayout()
        layout.addView(headerTitle("الإعدادات"))
        layout.addView(bigButton("حجم الخط: ${fontSize.toInt()}") {
            fontSize += 2f; if (fontSize > 36f) fontSize = 16f
            prefs.edit().putFloat("font_size", fontSize).apply()
            showSettings()
        })
        layout.addView(bigButton("الوضع: ${if (nightMode) "ليلي" else "نهاري"}") {
            nightMode = !nightMode
            prefs.edit().putBoolean("night_mode", nightMode).apply()
            updateColors(); showSettings()
        })
        layout.addView(bigButton("إخفاء الشريط تلقائياً: ${if (prefs.getBoolean("auto_hide", true)) "مفعّل" else "معطّل"}") {
            val v = !prefs.getBoolean("auto_hide", true)
            prefs.edit().putBoolean("auto_hide", v).apply()
            showSettings()
        })
        layout.addView(bigButton("إشعار آية يومية: ${if (prefs.getBoolean("daily_notif", false)) "مفعّل" else "معطّل"}") {
            val enabled = !prefs.getBoolean("daily_notif", false)
            prefs.edit().putBoolean("daily_notif", enabled).apply()
            if (enabled) QuranVerseReceiver.schedule(this@MainActivity) else QuranVerseReceiver.cancel(this@MainActivity)
            showSettings()
        })
        layout.addView(bigButton("حول التطبيق") { backStack.add { showSettings() }; showAbout() })
        layout.addView(TextView(this).apply {
            text = "نص القرآن الكريم بالرسم العثماني: مشروع تنزيل (Tanzil) — CC BY 3.0\nترقيم الصفحات والأجزاء وفق طبعة المدينة المنورة (604 صفحات، 30 جزءاً)."
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(28), dp(8), dp(8))
            setTextColor(mutedColorInt)
        })
        layout.addView(bigButton("رجوع") { onBackPressed() })
        setContentView(makeScroll(layout))
    }
}

data class Surah(val id: Int, val name: String, val ayahCount: Int)
data class Ayah(val number: Int, val text: String)
