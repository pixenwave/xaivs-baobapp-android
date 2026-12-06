package com.sloppypixel.xaivsbaobapp

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/** Version notes, newest first. Text lives in the res/values strings.xml files so every language has them. */
object VersionInfo {
    data class Note(val version: String, val date: String, val added: Int)
    val notes = listOf(
        Note("1.0", "6 Dec 2026", R.array.notes_1_0),
        Note("0.9", "6 Dec 2026", R.array.notes_0_9),
        Note("0.8", "6 Dec 2026", R.array.notes_0_8),
        Note("0.7", "6 Dec 2026", R.array.notes_0_7),
        Note("0.6", "6 Dec 2026", R.array.notes_0_6),
        Note("0.5", "6 Dec 2026", R.array.notes_0_5),
        Note("0.4", "6 Dec 2026", R.array.notes_0_4),
        Note("0.3", "6 Dec 2026", R.array.notes_0_3),
        Note("0.2", "6 Dec 2026", R.array.notes_0_2),
        Note("0.1", "6 Dec 2026", R.array.notes_0_1),
    )
    fun current(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: notes.first().version
}

/** In-app language: "" = phone language, else en / fr / nl. */
object Lang {
    val choices = listOf("" to null, "en" to "English", "fr" to "Français", "nl" to "Nederlands")
    fun get(ctx: Context): String = ctx.getSharedPreferences("baobapp", Context.MODE_PRIVATE).getString("lang", "") ?: ""
    fun set(ctx: Context, l: String) { ctx.getSharedPreferences("baobapp", Context.MODE_PRIVATE).edit().putString("lang", l).apply() }
    fun wrap(base: Context): Context {
        val l = get(base)
        if (l.isEmpty()) return base
        val c = Configuration(base.resources.configuration)
        c.setLocale(Locale.forLanguageTag(l))
        return base.createConfigurationContext(c)
    }
}
