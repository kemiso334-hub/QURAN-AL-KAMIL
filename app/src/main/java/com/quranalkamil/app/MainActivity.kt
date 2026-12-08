package com.quranalkamil.app

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.io.File

class MainActivity : AppCompatActivity() {
    private lateinit var dbFile: File
    private lateinit var prefs: SharedPreferences
    private var fontSize = 24f
    private var nightMode = false
    private var bgColor = "#FFFFFF"
    private var textColor = "#1A1A1A"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("quran_prefs", Context.MODE_PRIVATE)
        fontSize = prefs.getFloat("font_size", 24f)
        nightMode = prefs.getBoolean("night_mode", false)
        updateColors()
        dbFile = File(filesDir, "quran.db")
        if (!dbFile.exists()) {
            assets.open("quran.db").use { input ->
                dbFile.outputStream().use { output -> input.copyTo(output) }
            }
        }
        val tafsirFile = File(filesDir, "tafsir.db")
        if (!tafsirFile.exists()) {
            assets.open("tafsir.db").use { input ->
                tafsirFile.outputStream().use { output -> input.copyTo(output) }
            }
        }
        val lastSurah = prefs.getInt("last_surah", 0)
        if (lastSurah > 0) showSurah(lastSurah) else showMainMenu()
    }

    private fun updateColors() {
        if (nightMode) { bgColor = "#1A1A2E"; textColor = "#E8E8E8" }
        else { bgColor = "#FFFFFF"; textColor = "#1A1A1A" }
    }

    private fun makeScroll(layout: LinearLayout): ScrollView {
        val sv = ScrollView(this)
        sv.addView(layout)
        return sv
    }

    private fun showMainMenu() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 60, 40, 40)
            setBackgroundColor(android.graphics.Color.parseColor(bgColor))
        }
        layout.addView(TextView(this).apply {
            text = "القرآن الكريم"
            textSize = 36f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 40)
            setTextColor(android.graphics.Color.parseColor("#1B5E20"))
        })
        val buttons = listOf(
            "📖 متابعة القراءة" to { val last = prefs.getInt("last_surah", 1); showSurah(last) },
            "📚 قائمة السور (114)" to { showSurahList() },
            "🔍 بحث في القرآن" to { showSearch() },
            "⭐ المفضلة" to { showBookmarks() },
            "⚙️ الإعدادات" to { showSettings() }
        )
        buttons.forEach { (label, action) ->
            layout.addView(Button(this).apply { text = label; textSize = 18f; setPadding(20, 20, 20, 20); setOnClickListener { action() } })
            layout.addView(Space(this).apply { minimumHeight = 16 })
        }
        setContentView(makeScroll(layout))
    }

    private fun showSurahList() {
        val surahs = loadSurahs(dbFile)
        val listView = ListView(this)
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, surahs.map { "${it.id}. ${it.name}  (${it.ayahCount})" })
        listView.adapter = adapter
        listView.setOnItemClickListener { _, _, pos, _ ->
            val s = surahs[pos]
            prefs.edit().putInt("last_surah", s.id).apply()
            showSurah(s.id)
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 20, 20, 20)
            setBackgroundColor(android.graphics.Color.parseColor(bgColor))
        }
        layout.addView(TextView(this).apply { text = "السور (114)"; textSize = 24f; setPadding(0, 0, 0, 16); setTextColor(android.graphics.Color.parseColor(textColor)) })
        layout.addView(listView)
        setContentView(makeScroll(layout))
    }

    private fun showSurah(surahId: Int) {
        val surahs = loadSurahs(dbFile)
        val surah = surahs.firstOrNull { it.id == surahId } ?: return
        val ayahs = loadAyahs(dbFile, surahId)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
            setBackgroundColor(android.graphics.Color.parseColor(bgColor))
        }
        layout.addView(TextView(this).apply {
            text = surah.name
            textSize = 30f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 16)
            setTextColor(android.graphics.Color.parseColor("#1B5E20"))
        })
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        controls.addView(Button(this).apply { text = "أكبر"; setOnClickListener { fontSize += 2f; prefs.edit().putFloat("font_size", fontSize).apply(); showSurah(surahId) } })
        controls.addView(Button(this).apply { text = "أصغر"; setOnClickListener { fontSize = maxOf(14f, fontSize - 2f); prefs.edit().putFloat("font_size", fontSize).apply(); showSurah(surahId) } })
        controls.addView(Button(this).apply { text = if (nightMode) "☀️" else "🌙"; setOnClickListener { nightMode = !nightMode; prefs.edit().putBoolean("night_mode", nightMode).apply(); updateColors(); showSurah(surahId) } })
        controls.addView(Button(this).apply { text = "رجوع"; setOnClickListener { showMainMenu() } })
        layout.addView(controls)
        ayahs.forEach { a ->
            layout.addView(TextView(this).apply {
                text = "${a.text} ﴿${a.number}﴾"
                textSize = fontSize
                setPadding(0, 12, 0, 12)
                setTextColor(android.graphics.Color.parseColor(textColor))
                setOnClickListener {
                    prefs.edit().putInt("last_surah", surahId).putInt("last_ayah_$surahId", a.number).apply()
                    showTafsirDialog(surahId, a.number, surah.name)
                }
            })
        }
        setContentView(makeScroll(layout))
    }

    private fun showTafsirDialog(surahId: Int, ayahNum: Int, surahName: String) {
        val tafsirFile = File(filesDir, "tafsir.db")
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
        while (cursor.moveToNext()) {
            ids.add(cursor.getInt(0))
            items.add("${cursor.getString(1)} — ${cursor.getString(2)}")
        }
        cursor.close()
        db.close()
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
        val input = EditText(this).apply { hint = "ابحث عن كلمة أو سورة..." }
        layout.addView(input)
        val btn = Button(this).apply { text = "بحث" }
        layout.addView(btn)
        val results = TextView(this).apply { textSize = 18f; setTextColor(android.graphics.Color.parseColor(textColor)) }
        layout.addView(results)
        btn.setOnClickListener {
            val q = input.text.toString().trim()
            if (q.isEmpty()) return@setOnClickListener
            val db = android.database.sqlite.SQLiteDatabase.openDatabase(dbFile.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
            val cursor = db.rawQuery("SELECT surah_id, ayah_number, text FROM ayahs WHERE text LIKE ? LIMIT 50", arrayOf("%$q%"))
            val sb = StringBuilder()
            var count = 0
            val surahs = loadSurahs(dbFile)
            while (cursor.moveToNext()) {
                val sid = cursor.getInt(0); val an = cursor.getInt(1); val text = cursor.getString(2)
                val surahName = surahs.firstOrNull { it.id == sid }?.name ?: ""
                sb.append("$surahName — آية $an:\n$text\n\n"); count++
            }
            cursor.close(); db.close()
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

    private fun showSettings() {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32); setBackgroundColor(android.graphics.Color.parseColor(bgColor)) }
        layout.addView(TextView(this).apply { text = "الإعدادات"; textSize = 24f; setTextColor(android.graphics.Color.parseColor(textColor)) })
        layout.addView(Button(this).apply { text = "حجم الخط: ${fontSize.toInt()}"; setOnClickListener { fontSize += 2f; if (fontSize > 36f) fontSize = 16f; prefs.edit().putFloat("font_size", fontSize).apply(); showSettings() } })
        layout.addView(Button(this).apply { text = "الوضع: ${if (nightMode) "ليلي" else "نهاري"}"; setOnClickListener { nightMode = !nightMode; prefs.edit().putBoolean("night_mode", nightMode).apply(); updateColors(); showSettings() } })
        layout.addView(Button(this).apply { text = "إعادة ضبط (مسح المفضلة)"; setOnClickListener { prefs.edit().remove("bookmarks").apply(); Toast.makeText(this@MainActivity, "تم", Toast.LENGTH_SHORT).show() } })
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
