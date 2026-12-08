package com.quranalkamil.app

import android.content.Context
import java.io.File

object TafsirJsonStore {
    fun file(context: Context): File = File(context.filesDir, "tafsir.json")
    fun isAvailable(context: Context): Boolean = file(context).exists()

    fun import(context: Context, uri: android.net.Uri): Boolean {
        return try {
            val tmp = File(context.filesDir, "tafsir_import.json")
            context.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { output -> input.copyTo(output) } } ?: return false
            // validate JSON structure
            val text = tmp.readText(Charsets.UTF_8)
            val json = org.json.JSONObject(text)
            if (!json.has("data")) return false
            val arr = json.getJSONArray("data")
            if (arr.length() == 0) return false
            tmp.copyTo(file(context), overwrite = true)
            tmp.delete()
            true
        } catch (e: Exception) {
            false
        }
    }

    fun getTafsirNames(context: Context, surah: Int, ayah: Int): List<String> {
        val f = file(context)
        if (!f.exists()) return emptyList()
        return try {
            val names = mutableSetOf<String>()
            val text = f.readText(Charsets.UTF_8)
            val json = org.json.JSONObject(text)
            val arr = json.getJSONArray("data")
            for (i in 0 until arr.length()) {
                val e = arr.getJSONObject(i)
                if (e.getInt("surah") == surah && e.getInt("ayah") == ayah) {
                    val t = e.getJSONArray("tafsir")
                    for (j in 0 until t.length()) names.add(t.getJSONObject(j).getString("name"))
                    break
                }
            }
            names.toList()
        } catch (e: Exception) {
            emptyList()
        }
    }
}
