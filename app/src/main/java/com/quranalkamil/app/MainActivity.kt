package com.quranalkamil.app

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import java.io.File

class MainActivity : AppCompatActivity() {
    private lateinit var dbFile: File
    private lateinit var prefs: SharedPreferences
    private var fontSize = 22f
    private var nightMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("quran_prefs", Context.MODE_PRIVATE)
        fontSize = prefs.getFloat("font_size", 22f)
        nightMode = prefs.getBoolean("night_mode", false)

        dbFile = File(filesDir, "quran.db")
        if (!dbFile.exists()) {
            assets.open("quran.db").use { input ->
                dbFile.outputStream().use { output -> input.copyTo(output) }
            }
        }

        // Check if we have a saved position
        val lastSurah = prefs.getInt("last_surah", 0)
        if (lastSurah > 0) {
            showSurah(lastSurah)
        } else {
            showSurahList()
        }
    }

    private fun showSurahList() {
        val listView = ListView(this)
        val surahs = loadSurahs(dbFile)
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, surahs.map { "${it.id}. ${it.name}  (${it.ayahCount})" })
        listView.adapter = adapter
        listView.setOnItemClickListener { _, _, pos, _ ->
            val s = surahs[pos]
            prefs.edit().putInt("last_surah", s.id).apply()
            showSurah(s.id)
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@MainActivity).apply {
                text = "القرآن الكريم — اختر سورة"
                textSize = 24f
                setPadding(32, 32, 32, 16)
            })
            addView(listView)
        }
        setContentView(layout)
    }

    private fun showSurah(surahId: Int) {
        val surahs = loadSurahs(dbFile)
        val surah = surahs.firstOrNull { it.id == surahId } ?: return
        val ayahs = loadAyahs(dbFile, surahId)
        val lastAyah = prefs.getInt("last_ayah_$surahId", 1)

        val scrollView = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
            if (nightMode) setBackgroundColor(android.graphics.Color.parseColor("#1A1A2E"))
        }

        // Title
        layout.addView(TextView(this).apply {
            text = surah.name
            textSize = 28f
            setPadding(0, 0, 0, 16)
            if (nightMode) setTextColor(android.graphics.Color.WHITE)
        })

        // Controls
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, 16)
        }
        controls.addView(Button(this).apply {
            text = "أكبر"
            setOnClickListener {
                fontSize += 2f
                prefs.edit().putFloat("font_size", fontSize).apply()
                showSurah(surahId)
            }
        })
        controls.addView(Button(this).apply {
            text = "أصغر"
            setOnClickListener {
                fontSize -= 2f
                if (fontSize < 14f) fontSize = 14f
                prefs.edit().putFloat("font_size", fontSize).apply()
                showSurah(surahId)
            }
        })
        controls.addView(Button(this).apply {
            text = if (nightMode) "نهاري" else "ليلي"
            setOnClickListener {
                nightMode = !nightMode
                prefs.edit().putBoolean("night_mode", nightMode).apply()
                showSurah(surahId)
            }
        })
        controls.addView(Button(this).apply {
            text = "رجوع"
            setOnClickListener { showSurahList() }
        })
        layout.addView(controls)

        // Ayahs
        ayahs.forEach { a ->
            layout.addView(TextView(this).apply {
                text = "${a.text} ﴿${a.number}﴾"
                textSize = fontSize
                setPadding(0, 8, 0, 8)
                if (nightMode) setTextColor(android.graphics.Color.parseColor("#E0E0E0"))
                setOnClickListener {
                    prefs.edit().putInt("last_ayah_$surahId", a.number).apply()
                    prefs.edit().putInt("last_surah", surahId).apply()
                }
            })
        }

        scrollView.addView(layout)
        setContentView(scrollView)
    }
}

data class Surah(val id: Int, val name: String, val ayahCount: Int)
data class Ayah(val number: Int, val text: String)

fun loadSurahs(dbFile: File): List<Surah> {
    val db = android.database.sqlite.SQLiteDatabase.openDatabase(dbFile.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
    val cursor = db.rawQuery("SELECT id, name, ayah_count FROM surahs ORDER BY id", null)
    val list = mutableListOf<Surah>()
    while (cursor.moveToNext()) {
        list.add(Surah(cursor.getInt(0), cursor.getString(1), cursor.getInt(2)))
    }
    cursor.close()
    db.close()
    return list
}

fun loadAyahs(dbFile: File, surahId: Int): List<Ayah> {
    val db = android.database.sqlite.SQLiteDatabase.openDatabase(dbFile.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY)
    val cursor = db.rawQuery("SELECT ayah_number, text FROM ayahs WHERE surah_id=? ORDER BY ayah_number", arrayOf(surahId.toString()))
    val list = mutableListOf<Ayah>()
    while (cursor.moveToNext()) {
        list.add(Ayah(cursor.getInt(0), cursor.getString(1)))
    }
    cursor.close()
    db.close()
    return list
}
