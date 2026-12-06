package com.sloppypixel.xaivsbaobapp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * Feed mode, a port of the Mac version (XaivsBaobapp/Feed.swift): Xav's actual method, read from his sheets.
 * The artwork is the feed itself: a grid of square posts, 3 or 4 wide, newest top-left. After every image the
 * app screenshots a block of its own feed (usually the newest 2×2, black lines included) and posts it back in,
 * so the next screenshot contains the previous one, one level deeper. Now and then it zooms the whole feed out
 * (the dense mosaics). Cut-outs are Mac only for now (they need Apple's Vision).
 */
data class FeedSettings(
    val cols: Int = 4,
    val shots: Double = 0.5,
    val zoom: Double = 0.2,
    val gap: Double = 0.4,
    val size: Int = 1080,
    val divider: Double = 0.1,
) {
    val key: String get() = String.format(java.util.Locale.US, "f2-c%d-s%.2f-z%.2f-g%.2f-d%.2f-%d", cols, shots, zoom, gap, divider, size)
    val line: Double get() = gap * 0.014
}

data class FeedShot(val viewCols: Int, val block: Int, val col0: Int, val row0: Int)

sealed class FeedItem {
    data class Post(val i: Int) : FeedItem()
    data class Shot(val post: Int, val k: Int, val shot: FeedShot) : FeedItem()
    /** A full row of the same dark texture between cycles (seen in Xav's feed video). */
    data class Divider(val post: Int, val k: Int) : FeedItem()
}

object Feed {
    fun items(seeds: List<Long>, s: FeedSettings): List<FeedItem> {
        val out = mutableListOf<FeedItem>()
        seeds.forEachIndexed { i, seed ->
            val r = BaobabRng(seed xor 0x5EEDF00DL)
            if (i > 0 && r.d() < s.divider) for (k in 0 until s.cols) out.add(FeedItem.Divider(i, k))
            out.add(FeedItem.Post(i))
            if (out.size < 3) return@forEachIndexed
            val n = (s.shots * 4 * (0.4 + 1.2 * r.d())).roundToInt()
            for (k in 0 until n) {
                val fit = sqrt(out.size.toDouble()).toInt()
                val sh = if (r.d() < s.zoom && fit >= s.cols + 2) {
                    val g = min(fit, 6 + (r.d() * 14).toInt())
                    FeedShot(g, g, 0, 0)
                } else {
                    val b = min(s.cols, if (r.d() < 0.72) 2 else 3)
                    val c0 = if (r.d() < 0.6) 0 else (r.d() * (s.cols - b + 1)).toInt()
                    FeedShot(s.cols, b, c0, if (r.d() < 0.75) 0 else 1)
                }
                out.add(FeedItem.Shot(i, k, sh))
            }
        }
        return out
    }

    /** Screenshot of the feed before an item: img(p, px) gives the picture at grid position p (0 = newest). */
    fun renderShot(sh: FeedShot, s: FeedSettings, available: Int, img: (Int, Int) -> Bitmap?): Bitmap {
        val S = s.size.toFloat(); val G = sh.viewCols.toFloat(); val u = s.line.toFloat()
        val cell = (1 - (G - 1) * u) / G; val step = cell + u
        val x0 = sh.col0 * step; val y0 = sh.row0 * step
        val w = sh.block * cell + (sh.block - 1) * u
        val k = S / w
        val out = Bitmap.createBitmap(s.size, s.size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out); c.drawColor(Color.BLACK)
        val rows = ceil((y0 + w) / step).toInt() + 1
        val px = (cell * k).toInt() + 2
        for (row in 0 until rows) for (col in 0 until sh.viewCols) {
            val p = row * sh.viewCols + col
            if (p >= available) continue
            val x = (col * step - x0) * k; val y = (row * step - y0) * k
            val r = RectF(x, y, x + cell * k, y + cell * k)
            if (r.right <= 0 || r.left >= S || r.bottom <= 0 || r.top >= S) continue
            val im = img(p, px) ?: continue
            drawFill(c, im, r)
        }
        return out
    }

    /** Dark gravel texture for divider rows. */
    fun gravel(size: Int, seed: Long): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out); c.drawColor(Color.rgb(15, 15, 15))
        val r = BaobabRng(seed); val S = size.toDouble(); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(2600) {
            val d = S * (0.012 + 0.05 * r.d() * r.d())
            val x = r.d() * S; val y = r.d() * S; val g = 0.08 + 0.3 * r.d() * r.d()
            val v = (g * 255).toInt(); p.color = Color.rgb(v, v, v)
            c.drawOval(RectF((x - d / 2).toFloat(), (y - d / 2).toFloat(), (x - d / 2 + d * (0.7 + 0.6 * r.d())).toFloat(), (y + d / 2).toFloat()), p)
            val h = (min(1.0, g + 0.25) * 255).toInt(); p.color = Color.argb(128, h, h, h)
            c.drawOval(RectF((x - d / 4).toFloat(), (y - d / 8 - d * 0.2).toFloat(), (x - d / 4 + d * 0.3).toFloat(), (y - d / 8).toFloat()), p)
        }
        return out
    }

    fun square(img: Bitmap, size: Int): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        drawFill(Canvas(out), img, RectF(0f, 0f, size.toFloat(), size.toFloat()))
        return out
    }

    /** The top of the feed (what Xav screenshots and shares): newest top-left. */
    fun sheet(tiles: List<Bitmap>, cols: Int, line: Double, width: Int = 1290): Bitmap? {
        if (tiles.isEmpty()) return null
        val rows = (tiles.size + cols - 1) / cols
        val W = width.toFloat(); val u = (line * W).toFloat()
        val cell = (W - (cols - 1) * u) / cols
        val H = (rows * cell + (rows - 1) * u).toInt()
        val out = Bitmap.createBitmap(width, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out); c.drawColor(Color.BLACK)
        tiles.forEachIndexed { p, t ->
            val x = (p % cols) * (cell + u); val y = (p / cols) * (cell + u)
            drawFill(c, t, RectF(x, y, x + cell, y + cell))
        }
        return out
    }

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    /** Aspect-fill (cover) img into r. */
    fun drawFill(c: Canvas, img: Bitmap, r: RectF) {
        val iw = img.width.toFloat(); val ih = img.height.toFloat()
        val k = max(r.width() / iw, r.height() / ih)
        val sw = r.width() / k; val shh = r.height() / k
        val sx = (iw - sw) / 2; val sy = (ih - shh) / 2
        c.drawBitmap(img, Rect(sx.toInt(), sy.toInt(), (sx + sw).toInt(), (sy + shh).toInt()), r, paint)
    }
}
