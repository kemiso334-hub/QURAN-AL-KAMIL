package com.quranalkamil.app

import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.io.File

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dbFile = File(filesDir, "quran.db")
        if (!dbFile.exists()) {
            assets.open("quran.db").use { input ->
                dbFile.outputStream().use { output -> input.copyTo(output) }
            }
        }
        val listView = ListView(this)
        val surahs = loadSurahs(dbFile)
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, surahs.map { "${it.id}. ${it.name}" })
        listView.adapter = adapter
        listView.setOnItemClickListener { _, _, pos, _ ->
            val s = surahs[pos]
            val ayahs = loadAyahs(dbFile, s.id)
            val sb = StringBuilder()
            ayahs.forEach { sb.append("${it.text} ﴿${it.number}﴾\n\n") }
            val tv = TextView(this)
            tv.text = "${s.name}\n\n$sb"
            tv.textSize = 20f
            tv.setPadding(32, 32, 32, 32)
            setContentView(tv)
        }
        setContentView(listView)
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
