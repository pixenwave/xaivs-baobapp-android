package com.sloppypixel.xaivsbaobapp

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

/** Renders the feed (posts + screenshots of the feed) in the background; every item is cached on disk. */
class FeedStore(ctx: Context, val stream: StreamStore) {
    private val prefs = ctx.getSharedPreferences("baobapp", Context.MODE_PRIVATE)
    private val root = File(stream.dir, "feed")
    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var generation = 0

    var settings by mutableStateOf(FeedSettings(
        cols = prefs.getInt("feedCols", 4), shots = prefs.getFloat("feedShots", 0.5f).toDouble(),
        zoom = prefs.getFloat("feedZoom", 0.2f).toDouble(), gap = prefs.getFloat("feedGap", 0.4f).toDouble(),
        divider = prefs.getFloat("feedDivider", 0.3f).toDouble())); private set
    var items by mutableStateOf<List<FeedItem>>(emptyList()); private set
    val thumbs = mutableStateMapOf<Int, Bitmap>()
    var ready by mutableIntStateOf(0); private set
    var selected by mutableStateOf<Int?>(null); private set
    var shown by mutableStateOf<Bitmap?>(null); private set
    val count get() = items.size

    init { stream.onPostsChanged = { rebuild() }; rebuild() }

    fun update(s: FeedSettings) {
        if (s == settings) return
        settings = s
        prefs.edit().putInt("feedCols", s.cols).putFloat("feedShots", s.shots.toFloat())
            .putFloat("feedZoom", s.zoom.toFloat()).putFloat("feedGap", s.gap.toFloat()).putFloat("feedDivider", s.divider.toFloat()).apply()
        rebuild()
    }

    private fun file(j: Int, it: List<FeedItem>, ps: List<Post>, s: FeedSettings): File {
        val name = when (val x = it[j]) {
            is FeedItem.Post -> "$j-p-${ps[x.i].id}"
            is FeedItem.Shot -> "$j-s${x.k}-${Math.floorMod(ps[x.post].seed, 1_000_000_007L)}-${ps[x.post].id}"
            is FeedItem.Divider -> "divider.jpg"
        }
        return File(File(root, s.key), name)
    }
    fun itemFile(j: Int): File? = if (j < items.size) file(j, items, stream.posts, settings) else null

    fun rebuild() {
        val gen = ++generation
        val s = settings; val ps = stream.posts
        val it = Feed.items(ps.map { p -> p.seed }, s)
        items = it; ready = 0; selected = null; shown = null
        if (it.isEmpty()) { thumbs.clear(); return }
        exec.execute {
            File(root, s.key).mkdirs()
            // what is already on disk shows first, newest first (the top of the feed fills at once)
            for (j in it.indices.reversed().take(120)) {
                if (generation != gen) return@execute
                val f = file(j, it, ps, s)
                if (!f.exists()) continue
                val t = StreamStore.decode(f, 400)?.let { b -> StreamStore.scaled(b, 200) } ?: continue
                main.post { if (generation == gen) thumbs[j] = t }
            }
            val mid = HashMap<Int, Bitmap>(); val small = HashMap<Int, Bitmap>()
            for (j in it.indices) {
                if (generation != gen) return@execute
                val f = file(j, it, ps, s)
                var img: Bitmap? = if (f.exists()) StreamStore.decode(f, s.size) else null
                if (img == null) {
                    img = when (val x = it[j]) {
                        is FeedItem.Divider -> Feed.gravel(s.size, 0xBA0BABL)
                        is FeedItem.Post -> StreamStore.decode(File(stream.postsDir, ps[x.i].id), 2000)?.let { b -> Feed.square(b, s.size) }
                        is FeedItem.Shot -> Feed.renderShot(x.shot, s, j) { p, px ->
                            val idx = j - 1 - p
                            if (px <= 210) small[idx] else mid[idx] ?: StreamStore.decode(file(idx, it, ps, s), min(s.size, px))
                        }
                    }
                    img?.let { b -> FileOutputStream(f).use { o -> b.compress(Bitmap.CompressFormat.JPEG, 90, o) } }
                }
                val b = img ?: continue
                mid[j] = StreamStore.scaled(b, 600); mid.remove(j - 40)
                small[j] = StreamStore.scaled(b, 200)
                val t = small[j]!!
                main.post { if (generation == gen) { thumbs[j] = t; ready = j + 1 } }
            }
        }
    }
    private fun min(a: Int, b: Int) = if (a < b) a else b

    fun select(j: Int?) {
        selected = j; shown = null
        val f = j?.let { itemFile(it) } ?: return
        val m = settings.size
        exec.execute { val b = StreamStore.decode(f, m); main.post { if (selected == j) shown = b } }
    }
    fun bitmap(j: Int): Bitmap? = itemFile(j)?.let { StreamStore.decode(it, settings.size) }
    fun sheet(): Bitmap? {
        val c = settings.cols; val n = minOf(items.size, c * (c + 2))
        val tiles = (0 until n).mapNotNull { p -> itemFile(items.size - 1 - p)?.let { StreamStore.decode(it, 500) } }
        return Feed.sheet(tiles, c, settings.line)
    }
}
