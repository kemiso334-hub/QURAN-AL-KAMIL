package com.quranalkamil.app

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.io.File

class MainActivity : AppCompatActivity() {
    private lateinit var dbFile: File
    private lateinit var prefs: SharedPreferences
    private var fontSize = 26f
    private var nightMode = false
    private var bgColor = "#F5F0E8"
    private var textColor = "#1A1A1A"
    private var accentColor = "#1B5E20"
    private val backStack = mutableListOf<() -> Unit>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("quran_prefs", Context.MODE_PRIVATE)
        fontSize = prefs.getFloat("font_size", 26f)
        nightMode = prefs.getBoolean("night_mode", false)
        updateColors()
        dbFile = File(filesDir, "quran.db")
        if (!dbFile.exists()) {
            assets.open("quran.db").use { input ->
                dbFile.outputStream().use { output -> input.copyTo(output) }
            }
        }
        if (!TafsirDownloader.isDownloaded(this)) {
            TafsirDownloader.download(this, { _, _, _ -> }, { ok, _ -> runOnUiThread { if (ok) Toast.makeText(this, "تم تنزيل مكتبة التفسير ✅", Toast.LENGTH_SHORT).show() } })
        }
        val tafsirFile = File(filesDir, "tafsir.db")
        if (!tafsirFile.exists() && true) {
            assets.open("tafsir.db").use { input ->
                tafsirFile.outputStream().use { output -> input.copyTo(output) }
            }
        }
        val lastSurah = prefs.getInt("last_surah", 0)
        if (!prefs.contains("verse_total")) {
            prefs.edit().putInt("verse_total", 6236).apply()
        }
        if (lastSurah > 0) showSurah(lastSurah) else showMainMenu()
    }

    private fun updateColors() {
        if (nightMode) { bgColor = "#0D1117"; textColor = "#E8E8E8"; accentColor = "#4CAF50" }
        else { bgColor = "#F5F0E8"; textColor = "#1A1A1A"; accentColor = "#1B5E20" }
    }

    private fun makeScroll(layout: LinearLayout): ScrollView {
        val sv = ScrollView(this)
        sv.addView(layout)
        sv.setBackgroundColor(android.graphics.Color.parseColor(bgColor))
        return sv
    }

    override fun onBackPressed() {
        if (backStack.isNotEmpty()) {
            val action = backStack.removeAt(backStack.lastIndex)
            action()
        } else {
            // Prevent exiting the app; go to main menu instead
            showMainMenu()
        }
    }

    private fun showMainMenu() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 40, 32, 32)
            setBackgroundColor(android.graphics.Color.parseColor(bgColor))
        }
        // Header
        layout.addView(TextView(this).apply {
            text = "القرآن الكريم"
            textSize = 40f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 8)
            setTextColor(android.graphics.Color.parseColor(accentColor))
        })
        layout.addView(TextView(this).apply {
            text = "QURAN AL-KAMIL"
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 40)
            setTextColor(android.graphics.Color.parseColor("#888888"))
        })
        // Horizontal button row
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btns1 = listOf(
            "📖 متابعة" to { val last = prefs.getInt("last_surah", 1); showSurah(last) },
            "📚 السور" to { showSurahList() }
        )
        btns1.forEach { (label, action) ->
            row1.addView(Button(this).apply {
                text = label; textSize = 16f; setPadding(16, 16, 16, 16)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { backStack.add { showMainMenu() }; action() }
            })
        }
        layout.addView(row1)
        layout.addView(Space(this).apply { minimumHeight = 12 })
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btns2 = listOf(
            "🔍 بحث" to { showSearch() },
            "⭐ مفضلة" to { showBookmarks() },
            "⚙️ إعدادات" to { showSettings() }
        )
        btns2.forEach { (label, action) ->
            row2.addView(Button(this).apply {
                text = label; textSize = 16f; setPadding(16, 16, 16, 16)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { backStack.add { showMainMenu() }; action() }
            })
        }
        layout.addView(row2)
        setContentView(makeScroll(layout))
    }

    private fun showSurahList() {
        val surahs = loadSurahs(dbFile)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 16, 16, 16)
            setBackgroundColor(android.graphics.Color.parseColor(bgColor))
        }
        container.addView(TextView(this).apply {
            text = "السور (114)"
            textSize = 24f
            setPadding(0, 0, 0, 12)
            setTextColor(android.graphics.Color.parseColor(accentColor))
        })
        // Horizontal grid of surah cards
        val grid = GridLayout(this).apply {
            columnCount = 3
            setPadding(0, 0, 0, 0)
        }
        surahs.forEach { s ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(12, 12, 12, 12)
                setBackgroundColor(android.graphics.Color.parseColor(if (nightMode) "#2A2A3E" else "#FFFFFF"))
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 0
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(4, 4, 4, 4)
                }
            }
            card.addView(TextView(this).apply {
                text = s.name
                textSize = 16f
                gravity = Gravity.CENTER
                setTextColor(android.graphics.Color.parseColor(accentColor))
            })
            card.addView(TextView(this).apply {
                text = "${s.id} · ${s.ayahCount} آية"
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(android.graphics.Color.parseColor("#888888"))
            })
            card.setOnClickListener {
                backStack.add { showSurahList() }
                prefs.edit().putInt("last_surah", s.id).apply()
                showSurah(s.id)
            }
            grid.addView(card)
        }
        container.addView(grid)
        val back = Button(this).apply { text = "رجوع"; setOnClickListener { showMainMenu() } }
        container.addView(back)
        val sv = ScrollView(this)
        sv.addView(container)
        sv.setBackgroundColor(android.graphics.Color.parseColor(bgColor))
        setContentView(sv)
    }

    private fun showSurah(surahId: Int) {
        val surahs = loadSurahs(dbFile)
        val surah = surahs.firstOrNull { it.id == surahId } ?: return
        val ayahs = loadAyahs(dbFile, surahId)

        val sv = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            setBackgroundColor(android.graphics.Color.parseColor(bgColor))
        }

        layout.addView(TextView(this).apply {
            text = surah.name
            textSize = 32f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 8)
            setTextColor(android.graphics.Color.parseColor(accentColor))
        })
        layout.addView(TextView(this).apply {
            text = "سورة ${surah.id} · ${surah.ayahCount} آية"
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 16)
            setTextColor(android.graphics.Color.parseColor("#888888"))
        })

        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        nav.addView(Button(this).apply { text = "◀ سورة"; setOnClickListener { val p = surahId - 1; if (p >= 1) { prefs.edit().putInt("last_surah", p).apply(); showSurah(p) } } })
        nav.addView(Button(this).apply { text = "◀ آية"; setOnClickListener {
            val cur = prefs.getInt("last_ayah_$surahId", 1)
            val prev = (cur - 1).coerceAtLeast(1)
            prefs.edit().putInt("last_ayah_$surahId", prev).apply()
            Toast.makeText(this@MainActivity, "آية $prev", Toast.LENGTH_SHORT).show()
        } })
        nav.addView(Button(this).apply { text = "آية ▶"; setOnClickListener {
            val ayahs = loadAyahs(dbFile, surahId)
            val cur = prefs.getInt("last_ayah_$surahId", 1)
            val next = (cur + 1).coerceAtMost(ayahs.size)
            prefs.edit().putInt("last_ayah_$surahId", next).apply()
            Toast.makeText(this@MainActivity, "آية $next", Toast.LENGTH_SHORT).show()
        } })
        nav.addView(Button(this).apply { text = "سورة ▶"; setOnClickListener { val n = surahId + 1; if (n <= 114) { prefs.edit().putInt("last_surah", n).apply(); showSurah(n) } } })
        layout.addView(nav)
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        controls.addView(Button(this).apply { text = "◀ السابق"; setOnClickListener { val prev = surahId - 1; if (prev >= 1) { prefs.edit().putInt("last_surah", prev).apply(); showSurah(prev) } } })
        controls.addView(Button(this).apply { text = "التالي ▶"; setOnClickListener { val next = surahId + 1; if (next <= 114) { prefs.edit().putInt("last_surah", next).apply(); showSurah(next) } } })
        controls.addView(Button(this).apply { text = "أكبر"; setOnClickListener { fontSize += 2f; prefs.edit().putFloat("font_size", fontSize).apply(); showSurah(surahId) } })
        controls.addView(Button(this).apply { text = "أصغر"; setOnClickListener { fontSize = maxOf(14f, fontSize - 2f); prefs.edit().putFloat("font_size", fontSize).apply(); showSurah(surahId) } })
        controls.addView(Button(this).apply { text = if (nightMode) "☀️" else "🌙"; setOnClickListener { nightMode = !nightMode; prefs.edit().putBoolean("night_mode", nightMode).apply(); updateColors(); showSurah(surahId) } })
        controls.addView(Button(this).apply { text = "تفسير"; setOnClickListener { backStack.add { showSurah(surahId) }; showTafsir(surahId, 1) } })
        layout.addView(controls)

        ayahs.forEach { a ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(16, 12, 16, 12)
                setBackgroundColor(android.graphics.Color.parseColor(if (nightMode) "#2A2A3E" else "#FFFFFF"))
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.setMargins(0, 4, 0, 4)
                layoutParams = lp
            }
            card.addView(TextView(this).apply {
                text = "${a.text} ﴿${a.number}﴾"
                textSize = fontSize
                setPadding(0, 4, 0, 4)
                setTextColor(android.graphics.Color.parseColor(textColor))
                setOnClickListener {
                    prefs.edit().putInt("last_surah", surahId).putInt("last_ayah_$surahId", a.number).apply()
                    showTafsirDialog(surahId, a.number, surah.name)
                }
            })
            layout.addView(card)
        }
        sv.addView(layout)
        setContentView(sv)
    }

    private fun showTafsirDialog(surahId: Int, ayahNum: Int, surahName: String) {
        val tafsirFile = File(filesDir, "tafsir.db")
        if (!tafsirFile.exists()) {
            AlertDialog.Builder(this).setTitle("لا يوجد تفسير").setMessage("قاعدة بيانات التفسير غير متوفرة.").setPositiveButton("حسناً", null).show()
            return
        }
        val tafsirId = prefs.getInt("selected_tafsir", 1)
        val db = android.database.sqlite.SQLiteDatabase.openDatabase(tafsirFile.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
        val cursor = db.rawQuery("SELECT text FROM tafsir_text WHERE tafsir_id=? AND surah_id=? AND ayah_number=?", arrayOf(tafsirId.toString(), surahId.toString(), ayahNum.toString()))
        val text = if (cursor.moveToFirst()) cursor.getString(0) else "لا يوجد تفسير لهذه الآية."
        cursor.close()
        val nameCursor = db.rawQuery("SELECT name, author FROM tafsirs WHERE id=?", arrayOf(tafsirId.toString()))
        val (tName, tAuthor) = if (nameCursor.moveToFirst()) nameCursor.getString(0) to nameCursor.getString(1) else "تفسير" to ""
        nameCursor.close()
        db.close()
        val ayahText = loadAyahs(dbFile, surahId).firstOrNull { it.number == ayahNum }?.text ?: ""
        AlertDialog.Builder(this)
            .setTitle("$surahName — آية $ayahNum")
            .setMessage("﴿$ayahText﴾\n\n[$tName — $tAuthor]\n\n$text")
            .setPositiveButton("تغيير التفسير") { _, _ -> showTafsirPicker(surahId, ayahNum, surahName) }
            .setNegativeButton("إغلاق", null)
            .setNeutralButton("حفظ") { _, _ ->
                val bookmarks = prefs.getStringSet("bookmarks", mutableSetOf()) ?: mutableSetOf()
                bookmarks.add("$surahId:$ayahNum")
                prefs.edit().putStringSet("bookmarks", bookmarks).apply()
                Toast.makeText(this@MainActivity, "تم الحفظ", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun showTafsirPicker(surahId: Int, ayahNum: Int, surahName: String) {
        val tafsirFile = File(filesDir, "tafsir.db")
        val db = android.database.sqlite.SQLiteDatabase.openDatabase(tafsirFile.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
        val cursor = db.rawQuery("SELECT id, name, author FROM tafsirs", null)
        val items = mutableListOf<String>()
        val ids = mutableListOf<Int>()
        while (cursor.moveToNext()) { ids.add(cursor.getInt(0)); items.add("${cursor.getString(1)} — ${cursor.getString(2)}") }
        cursor.close(); db.close()
        AlertDialog.Builder(this)
            .setTitle("اختر كتاب التفسير")
            .setItems(items.toTypedArray()) { _, which ->
                prefs.edit().putInt("selected_tafsir", ids[which]).apply()
                showTafsirDialog(surahId, ayahNum, surahName)
            }
            .show()
    }

    private fun showSearch() {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32); setBackgroundColor(android.graphics.Color.parseColor(bgColor)) }
        val input = EditText(this).apply { hint = "ابحث: كلمة، سورة، أو رقم (مثال: 2:255)" }
        layout.addView(input)
        val filterRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val filterAll = Button(this).apply { text = "الكل" }
        val filterText = Button(this).apply { text = "نص" }
        val filterSurah = Button(this).apply { text = "سورة" }
        filterRow.addView(filterAll); filterRow.addView(filterText); filterRow.addView(filterSurah)
        layout.addView(filterRow)
        val btn = Button(this).apply { text = "بحث" }
        layout.addView(btn)
        val results = TextView(this).apply { textSize = 16f; setTextColor(android.graphics.Color.parseColor(textColor)) }
        layout.addView(results)
        var filterMode = "all"
        filterAll.setOnClickListener { filterMode = "all"; Toast.makeText(this, "الكل", Toast.LENGTH_SHORT).show() }
        filterText.setOnClickListener { filterMode = "text"; Toast.makeText(this, "نص", Toast.LENGTH_SHORT).show() }
        filterSurah.setOnClickListener { filterMode = "surah"; Toast.makeText(this, "سورة", Toast.LENGTH_SHORT).show() }
        btn.setOnClickListener {
            val q = input.text.toString().trim()
            if (q.isEmpty()) return@setOnClickListener
            val surahs = loadSurahs(dbFile)
            val db = android.database.sqlite.SQLiteDatabase.openDatabase(dbFile.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
            val sb = StringBuilder()
            var count = 0
            // Check if query is "surah:ayah" format
            val colonMatch = Regex("^(\\d+):(\\d+)$").find(q)
            if (colonMatch != null) {
                val sid = colonMatch.groupValues[1].toIntOrNull()
                val an = colonMatch.groupValues[2].toIntOrNull()
                if (sid != null && an != null) {
                    val cursor = db.rawQuery("SELECT text FROM ayahs WHERE surah_id=? AND ayah_number=?", arrayOf(sid.toString(), an.toString()))
                    if (cursor.moveToFirst()) {
                        val surahName = surahs.firstOrNull { it.id == sid }?.name ?: ""
                        sb.append("$surahName — آية $an:\n${cursor.getString(0)}\n\n")
                        count = 1
                    }
                    cursor.close()
                }
            } else {
                // Surah name search
                if (filterMode == "all" || filterMode == "surah") {
                    val matchingSurahs = surahs.filter { it.name.contains(q) || it.name.replace(Regex("[ًٌٍَُِّْٰ]"), "").contains(q.replace(Regex("[ًٌٍَُِّْٰ]"), "")) }
                    matchingSurahs.forEach { s ->
                        sb.append("${s.id}. ${s.name} (${s.ayahCount} آية)\n")
                        count++
                    }
                    if (matchingSurahs.isNotEmpty() && filterMode == "surah") {
                        // skip text search
                    } else if (filterMode == "all") {
                        // continue to text search below
                    }
                }
                // Text search
                if (filterMode == "all" || filterMode == "text") {
                    val normalizedQ = q.replace(Regex("[ًٌٍَُِّْٰ]"), "")
                    val cursor = db.rawQuery("SELECT surah_id, ayah_number, text FROM ayahs", null)
                    while (cursor.moveToNext()) {
                        val sid = cursor.getInt(0); val an = cursor.getInt(1); val text = cursor.getString(2)
                        val normalizedText = text.replace(Regex("[ًٌٍَُِّْٰ]"), "")
                        if (normalizedText.contains(normalizedQ)) {
                            val surahName = surahs.firstOrNull { it.id == sid }?.name ?: ""
                            sb.append("$surahName — آية $an:\n$text\n\n")
                            count++
                            if (count >= 50) break
                        }
                    }
                    cursor.close()
                }
            }
            db.close()
            results.text = if (count == 0) "لا نتائج" else "نتائج ($count):\n\n$sb"
        }
        val back = Button(this).apply { text = "رجوع"; setOnClickListener { showMainMenu() } }
        layout.addView(back)
        setContentView(makeScroll(layout))
    }

    private fun showBookmarks() {
        val bookmarks = prefs.getStringSet("bookmarks", emptySet()) ?: emptySet()
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32); setBackgroundColor(android.graphics.Color.parseColor(bgColor)) }
        layout.addView(TextView(this).apply { text = "المفضلة (${bookmarks.size})"; textSize = 24f; setTextColor(android.graphics.Color.parseColor(textColor)) })
        if (bookmarks.isEmpty()) {
            layout.addView(TextView(this).apply { text = "لا توجد آيات محفوظة"; setTextColor(android.graphics.Color.parseColor(textColor)) })
        } else {
            bookmarks.sorted().forEach { key ->
                val parts = key.split(":")
                val sid = parts.getOrNull(0)?.toIntOrNull() ?: return@forEach
                val an = parts.getOrNull(1)?.toIntOrNull() ?: return@forEach
                val surahName = loadSurahs(dbFile).firstOrNull { it.id == sid }?.name ?: ""
                val ayahText = loadAyahs(dbFile, sid).firstOrNull { it.number == an }?.text ?: ""
                layout.addView(TextView(this).apply {
                    text = "$surahName — آية $an:\n$ayahText"; textSize = 18f; setPadding(0, 8, 0, 8); setTextColor(android.graphics.Color.parseColor(textColor))
                    setOnClickListener { showSurah(sid) }
                })
            }
        }
        val back = Button(this).apply { text = "رجوع"; setOnClickListener { showMainMenu() } }
        layout.addView(back)
        setContentView(makeScroll(layout))
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 9001 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val path = uri.toString()
            val set = prefs.getStringSet("pdf_tafsirs", mutableSetOf()) ?: mutableSetOf()
            set.add(path)
            prefs.edit().putStringSet("pdf_tafsirs", set).apply()
            Toast.makeText(this, "تمت إضافة كتاب PDF", Toast.LENGTH_SHORT).show()
        } else if (requestCode == 9003 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val ok = TafsirJsonStore.import(this, uri)
            Toast.makeText(this, if (ok) "تم استيراد كتب التفسير ✅" else "فشل الاستيراد", Toast.LENGTH_LONG).show()
        }
    }

    private fun showTafsirBooks() {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32); setBackgroundColor(android.graphics.Color.parseColor(bgColor)) }
        layout.addView(TextView(this).apply { text = "كتب التفسير"; textSize = 24f; setTextColor(android.graphics.Color.parseColor(accentColor)) })
        val available = listOf("الجلالين", "ابن كثير", "السعدي", "الطبري", "القرطبي", "ابن عاشور", "البغوي", "الشوكاني")
        layout.addView(TextView(this).apply { text = "المتوفرة (tafsir.db): الجلالين، ابن كثير، السعدي"; textSize = 16f; setTextColor(android.graphics.Color.parseColor(textColor)) })
        layout.addView(TextView(this).apply { text = "كتب أخرى (للتحميل): ${available.joinToString("، ")}"; textSize = 14f; setTextColor(android.graphics.Color.parseColor(textColor)) })
        val pdfs = prefs.getStringSet("pdf_tafsirs", emptySet()) ?: emptySet()
        if (pdfs.isNotEmpty()) {
            layout.addView(TextView(this).apply { text = "PDF مضاف:"; textSize = 18f; setTextColor(android.graphics.Color.parseColor(accentColor)) })
            pdfs.forEach { p ->
                layout.addView(Button(this).apply { text = "فتح PDF"; setOnClickListener {
                    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply { setDataAndType(android.net.Uri.parse(p), "application/pdf"); addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                    startActivity(intent)
                } })
            }
        }
        layout.addView(Button(this).apply { text = "رجوع"; setOnClickListener { showSettings() } })
        setContentView(makeScroll(layout))
    }
    private fun showTafsir(surahId: Int, ayahNum: Int) {
        val surahs = loadSurahs(dbFile)
        val surah = surahs.firstOrNull { it.id == surahId } ?: return
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32); setBackgroundColor(android.graphics.Color.parseColor(bgColor)) }
        layout.addView(TextView(this).apply { text = "${surah.name} — تفسير"; textSize = 24f; setTextColor(android.graphics.Color.parseColor(accentColor)) })
        val input = EditText(this).apply { hint = "رقم الآية"; setText(ayahNum.toString()); inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        layout.addView(input)
        val btn = Button(this).apply { text = "عرض" }
        layout.addView(btn)
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(container)
        fun render(an: Int) {
            container.removeAllViews()
            if (!TafsirDownloader.isDownloaded(this@MainActivity)) {
                container.addView(TextView(this@MainActivity).apply { text = "حمّل مكتبة التفسير أولاً من الإعدادات"; setTextColor(android.graphics.Color.parseColor(textColor)) })
                return
            }
            val entries = TafsirStore.getTafsirs(this@MainActivity, surahId, an)
            if (entries.isEmpty()) {
                container.addView(TextView(this@MainActivity).apply { text = "لا تفسير متاح"; setTextColor(android.graphics.Color.parseColor(textColor)) })
                return
            }
            entries.forEach { e ->
                container.addView(TextView(this@MainActivity).apply { text = e.name; textSize = 18f; setTextColor(android.graphics.Color.parseColor(accentColor)); setPadding(0, 12, 0, 4) })
                container.addView(TextView(this@MainActivity).apply { text = e.text; textSize = 16f; setTextColor(android.graphics.Color.parseColor(textColor)) })
            }
            // word analysis
            val words = TafsirStore.getWordAnalysis(this@MainActivity, surahId, an)
            if (words.isNotEmpty()) {
                container.addView(TextView(this@MainActivity).apply { text = "تحليل كلمات"; textSize = 18f; setTextColor(android.graphics.Color.parseColor(accentColor)); setPadding(0, 12, 0, 4) })
                words.forEach { w -> container.addView(TextView(this@MainActivity).apply { text = w; textSize = 14f; setTextColor(android.graphics.Color.parseColor(textColor)) }) }
            }
            val jsonNames = TafsirJsonStore.getTafsirNames(this@MainActivity, surahId, an)
            if (jsonNames.isNotEmpty()) {
                container.addView(TextView(this@MainActivity).apply { text = "كتب التفسير (مستوردة): ${jsonNames.joinToString("، ")}"; textSize = 14f; setTextColor(android.graphics.Color.parseColor(textColor)) })
            }
            val asbab = TafsirStore.getAsbab(this@MainActivity, surahId, an)
            if (asbab != null) {
                container.addView(TextView(this@MainActivity).apply { text = "سبب النزول"; textSize = 18f; setTextColor(android.graphics.Color.parseColor(accentColor)); setPadding(0, 12, 0, 4) })
                container.addView(TextView(this@MainActivity).apply { text = asbab; textSize = 16f; setTextColor(android.graphics.Color.parseColor(textColor)) })
            }
        }
        btn.setOnClickListener { val an = input.text.toString().toIntOrNull() ?: 1; render(an) }
        render(ayahNum)
        layout.addView(Button(this).apply { text = "رجوع"; setOnClickListener { showSurah(surahId) } })
        setContentView(makeScroll(layout))
    }

    private fun showSettings() {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32); setBackgroundColor(android.graphics.Color.parseColor(bgColor)) }
        layout.addView(TextView(this).apply { text = "الإعدادات"; textSize = 24f; setTextColor(android.graphics.Color.parseColor(textColor)) })
        layout.addView(Button(this).apply { text = "حجم الخط: ${fontSize.toInt()}"; setOnClickListener { fontSize += 2f; if (fontSize > 36f) fontSize = 16f; prefs.edit().putFloat("font_size", fontSize).apply(); showSettings() } })
        layout.addView(Button(this).apply { text = "الوضع: ${if (nightMode) "ليلي" else "نهاري"}"; setOnClickListener { nightMode = !nightMode; prefs.edit().putBoolean("night_mode", nightMode).apply(); updateColors(); showSettings() } })
        layout.addView(Button(this).apply { text = "إشعار آية يومية: ${if (prefs.getBoolean("daily_notif", false)) "مفعّل" else "معطّل"}"; setOnClickListener {
            val enabled = !prefs.getBoolean("daily_notif", false)
            prefs.edit().putBoolean("daily_notif", enabled).apply()
            if (enabled) QuranVerseReceiver.schedule(this@MainActivity) else QuranVerseReceiver.cancel(this@MainActivity)
            showSettings()
        } })
        layout.addView(Button(this).apply { text = "كتب التفسير (PDF): اختيار"; setOnClickListener {
            val intent = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(android.content.Intent.CATEGORY_OPENABLE); type = "application/pdf" }
            startActivityForResult(intent, 9001)
        } })
        layout.addView(Button(this).apply { text = "قائمة كتب التفسير المتاحة"; setOnClickListener { showTafsirBooks() } })
        layout.addView(TextView(this).apply { text = "مكتبة التفسير (B1): مدمجة (224MB)"; textSize = 14f; setTextColor(android.graphics.Color.parseColor(textColor)) })
        layout.addView(Button(this).apply { text = "استيراد كتب التفسير (JSON.GZ)"; setOnClickListener {
            val intent = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(android.content.Intent.CATEGORY_OPENABLE); type = "*/*" }
            startActivityForResult(intent, 9003)
        } })
        layout.addView(Button(this).apply { text = "رجوع"; setOnClickListener { showMainMenu() } })
        setContentView(makeScroll(layout))
    }
}

data class Surah(val id: Int, val name: String, val ayahCount: Int)
data class Ayah(val number: Int, val text: String)

fun loadSurahs(dbFile: File): List<Surah> {
    val db = android.database.sqlite.SQLiteDatabase.openDatabase(dbFile.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
    val cursor = db.rawQuery("SELECT id, name, ayah_count FROM surahs ORDER BY id", null)
    val list = mutableListOf<Surah>()
    while (cursor.moveToNext()) list.add(Surah(cursor.getInt(0), cursor.getString(1), cursor.getInt(2)))
    cursor.close(); db.close(); return list
}

fun loadAyahs(dbFile: File, surahId: Int): List<Ayah> {
    val db = android.database.sqlite.SQLiteDatabase.openDatabase(dbFile.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
    val cursor = db.rawQuery("SELECT ayah_number, text FROM ayahs WHERE surah_id=? ORDER BY ayah_number", arrayOf(surahId.toString()))
    val list = mutableListOf<Ayah>()
    while (cursor.moveToNext()) list.add(Ayah(cursor.getInt(0), cursor.getString(1)))
    cursor.close(); db.close(); return list
}
