package com.sloppypixel.xaivsbaobapp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/*
 * XAIV's BAOBAPP engine, a 1:1 port of the Mac version (XaivsBaobapp/Baobab.swift).
 *
 * Every post makes one new frame: a quadtree of tiles with thin black gaps. The newest image gets the first
 * (largest) tile; the other tiles are filled, oldest last, with earlier posts AND earlier frames. Earlier frames
 * contain even earlier frames, so the history nests deeper with every post: older = smaller, newer = bigger.
 * Deterministic per post seed (SplitMix64), so a slider change re-renders the whole stream the same way.
 */
data class BaobabSettings(
    val chaos: Double = 0.3,      // shape: wild, uneven splits
    val shuffle: Double = 0.3,    // order: how mixed up the history is
    val falloff: Double = 0.6,
    val gap: Double = 0.4,
    val depth: Int = 4,
    val size: Int = 1080,
) {
    val key: String get() = String.format(java.util.Locale.US, "e3-c%.2f-m%.2f-f%.2f-g%.2f-d%d-s%d", chaos, shuffle, falloff, gap, depth, size)
    val gapPixels: Float get() = if (gap <= 0) 0f else max(1f, (gap * 0.016 * size).toFloat())
}

/** SplitMix64: the same numbers as the Mac version. */
class BaobabRng(private var s: Long) {
    fun next(): Long {
        s += -0x61C8864680B583EBL
        var z = s
        z = (z xor (z ushr 30)) * -0x40A7B892E31B1A47L
        z = (z xor (z ushr 27)) * -0x6B2FB644ECCEEE15L
        return z xor (z ushr 31)
    }
    /** 0 ..< 1 */
    fun d(): Double = (next() ushr 11).toDouble() / (1L shl 53).toDouble()
}

sealed class BaobabItem {
    data class Post(val i: Int) : BaobabItem()
    data class Frame(val i: Int) : BaobabItem()
}

/** x, y, w, h in 0…1 with a top-left origin. */
data class BaobabTile(val x: Double, val y: Double, val w: Double, val h: Double, val item: BaobabItem, val depth: Int)

object Baobab {
    const val FRAME_WINDOW = 6
    const val POST_WINDOW = 40

    private class Cell(val x: Double, val y: Double, val w: Double, val h: Double, val depth: Int, val order: Int)

    fun layout(n: Int, seed: Long, s: BaobabSettings): List<BaobabTile> {
        if (n == 0) return listOf(BaobabTile(0.0, 0.0, 1.0, 1.0, BaobabItem.Post(0), 0))
        val r = BaobabRng(seed)
        val chaos = s.chaos.coerceIn(0.0, 1.0)
        val fall = s.falloff.coerceIn(0.0, 1.0)
        val mix = s.shuffle.coerceIn(0.0, 1.0)

        val queue = mutableListOf<BaobabItem>(BaobabItem.Post(n))
        var i = n - 1
        while (i >= 0 && queue.size < 2 * FRAME_WINDOW + 2) {
            if (n - 1 - i < FRAME_WINDOW) queue.add(BaobabItem.Frame(i))
            queue.add(BaobabItem.Post(i))
            i--
        }
        if (queue.size > 2) for (j in 1 until queue.size - 1) if (r.d() < mix * 0.45) { val t = queue[j]; queue[j] = queue[j + 1]; queue[j + 1] = t }

        fun extra(): BaobabItem {
            val bias = 1.0 + (1.0 - mix) * 2.5
            if (r.d() < 0.45) {
                val k = min(n - 1, min(FRAME_WINDOW - 1, (r.d().pow(bias) * min(n, FRAME_WINDOW)).toInt()))
                return BaobabItem.Frame(n - 1 - k)
            }
            val k = min(n, (r.d().pow(bias) * min(n + 1, POST_WINDOW)).toInt())
            return BaobabItem.Post(n - k)
        }

        var order = 0
        val minSide = 0.018
        fun split(c: Cell): List<Cell> {
            val w = c.w; val h = c.h
            val jit = chaos * chaos * 0.6
            val jx = 0.5 + (r.d() - 0.5) * jit; val jy = 0.5 + (r.d() - 0.5) * jit
            val parts: MutableList<DoubleArray> = if (r.d() < chaos * chaos * 0.6) {
                if (w >= h) mutableListOf(doubleArrayOf(c.x, c.y, w * jx, h), doubleArrayOf(c.x + w * jx, c.y, w * (1 - jx), h))
                else mutableListOf(doubleArrayOf(c.x, c.y, w, h * jy), doubleArrayOf(c.x, c.y + h * jy, w, h * (1 - jy)))
            } else {
                val a = w * jx; val b = h * jy
                mutableListOf(doubleArrayOf(c.x, c.y, a, b), doubleArrayOf(c.x + a, c.y, w - a, b),
                    doubleArrayOf(c.x, c.y + b, a, h - b), doubleArrayOf(c.x + a, c.y + b, w - a, h - b))
            }
            for (j in parts.size - 1 downTo 1) if (r.d() < mix) {
                val o = (r.d() * (j + 1)).toInt(); val t = parts[j]; parts[j] = parts[o]; parts[o] = t
            }
            return parts.map { p -> order += 1; Cell(p[0], p[1], p[2], p[3], c.depth + 1, order) }
        }

        val cells = split(Cell(0.0, 0.0, 1.0, 1.0, 0, 0)).toMutableList()
        val tiles = mutableListOf<BaobabTile>()
        var k = 0
        while (cells.isNotEmpty()) {
            var best = 0
            for (j in 1 until cells.size) {
                val a = cells[j].w * cells[j].h; val b = cells[best].w * cells[best].h
                if (a > b + 1e-9 || (abs(a - b) <= 1e-9 && cells[j].order < cells[best].order)) best = j
            }
            val c = cells.removeAt(best)
            val small = min(c.w, c.h) / 2 < minSide
            if (c.depth < max(1, s.depth) && !small) {
                var p = if (k == 0) chaos * 0.12 else fall * min(1.0, 0.12 + 0.2 * k) * 0.82.pow((c.depth - 1).toDouble())
                p += (r.d() - 0.5) * chaos * 0.5
                if (r.d() < p) { cells.addAll(split(c)); continue }
            }
            val item = if (k < queue.size) queue[k] else extra()
            tiles.add(BaobabTile(c.x, c.y, c.w, c.h, item, c.depth))
            k++
        }
        return tiles
    }

    fun render(tiles: List<BaobabTile>, s: BaobabSettings, image: (BaobabItem) -> Bitmap?): Bitmap {
        val side = s.size
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)
        cv.drawColor(Color.BLACK)
        val g = s.gapPixels; val S = side.toFloat()
        for (t in tiles) {
            val rr = RectF((t.x * S).toFloat() + g / 2, (t.y * S).toFloat() + g / 2,
                ((t.x + t.w) * S).toFloat() - g / 2, ((t.y + t.h) * S).toFloat() - g / 2)
            if (rr.width() < 2 || rr.height() < 2) continue
            val img = image(t.item) ?: continue
            drawFill(cv, img, Rect(rr.left.toInt(), rr.top.toInt(), rr.right.toInt(), rr.bottom.toInt()))
        }
        return out
    }

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    /** Aspect-fill (cover) `img` into `r`. */
    fun drawFill(cv: Canvas, img: Bitmap, r: Rect) {
        val iw = img.width.toFloat(); val ih = img.height.toFloat()
        val k = max(r.width() / iw, r.height() / ih)
        val sw = r.width() / k; val sh = r.height() / k
        val sx = (iw - sw) / 2; val sy = (ih - sh) / 2
        cv.drawBitmap(img, Rect(sx.toInt(), sy.toInt(), (sx + sw).toInt(), (sy + sh).toInt()), r, paint)
    }

    /** Contact sheet: newest frame top-left. */
    fun sheet(frames: List<Bitmap>, cols: Int = 4, cell: Int = 360, gap: Int = 6): Bitmap? {
        if (frames.isEmpty()) return null
        val c = min(cols, frames.size); val rows = (frames.size + c - 1) / c
        val out = Bitmap.createBitmap(c * cell + (c + 1) * gap, rows * cell + (rows + 1) * gap, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out); cv.drawColor(Color.BLACK)
        frames.forEachIndexed { i, f ->
            val x = gap + (i % c) * (cell + gap); val y = gap + (i / c) * (cell + gap)
            drawFill(cv, f, Rect(x, y, x + cell, y + cell))
        }
        return out
    }
}
