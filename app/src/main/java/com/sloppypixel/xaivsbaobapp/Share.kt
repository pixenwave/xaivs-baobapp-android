package com.sloppypixel.xaivsbaobapp

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/** Telegram, gallery and screen capture. Nothing leaves the phone without a tap. */
object Share {
    val TELEGRAMS = listOf("org.telegram.messenger", "org.telegram.messenger.web", "org.telegram.plus",
        "org.thunderdog.challegram", "nekox.messenger", "tw.nekomimi.nekogram")

    fun caption(ctx: Context, settings: List<String>): String =
        (listOf("Sent from ${ctx.getString(R.string.app_name)} v${VersionInfo.current(ctx)}") + settings).joinToString("\n")

    /** Writes `bmp` to cacheDir/shares and sends it to the first installed Telegram (else the share sheet). */
    fun toTelegram(ctx: Context, bmp: Bitmap, caption: String?) {
        val dir = File(ctx.cacheDir, "shares").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3_600_000 }?.forEach { it.delete() }
        val f = File(dir, "baobapp-${System.currentTimeMillis()}.png")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.shares", f)
        fun intent() = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            if (caption != null) putExtra(Intent.EXTRA_TEXT, caption)
            clipData = ClipData.newRawUri("image", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val pkg = TELEGRAMS.firstOrNull { runCatching { ctx.packageManager.getPackageInfo(it, 0) }.isSuccess }
        val chooser = Intent.createChooser(intent(), ctx.getString(R.string.send_telegram)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { ctx.startActivity(if (pkg != null) intent().setPackage(pkg) else chooser) }
        catch (_: ActivityNotFoundException) { runCatching { ctx.startActivity(chooser) } }
    }

    /** The whole screen of this app, interface included (PixelCopy, so hardware bitmaps are fine). */
    fun captureScreen(a: Activity, done: (Bitmap?) -> Unit) {
        val v = a.window.decorView
        if (v.width == 0 || v.height == 0) { done(null); return }
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(a.window, bmp, { r -> done(if (r == PixelCopy.SUCCESS) bmp else null) }, Handler(Looper.getMainLooper()))
    }

    /** Small "Sent from …" line in the bottom-left corner. */
    fun watermark(src: Bitmap, text: String): Bitmap {
        val b = src.copy(Bitmap.Config.ARGB_8888, true)
        val cv = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = b.width / 48f; color = Color.WHITE; setShadowLayer(4f, 0f, 0f, Color.BLACK) }
        text.lines().forEachIndexed { i, l -> cv.drawText(l, p.textSize, b.height - p.textSize * (text.lines().size - i), p) }
        return b
    }

    /** Saves into Pictures/XAIV's BAOBAPP. */
    fun toGallery(ctx: Context, bmp: Bitmap, name: String): Boolean = runCatching {
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/" + ctx.getString(R.string.app_name))
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return false
        ctx.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } != null
    }.getOrDefault(false)
}
