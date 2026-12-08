package com.quranalkamil.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Copy DB from assets if needed
        val dbFile = File(filesDir, "quran.db")
        if (!dbFile.exists()) {
            assets.open("quran.db").use { input ->
                dbFile.outputStream().use { output -> input.copyTo(output) }
            }
        }
        setContent {
            MaterialTheme {
                QuranScreen(dbFile)
            }
        }
    }
}

@Composable
fun QuranScreen(dbFile: File) {
    val surahs = remember { loadSurahs(dbFile) }
    var selectedSurah by remember { mutableStateOf<Surah?>(null) }
    var ayahs by remember { mutableStateOf<List<Ayah>>(emptyList()) }

    if (selectedSurah == null) {
        LazyColumn(Modifier.fillMaxSize().padding(16.dp)) {
            items(surahs) { s ->
                Card(
                    onClick = {
                        selectedSurah = s
                        ayahs = loadAyahs(dbFile, s.id)
                    },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                ) {
                    Text(
                        "${s.id}. ${s.name} (${s.ayahCount} آية)",
                        modifier = Modifier.padding(16.dp),
                        fontSize = 18.sp
                    )
                }
            }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text(selectedSurah!!.name) },
                navigationIcon = {
                    TextButton(onClick = { selectedSurah = null }) { Text("رجوع") }
                }
            )
            LazyColumn(Modifier.fillMaxSize().padding(16.dp)) {
                items(ayahs) { a ->
                    Text(
                        "${a.text} ﴿${a.number}﴾",
                        fontSize = 22.sp,
                        lineHeight = 40.sp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
        }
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
