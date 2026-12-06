package com.sloppypixel.xaivsbaobapp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import kotlin.random.Random

data class Post(val id: String, val seed: Long, val added: Long)

/** The stream on disk (filesDir/stream) + background rendering of every frame. */
class StreamStore(ctx: Context) {
    val dir = File(ctx.filesDir, "stream")
    val postsDir = File(dir, "posts")
    /** Called after every change to the posts (the feed rebuilds). */
    var onPostsChanged: (() -> Unit)? = null
    private val framesRoot = File(dir, "frames")
    private val prefs = ctx.getSharedPreferences("baobapp", Context.MODE_PRIVATE)
    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var generation = 0
    private val postCache = LinkedHashMap<String, Bitmap>(64, 0.75f, true)

    var posts by mutableStateOf<List<Post>>(emptyList()); private set
    val thumbs = mutableStateMapOf<Int, Bitmap>()
    var ready by mutableIntStateOf(0); private set
    var selected by mutableStateOf<Int?>(null); private set
    var shown by mutableStateOf<Bitmap?>(null); private set
    var settings by mutableStateOf(loadSettings()); private set

    val count get() = posts.size
    val shownIndex: Int? get() = if (posts.isEmpty()) null else (selected ?: (posts.size - 1))

    init {
        postsDir.mkdirs()
        val f = File(dir, "stream.json")
        if (f.exists()) runCatching {
            val a = JSONObject(f.readText()).getJSONArray("posts")
            posts = (0 until a.length()).map { a.getJSONObject(it) }
                .map { Post(it.getString("id"), it.getLong("seed"), it.optLong("added")) }
                .filter { File(postsDir, it.id).exists() }
        }
        rebuild()
    }

    private fun loadSettings() = BaobabSettings(
        chaos = prefs.getFloat("chaos", 0.3f).toDouble(), shuffle = prefs.getFloat("shuffle", 0.3f).toDouble(), falloff = prefs.getFloat("falloff", 0.6f).toDouble(),
        gap = prefs.getFloat("gap", 0.4f).toDouble(), depth = prefs.getInt("depth", 4))

    fun update(s: BaobabSettings) {
        if (s == settings) return
        settings = s
        prefs.edit().putFloat("chaos", s.chaos.toFloat()).putFloat("shuffle", s.shuffle.toFloat()).putFloat("falloff", s.falloff.toFloat())
            .putFloat("gap", s.gap.toFloat()).putInt("depth", s.depth).apply()
        rebuild()
    }

    private fun save() {
        val a = JSONArray()
        posts.forEach { a.put(JSONObject().put("id", it.id).put("seed", it.seed).put("added", it.added)) }
        File(dir, "stream.json").writeText(JSONObject().put("posts", a).toString(2))
        onPostsChanged?.invoke()
    }

    fun post(img: Bitmap) {
        val small = scaled(img, 1600)
        val id = "${System.currentTimeMillis()}-${Random.nextInt(0, Int.MAX_VALUE)}.jpg"
        FileOutputStream(File(postsDir, id)).use { small.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        posts = posts + Post(id, Random.nextLong(), System.currentTimeMillis())
        selected = null
        save(); rebuild()
    }
    fun undoLast() {
        val p = posts.lastOrNull() ?: return
        File(postsDir, p.id).delete()
        posts = posts.dropLast(1); selected = null
        save(); rebuild()
    }
    fun reshuffle() { posts = posts.map { it.copy(seed = Random.nextLong()) }; save(); rebuild() }
    fun clear() {
        generation++
        exec.execute { postCache.clear() }
        postsDir.deleteRecursively(); framesRoot.deleteRecursively(); postsDir.mkdirs()
        posts = emptyList(); selected = null
        save(); rebuild()
    }

    private fun frameFile(k: Int, s: BaobabSettings, ps: List<Post>) =
        File(File(framesRoot, s.key), "$k-${Math.floorMod(ps[k].seed, 1_000_000_007L)}-${ps[k].id}")
    fun frameFile(k: Int): File? = if (k < posts.size) frameFile(k, settings, posts) else null

    private fun postImage(id: String): Bitmap? {
        postCache[id]?.let { return it }
        val b = decode(File(postsDir, id), 1000) ?: return null
        postCache[id] = b
        if (postCache.size > 50) postCache.remove(postCache.keys.first())
        return b
    }

    fun rebuild() {
        val gen = ++generation
        val s = settings; val ps = posts
        ready = 0
        if (ps.isEmpty()) { thumbs.clear(); shown = null; return }
        exec.execute {
            File(framesRoot, s.key).mkdirs()
            val mem = HashMap<Int, Bitmap>()
            for (k in ps.indices) {
                if (generation != gen) return@execute
                val f = frameFile(k, s, ps)
                var frame: Bitmap? = if (f.exists()) decode(f, s.size) else null
                if (frame == null) {
                    val tiles = Baobab.layout(k, ps[k].seed, s)
                    frame = Baobab.render(tiles, s) { item ->
                        when (item) {
                            is BaobabItem.Post -> if (item.i < ps.size) postImage(ps[item.i].id) else null
                            is BaobabItem.Frame -> mem[item.i] ?: decode(frameFile(item.i, s, ps), s.size)
                        }
                    }
                    FileOutputStream(f).use { frame.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                }
                mem[k] = frame
                mem.remove(k - Baobab.FRAME_WINDOW - 1)
                val t = scaled(frame, 200)
                val last = k == ps.size - 1
                main.post {
                    if (generation == gen) {
                        thumbs[k] = t; ready = k + 1
                        if (last) show()
                    }
                }
            }
        }
    }

    fun show() {
        val k = shownIndex ?: run { shown = null; return }
        val f = frameFile(k) ?: return
        val s = settings
        exec.execute {
            val b = decode(f, s.size)
            main.post { if (shownIndex == k) shown = b }
        }
    }
    fun select(k: Int?) { selected = if (k == posts.size - 1) null else k; show() }
    fun frameBitmap(k: Int): Bitmap? = frameFile(k)?.let { decode(it, settings.size) }
    fun newest(n: Int): List<Bitmap> =
        if (posts.isEmpty()) emptyList() else (maxOf(0, posts.size - n) until posts.size).reversed().mapNotNull { frameFile(it)?.let { f -> decode(f, 360) } }

    companion object {
        fun decode(f: File, max: Int): Bitmap? {
            if (!f.exists()) return null
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            var sample = 1
            while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= max) sample *= 2
            return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
        }
        fun scaled(b: Bitmap, m: Int): Bitmap {
            val k = minOf(1f, m.toFloat() / maxOf(b.width, b.height))
            if (k >= 1f) return b
            return Bitmap.createScaledBitmap(b, maxOf(1, (b.width * k).toInt()), maxOf(1, (b.height * k).toInt()), true)
        }
    }
}
