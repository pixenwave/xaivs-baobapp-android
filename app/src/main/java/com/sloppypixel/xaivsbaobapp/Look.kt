package com.sloppypixel.xaivsbaobapp

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.random.Random

/** Interface looks, chosen with the interface icon next to the globe; "Roulette" picks one at every start. */
data class Look(val id: String, val name: String, val accent: Color, val panel: Color, val dim: Color)

object Looks {
    val all = listOf(
        Look("baobab", "Baobab", Color(0xFFFAC740), Color(0xFF171717), Color(0xFF8C8C8C)),
        Look("gravel", "Gravel", Color(0xFFCFC4B2), Color(0xFF1B1916), Color(0xFF8A8378)),
        Look("night", "Night radio", Color(0xFF6FB6FF), Color(0xFF121A24), Color(0xFF7D8A99)),
        Look("rose", "Rose", Color(0xFFF59AB4), Color(0xFF1E1519), Color(0xFF97808A)),
        Look("moss", "Moss", Color(0xFF8FD6A8), Color(0xFF131C16), Color(0xFF7E9185)),
        Look("mono", "Mono", Color(0xFFEDEDED), Color(0xFF161616), Color(0xFF8C8C8C)),
    )
    const val ROULETTE = "roulette"
    var current by mutableStateOf(all[0])
    var choice by mutableStateOf("baobab")   // a look id, or ROULETTE

    fun load(ctx: Context) {
        choice = ctx.getSharedPreferences("baobapp", Context.MODE_PRIVATE).getString("look", "baobab") ?: "baobab"
        current = if (choice == ROULETTE) all[Random.nextInt(all.size)] else all.firstOrNull { it.id == choice } ?: all[0]
    }
    fun pick(ctx: Context, id: String) {
        ctx.getSharedPreferences("baobapp", Context.MODE_PRIVATE).edit().putString("look", id).apply()
        choice = id
        current = if (id == ROULETTE) all.filter { it != current }.random() else all.first { it.id == id }
    }
}

/** Update check: the newest release on GitHub (public repo), compared with this version. */
object Updates {
    const val REPO = "pixenwave/xaivs-baobapp-android"
    const val PAGE = "https://github.com/$REPO/releases/latest"
    var latest by mutableStateOf<String?>(null)     // e.g. "1.0"
    var checked by mutableStateOf(false)

    fun newer(a: String, b: String): Boolean {      // a newer than b?
        val x = a.trimStart('v').split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.trimStart('v').split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) { val p = x.getOrElse(i) { 0 }; val q = y.getOrElse(i) { 0 }; if (p != q) return p > q }
        return false
    }
    fun available(current: String): String? = latest?.takeIf { newer(it, current) }

    /** Runs on a background thread; never throws. */
    fun check() {
        Thread {
            runCatching {
                val c = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000
                c.setRequestProperty("Accept", "application/vnd.github+json")
                c.setRequestProperty("User-Agent", "XAIVs-BAOBAPP")
                if (c.responseCode == 200) latest = JSONObject(c.inputStream.bufferedReader().readText()).optString("tag_name").trimStart('v').ifEmpty { null }
            }
            checked = true
        }.start()
    }
}
