package com.sloppypixel.xaivsbaobapp

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Canvas
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

// colours follow the chosen interface look (see Look.kt)
private val Accent get() = Looks.current.accent
private val Panel get() = Looks.current.panel
private val Dim get() = Looks.current.dim

class MainActivity : ComponentActivity() {
    private val incoming = mutableStateListOf<Uri>()

    override fun attachBaseContext(base: Context) = super.attachBaseContext(Lang.wrap(base))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = StreamStore(applicationContext)
        val feed = FeedStore(applicationContext, store)
        handleShare(intent)
        Looks.load(this)
        Updates.check()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Looks.current.accent, background = Color.Black, surface = Looks.current.panel)) {
                Surface(color = Color.Black) { AutoScale { App(this, store, feed, incoming) } }
            }
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleShare(intent) }

    /** "Share → XAIV's BAOBAPP" from the gallery, browser, Telegram… */
    private fun handleShare(i: Intent?) {
        when (i?.action) {
            Intent.ACTION_SEND -> stream(i)?.let { incoming.add(it) }
            Intent.ACTION_SEND_MULTIPLE -> streams(i).forEach { incoming.add(it) }
        }
    }
    @Suppress("DEPRECATION")
    private fun stream(i: Intent): Uri? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM)
    @Suppress("DEPRECATION")
    private fun streams(i: Intent): List<Uri> = (if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)) ?: emptyList()
}

/** Pinch to zoom on a big picture: two fingers zoom and move it, a double tap resets. */
@Composable
fun Modifier.pinchZoom(key: Any?, onTap: (() -> Unit)? = null): Modifier {
    var z by remember(key) { mutableFloatStateOf(1f) }
    var p by remember(key) { mutableStateOf(Offset.Zero) }
    return this.clipToBounds()
        .pointerInput(key) { detectTapGestures(onTap = { onTap?.invoke() }, onDoubleTap = { z = 1f; p = Offset.Zero }) }
        .pointerInput(key) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                do {
                    val ev = awaitPointerEvent()
                    if (ev.changes.count { it.pressed } >= 2 || z > 1f) {
                        val nz = (z * ev.calculateZoom()).coerceIn(1f, 8f)
                        val np = if (nz == 1f) Offset.Zero else p + ev.calculatePan()
                        val mx = size.width * (nz - 1) / 2; val my = size.height * (nz - 1) / 2
                        z = nz; p = Offset(np.x.coerceIn(-mx, mx), np.y.coerceIn(-my, my))
                        ev.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                } while (ev.changes.any { it.pressed })
            }
        }
        .graphicsLayer { scaleX = z; scaleY = z; translationX = p.x; translationY = p.y }
}

/** Autoscaling: the whole interface grows or shrinks with the screen, measured against a normal phone
 *  (shortest side 411dp). A small phone gets a slightly smaller interface, a tablet a bigger one. */
@Composable
fun AutoScale(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val short = minOf(maxWidth.value, maxHeight.value)
        val s = (short / 411f).coerceIn(0.8f, 1.4f)
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density * s, d.fontScale)) { content() }
    }
}

fun loadBitmap(ctx: Context, uri: Uri): Bitmap? = runCatching {
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val m = max(info.size.width, info.size.height)
        if (m > 3000) { val k = 3000f / m; d.setTargetSize((info.size.width * k).toInt(), (info.size.height * k).toInt()) }
    }
}.getOrNull()

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun App(activity: MainActivity, store: StreamStore, feed: FeedStore, incoming: MutableList<Uri>) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("baobapp", Context.MODE_PRIVATE) }
    var sendScreen by remember { mutableStateOf(prefs.getBoolean("sendScreen", false)) }
    var caption by remember { mutableStateOf(prefs.getBoolean("caption", true)) }
    var showInfo by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var feedMode by remember { mutableStateOf(prefs.getString("viewMode", "feed") == "feed") }
    var confirmClear by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Bitmap?>(null) }
    fun toast(id: Int) = Toast.makeText(ctx, id, Toast.LENGTH_SHORT).show()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris -> incoming.addAll(uris) }
    // take the next waiting image into the crop screen
    LaunchedEffect(incoming.size, pending) {
        if (pending == null && incoming.isNotEmpty()) {
            val u = incoming.removeAt(0)
            pending = loadBitmap(ctx, u) ?: run { toast(R.string.not_an_image); null }
        }
    }
    LaunchedEffect(playing) {
        while (playing && store.count > 1) {
            val k = store.shownIndex ?: 0
            store.select(if (k + 1 >= store.count) 0 else k + 1)
            kotlinx.coroutines.delay(600)
        }
    }

    val s = store.settings
    val fs = feed.settings
    fun settingsText() = if (feedMode) listOf("${fs.cols} columns · Screenshots ${(fs.shots * 100).toInt()}% · Zoom out ${(fs.zoom * 100).toInt()}% · Gap ${(fs.gap * 100).toInt()}%",
        "${store.count} images · ${feed.count} posts in the feed") else listOf("Splits ${(s.chaos * 100).toInt()}% · History mix ${(s.shuffle * 100).toInt()}% · Older = smaller ${(s.falloff * 100).toInt()}% · Gap ${(s.gap * 100).toInt()}% · Depth ${s.depth}",
        "Frame ${(store.shownIndex ?: 0) + 1} of ${store.count}")
    fun telegram() {
        val cap = if (caption) Share.caption(ctx, settingsText()) else null
        if (sendScreen) {
            Share.captureScreen(activity) { b -> if (b != null) Share.toTelegram(ctx, b, cap) else toast(R.string.saving_failed) }
        } else {
            val b = if (feedMode) (feed.selected?.let { feed.bitmap(it) } ?: feed.sheet())
                else store.shownIndex?.let { store.frameBitmap(it) }
            if (b == null) { toast(R.string.nothing_yet); return }
            Share.toTelegram(ctx, b, cap)
        }
    }

    // screenshot to the gallery, the same choice as Telegram: clean image or the whole screen
    fun screenshot() {
        val name = "XAIV ${System.currentTimeMillis()}.png"
        if (sendScreen) {
            Share.captureScreen(activity) { b -> toast(if (b != null && Share.toGallery(ctx, b, name)) R.string.saved else R.string.saving_failed) }
        } else {
            val b = if (feedMode) (feed.selected?.let { feed.bitmap(it) } ?: feed.sheet())
                else store.shownIndex?.let { store.frameBitmap(it) }
            if (b == null) { toast(R.string.nothing_yet); return }
            toast(if (Share.toGallery(ctx, b, name)) R.string.saved else R.string.saving_failed)
        }
    }

    // sizes come from the real window (rotation, split screen, foldables), not from the configuration
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val wide = maxWidth > maxHeight || maxWidth >= 840.dp
    val sideWidth = if (maxWidth >= 1000.dp) 400.dp else 344.dp   // wide enough that the buttons need few rows
    val compact = maxWidth < 380.dp
    val short = maxHeight < 480.dp
    Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding().displayCutoutPadding()) {
        // top bar: title, version, Telegram + clean image / whole screen
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (short) 2.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.app_name), fontWeight = FontWeight.Black, fontSize = if (compact) 14.sp else 17.sp, color = Color.White,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(8.dp))
                Text("v${VersionInfo.current(ctx)}", fontSize = 12.sp, color = Dim, maxLines = 1,
                    modifier = Modifier.border(1.dp, Dim, RoundedCornerShape(50)).clickable { showInfo = true }.padding(horizontal = 8.dp, vertical = 2.dp))
                // a newer version on GitHub: one tap opens the download page
                Updates.available(VersionInfo.current(ctx))?.let { v ->
                    Spacer(Modifier.width(6.dp))
                    Text("↑ v$v", fontSize = 12.sp, color = Color.Black, maxLines = 1, fontWeight = FontWeight.Bold,
                        modifier = Modifier.background(Accent, RoundedCornerShape(50)).clickable { openUrl(ctx, Updates.PAGE) }.padding(horizontal = 8.dp, vertical = 2.dp))
                }
            }
            Spacer(Modifier.width(8.dp))
            Image(painterResource(R.drawable.ic_screenshot), stringResource(R.string.screenshot),
                Modifier.size(36.dp).clickable { screenshot() })
            Spacer(Modifier.width(6.dp))
            Image(painterResource(R.drawable.ic_telegram_send), stringResource(R.string.send_telegram),
                Modifier.size(36.dp).clickable { telegram() })
            Spacer(Modifier.width(6.dp))
            Row(Modifier.background(Panel, RoundedCornerShape(50)).padding(2.dp)) {
                listOf(false to R.string.mode_image, true to R.string.mode_screen).forEach { (v, label) ->
                    Text(stringResource(label), fontSize = if (compact) 11.sp else 12.sp, maxLines = 1, color = if (sendScreen == v) Color.Black else Color.White,
                        modifier = Modifier.background(if (sendScreen == v) Accent else Color.Transparent, RoundedCornerShape(50))
                            .clickable { sendScreen = v; prefs.edit().putBoolean("sendScreen", v).apply() }
                            .padding(horizontal = if (compact) 7.dp else 10.dp, vertical = 5.dp))
                }
            }
        }

        val stageContent: @Composable () -> Unit = {
          if (feedMode && store.count > 0) {
            // the feed itself, newest top-left (the newest 120 posts; Save feed screenshot gives the top of it)
            val c = fs.cols
            val shownN = minOf(feed.count, 120)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val gapDp = maxOf(1.dp, maxWidth * fs.line.toFloat())
                Column(verticalArrangement = Arrangement.spacedBy(gapDp)) {
                    for (row in 0 until (shownN + c - 1) / c) Row(horizontalArrangement = Arrangement.spacedBy(gapDp)) {
                        for (col in 0 until c) {
                            val p = row * c + col
                            val j = feed.count - 1 - p
                            Box(Modifier.weight(1f).aspectRatio(1f).background(Panel)
                                .border(2.dp, if (p < shownN && feed.selected == j) Accent else Color.Transparent)
                                .clickable(enabled = p < shownN) { feed.select(j) }) {
                                val t = if (p < shownN) feed.thumbs[j] else null
                                if (t != null) Image(t.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                        }
                    }
                }
            }
            if (feed.ready < feed.count)
                Text(stringResource(R.string.building, feed.ready, feed.count), color = Dim, fontSize = 11.sp, modifier = Modifier.padding(8.dp))
          } else {
            // the frame
            Box(Modifier.fillMaxWidth().aspectRatio(1f).padding(8.dp), contentAlignment = Alignment.Center) {
                val img = store.shown
                when {
                    img != null -> Image(img.asImageBitmap(), null, Modifier.fillMaxSize().pinchZoom(store.shownIndex), contentScale = ContentScale.Fit)
                    store.count > 0 -> CircularProgressIndicator(color = Accent)
                    else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.empty_title), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(stringResource(R.string.empty_sub), color = Dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 32.dp))
                    }
                }
                if (store.count > 0 && store.ready < store.count)
                    Text(stringResource(R.string.building, store.ready, store.count), color = Dim, fontSize = 11.sp, modifier = Modifier.align(Alignment.BottomCenter))
            }
            // history strip, newest first
            LazyRow(Modifier.fillMaxWidth().height(84.dp), contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items((store.count - 1 downTo 0).toList()) { k ->
                    val t = store.thumbs[k]
                    Box(Modifier.size(76.dp).background(Panel).border(2.dp, if (store.shownIndex == k) Accent else Color.Transparent).clickable { store.select(k) }) {
                        if (t != null) Image(t.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        Text("${k + 1}", fontSize = 9.sp, color = Color.White, modifier = Modifier.align(Alignment.BottomEnd).background(Color(0x99000000)).padding(2.dp))
                    }
                }
            }
          }
        }
        val controls: @Composable () -> Unit = {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.view_help), color = Dim, fontSize = 11.sp, modifier = Modifier.padding(bottom = 10.dp))
              if (feedMode) {
                StylePicker(FeedPresets.map { (n, v) -> stringResource(n) to v }, FeedPresets.indexOfFirst { it.second.copy(cols = fs.cols, size = fs.size).key == fs.key }) { feed.update(it.copy(cols = fs.cols, size = fs.size)) }
                Slide(stringResource(R.string.screenshots), stringResource(R.string.screenshots_help), fs.shots) { feed.update(fs.copy(shots = it)) }
                Slide(stringResource(R.string.zoom_out), stringResource(R.string.zoom_help), fs.zoom) { feed.update(fs.copy(zoom = it)) }
                Slide(stringResource(R.string.divider_rows), stringResource(R.string.divider_help), fs.divider) { feed.update(fs.copy(divider = it)) }
                Slide(stringResource(R.string.gap), stringResource(R.string.gap_help), fs.gap) { feed.update(fs.copy(gap = it)) }
                Text(stringResource(R.string.posts_count, feed.count), color = Dim, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
              } else {
                StylePicker(FramePresets.map { (n, v) -> stringResource(n) to v }, FramePresets.indexOfFirst { it.second.copy(size = s.size).key == s.key }) { store.update(it.copy(size = s.size)) }
                Slide(stringResource(R.string.shape), stringResource(R.string.shape_help), s.chaos) { store.update(s.copy(chaos = it)) }
                Slide(stringResource(R.string.history_mix), stringResource(R.string.history_mix_help), s.shuffle) { store.update(s.copy(shuffle = it)) }
                Slide(stringResource(R.string.older_smaller), stringResource(R.string.older_help), s.falloff) { store.update(s.copy(falloff = it)) }
                Slide(stringResource(R.string.gap), stringResource(R.string.gap_help), s.gap) { store.update(s.copy(gap = it)) }
                Text(stringResource(R.string.posts_count, store.count), color = Dim, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
              }
            }
        }
        // every button lives here, always on screen: it wraps onto more rows instead of squeezing or scrolling away
        val addButton: @Composable () -> Unit = {
        FlowRow(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(if (short) 4.dp else 6.dp), verticalArrangement = Arrangement.spacedBy(if (short) 4.dp else 6.dp)) {
            Toggle(listOf(stringResource(R.string.view_feed) to feedMode, stringResource(R.string.view_frames) to !feedMode), small = short) { i ->
                feedMode = i == 0; prefs.edit().putString("viewMode", if (i == 0) "feed" else "frames").apply()
            }
            // a low landscape screen has no room for the sliders next to the buttons: they open in a window instead
            // the sliders sit next to the feed on a big landscape screen; everywhere else they open in a window from this button
            if (!wide || short) Act(stringResource(R.string.settings), true, small = short) { showSettings = true }
            if (feedMode) {
                Toggle(listOf("3" to (fs.cols == 3), "4" to (fs.cols == 4)), label = stringResource(R.string.columns), small = short) { i -> feed.update(fs.copy(cols = 3 + i)) }
                Act(stringResource(R.string.reshuffle), store.count > 1, small = short) { store.reshuffle() }
                Act(stringResource(R.string.undo), store.count > 0, small = short) { store.undoLast() }
                Act(stringResource(R.string.save_feed), store.count > 0, small = short) {
                    feed.sheet()?.let { toast(if (Share.toGallery(ctx, it, "Feed ${System.currentTimeMillis()}.png")) R.string.saved else R.string.saving_failed) }
                }
                Act(stringResource(R.string.empty_stream), store.count > 0, small = short) { confirmClear = true }
            } else {
                Toggle(listOf("−" to false, "${s.depth}" to true, "+" to false), label = stringResource(R.string.depth), small = short) { i ->
                    if (i == 0) store.update(s.copy(depth = max(1, s.depth - 1))) else if (i == 2) store.update(s.copy(depth = min(7, s.depth + 1)))
                }
                Act(stringResource(R.string.reshuffle), store.count > 1, small = short) { store.reshuffle() }
                Act(stringResource(if (playing) R.string.stop else R.string.play), store.count > 1, small = short) { playing = !playing }
                Act(stringResource(R.string.undo), store.count > 0, small = short) { store.undoLast() }
                Act(stringResource(R.string.save_frame), store.count > 0, small = short) {
                    val k = store.shownIndex ?: return@Act
                    store.frameBitmap(k)?.let { toast(if (Share.toGallery(ctx, it, "Frame ${k + 1} ${System.currentTimeMillis()}.png")) R.string.saved else R.string.saving_failed) }
                }
                Act(stringResource(R.string.save_sheet), store.count > 0, small = short) {
                    Baobab.sheet(store.newest(24))?.let { toast(if (Share.toGallery(ctx, it, "Sheet ${System.currentTimeMillis()}.png")) R.string.saved else R.string.saving_failed) }
                }
                Act(stringResource(R.string.empty_stream), store.count > 0, small = short) { confirmClear = true }
            }
        }
        Button(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (short) 6.dp else 12.dp).heightIn(min = if (short) 42.dp else 48.dp)) {
            Text("+  " + stringResource(R.string.add_image), fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        }
        // phones in portrait: one scrolling column. Landscape, tablets and foldables: feed left, controls right.
        if (wide) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 8.dp)) { stageContent() }
                Column(Modifier.width(sideWidth).fillMaxHeight().background(Panel)) {
                    if (short) Spacer(Modifier.weight(1f))
                    else Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { controls() }
                    addButton()
                }
            }
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                stageContent()
            }
            addButton()
        }
        if (showSettings) AlertDialog(onDismissRequest = { showSettings = false },
            confirmButton = { TextButton(onClick = { showSettings = false }) { Text(stringResource(R.string.close)) } },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { controls() } })
    }

    }
    // a feed post, big; tap to close, the Telegram button sends it
    if (feedMode && feed.selected != null) {
        Box(Modifier.fillMaxSize().background(Color(0xEE000000)).clickable { feed.select(null) }, contentAlignment = Alignment.Center) {
            feed.shown?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 96.dp).pinchZoom(feed.selected) { feed.select(null) }, contentScale = ContentScale.Fit) }
                ?: CircularProgressIndicator(color = Accent)
            Row(Modifier.align(Alignment.BottomCenter).padding(24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Image(painterResource(R.drawable.ic_screenshot), stringResource(R.string.screenshot), Modifier.size(48.dp).clickable { screenshot() })
                Image(painterResource(R.drawable.ic_telegram_send), stringResource(R.string.send_telegram), Modifier.size(48.dp).clickable { telegram() })
                OutlinedButton(onClick = {
                    val j = feed.selected ?: return@OutlinedButton
                    feed.bitmap(j)?.let { toast(if (Share.toGallery(ctx, it, "Post ${j + 1} ${System.currentTimeMillis()}.png")) R.string.saved else R.string.saving_failed) }
                }) { Text(stringResource(R.string.save_post)) }
            }
        }
        BackHandler { feed.select(null) }
    }
    pending?.let { img ->
        CropScreen(img, waiting = incoming.size,
            onSend = { crop -> store.post(crop); pending = null; toast(R.string.sent_to_stream) },
            onSkip = { pending = null })
    }
    if (showInfo) InfoDialog(caption, { caption = it; prefs.edit().putBoolean("caption", it).apply() },
        onLanguage = { Lang.set(ctx, it); showInfo = false; activity.recreate() }) { showInfo = false }
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false },
        title = { Text(stringResource(R.string.empty_confirm)) }, text = { Text(stringResource(R.string.empty_msg)) },
        confirmButton = { TextButton(onClick = { store.clear(); confirmClear = false }) { Text(stringResource(R.string.empty_stream)) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun Slide(title: String, help: String, v: Double, set: (Double) -> Unit) {
    var local by remember(v) { mutableFloatStateOf(v.toFloat()) }
    Column(Modifier.padding(bottom = 6.dp)) {
        Row { Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp); Spacer(Modifier.weight(1f)); Text("${(local * 100).toInt()}", color = Dim) }
        Slider(value = local, onValueChange = { local = it }, onValueChangeFinished = { set(local.toDouble()) },
            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent))
        Text(help, color = Dim, fontSize = 11.sp)
    }
}

/** Ready-made looks: one tap sets all the sliders; moving a slider afterwards makes it "Custom". */
private val FeedPresets = listOf(
    R.string.style_xav to FeedSettings(shots = 0.5, zoom = 0.2, divider = 0.3, gap = 0.4),
    R.string.style_calm to FeedSettings(shots = 0.2, zoom = 0.0, divider = 0.0, gap = 0.4),
    R.string.style_deep to FeedSettings(shots = 1.0, zoom = 0.1, divider = 0.2, gap = 0.3),
    R.string.style_mosaic to FeedSettings(shots = 0.6, zoom = 0.8, divider = 0.1, gap = 0.2),
)
private val FramePresets = listOf(
    R.string.style_xav to BaobabSettings(chaos = 0.3, shuffle = 0.3, falloff = 0.6, gap = 0.4, depth = 4),
    R.string.style_calm to BaobabSettings(chaos = 0.0, shuffle = 0.1, falloff = 0.5, gap = 0.4, depth = 3),
    R.string.style_wild to BaobabSettings(chaos = 0.9, shuffle = 0.8, falloff = 0.5, gap = 0.3, depth = 6),
    R.string.style_dense to BaobabSettings(chaos = 0.4, shuffle = 0.4, falloff = 0.9, gap = 0.2, depth = 7),
)

/** "Style" dropdown on top of the sliders. */
@Composable
private fun <T> StylePicker(items: List<Pair<String, T>>, current: Int, pick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.style), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Spacer(Modifier.width(12.dp))
        Box {
            OutlinedButton(onClick = { open = true }) {
                Text((if (current >= 0) items[current].first else stringResource(R.string.style_custom)) + "  ▾", maxLines = 1, softWrap = false)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                items.forEachIndexed { i, (name, v) ->
                    DropdownMenuItem(text = { Text(name, fontWeight = if (i == current) FontWeight.Bold else FontWeight.Normal) }, onClick = { open = false; pick(v) })
                }
            }
        }
    }
}

/** A button at its natural width: the text is never cut or squeezed. */
@Composable
private fun Act(label: String, enabled: Boolean, small: Boolean = false, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, contentPadding = PaddingValues(horizontal = if (small) 10.dp else 12.dp, vertical = 4.dp),
        modifier = Modifier.heightIn(min = if (small) 36.dp else 40.dp)) {
        Text(label, fontSize = if (small) 12.sp else 13.sp, maxLines = 1, softWrap = false)
    }
}

/** A small segmented choice (optionally with a label in front); every segment is a real tap target. */
@Composable
private fun Toggle(items: List<Pair<String, Boolean>>, label: String? = null, small: Boolean = false, onPick: (Int) -> Unit) {
    Row(Modifier.heightIn(min = if (small) 36.dp else 40.dp).background(Panel, RoundedCornerShape(50)).border(1.dp, Color(0xFF3A3A3A), RoundedCornerShape(50)).padding(3.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (label != null) Text(label, fontSize = 12.sp, color = Dim, maxLines = 1, softWrap = false, modifier = Modifier.padding(horizontal = 8.dp))
        items.forEachIndexed { i, (t, on) ->
            Box(Modifier.defaultMinSize(minWidth = if (small) 36.dp else 40.dp, minHeight = if (small) 30.dp else 34.dp).background(if (on) Accent else Color.Transparent, RoundedCornerShape(50))
                .clickable { onPick(i) }.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text(t, fontSize = 13.sp, color = if (on) Color.Black else Color.White, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** Crop: drag to select, drag inside to move, drag a corner to resize; nothing selected = whole image. */
@Composable
fun CropScreen(img: Bitmap, waiting: Int, onSend: (Bitmap) -> Unit, onSkip: () -> Unit) {
    var crop by remember(img) { mutableStateOf<Rect?>(null) }   // 0…1
    var box by remember { mutableStateOf(IntSize.Zero) }
    BackHandler { onSkip() }
    val iw = img.width.toFloat(); val ih = img.height.toFloat()
    // pinch to zoom: two fingers zoom and move the picture, one finger draws the crop
    var zoom by remember(img) { mutableFloatStateOf(1f) }
    var pan by remember(img) { mutableStateOf(Offset.Zero) }
    fun base(): Rect {
        if (box.width == 0) return Rect.Zero
        val k = min(box.width / iw, box.height / ih); val w = iw * k; val h = ih * k
        return Rect(Offset((box.width - w) / 2, (box.height - h) / 2), Size(w, h))
    }
    fun fit(): Rect {
        val b = base(); if (b.width == 0f) return b
        val w = b.width * zoom; val h = b.height * zoom
        return Rect(b.center + pan - Offset(w / 2, h / 2), Size(w, h))
    }
    fun pinch(centroid: Offset, k: Float, d: Offset) {
        val b = base(); val nz = (zoom * k).coerceIn(1f, 8f); val r = nz / zoom
        var p = (pan - (centroid - b.center)) * r + (centroid - b.center) + d
        val mx = (b.width * nz - b.width) / 2; val my = (b.height * nz - b.height) / 2
        p = Offset(p.x.coerceIn(-mx, mx), p.y.coerceIn(-my, my))
        zoom = nz; pan = p
    }
    val cropArea: @Composable (Modifier) -> Unit = { m ->
        Box(m.onSizeChanged { box = it }) {
            val bmp = remember(img) { img.asImageBitmap() }
            Canvas(Modifier.fillMaxSize().clipToBounds()) {
                val f = fit()
                drawImage(bmp, dstOffset = IntOffset(f.left.roundToInt(), f.top.roundToInt()), dstSize = IntSize(f.width.roundToInt(), f.height.roundToInt()))
            }
            var mode by remember { mutableIntStateOf(0) }
            var start by remember { mutableStateOf(Rect.Zero) }
            var origin by remember { mutableStateOf(Offset.Zero) }
            val onStart: (Offset) -> Unit = { p ->
                    val f = fit(); origin = p
                    val c = crop
                    mode = 0
                    if (c != null) {
                        val r = Rect(f.left + c.left * f.width, f.top + c.top * f.height, f.left + c.right * f.width, f.top + c.bottom * f.height)
                        val corners = listOf(r.topLeft, r.topRight, r.bottomLeft, r.bottomRight)
                        val i = corners.indexOfFirst { hypot(it.x - p.x, it.y - p.y) < 48f }
                        mode = if (i >= 0) 2 + i else if (r.contains(p)) 1 else 0
                        start = c
                    }
            }
            val onEnd: () -> Unit = { crop?.let { if (it.width < 0.02f || it.height < 0.02f) crop = null } }
            val onDrag: (Offset) -> Unit = { pos ->
                    val f = fit()
                    fun n(p: Offset) = Offset(((p.x - f.left) / f.width).coerceIn(0f, 1f), ((p.y - f.top) / f.height).coerceIn(0f, 1f))
                    val a = n(origin); val b = n(pos)
                    crop = when (mode) {
                        1 -> { val dx = b.x - a.x; val dy = b.y - a.y
                            Rect(Offset((start.left + dx).coerceIn(0f, 1 - start.width), (start.top + dy).coerceIn(0f, 1 - start.height)), start.size) }
                        in 2..5 -> { val fixed = listOf(start.bottomRight, start.bottomLeft, start.topRight, start.topLeft)[mode - 2]
                            Rect(min(fixed.x, b.x), min(fixed.y, b.y), max(fixed.x, b.x), max(fixed.y, b.y)) }
                        else -> Rect(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y))
                    }
            }
            Canvas(Modifier.fillMaxSize().clipToBounds().pointerInput(img) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val before = crop
                    var multi = false; var moved = false
                    onStart(down.position)
                    do {
                        val ev = awaitPointerEvent()
                        if (ev.changes.count { it.pressed } >= 2) {
                            if (!multi) { multi = true; crop = before }
                            pinch(ev.calculateCentroid(), ev.calculateZoom(), ev.calculatePan())
                            ev.changes.forEach { it.consume() }
                        } else if (!multi) {
                            val ch = ev.changes.first()
                            if (ch.pressed && (moved || (ch.position - down.position).getDistance() > viewConfiguration.touchSlop)) { moved = true; onDrag(ch.position); ch.consume() }
                        }
                    } while (ev.changes.any { it.pressed })
                    if (!multi && moved) onEnd()
                }
            }) {
                val c = crop ?: return@Canvas
                val f = fit()
                val r = Rect(f.left + c.left * f.width, f.top + c.top * f.height, f.left + c.right * f.width, f.top + c.bottom * f.height)
                clipRect(r.left, r.top, r.right, r.bottom, ClipOp.Difference) { drawRect(Color(0x99000000), f.topLeft, f.size) }
                drawRect(Accent, r.topLeft, r.size, style = Stroke(4f))
                listOf(r.topLeft, r.topRight, r.bottomLeft, r.bottomRight).forEach { drawRect(Accent, it - Offset(14f, 14f), Size(28f, 28f)) }
            }
        }
    }
    val title: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.crop_title), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
            if (waiting > 0) Text(stringResource(R.string.more_waiting, waiting), color = Dim, fontSize = 12.sp)
        }
    }
    val controls: @Composable ColumnScope.(Boolean) -> Unit = { stacked ->
            val sendButton: @Composable (Modifier) -> Unit = { m ->
                Button(modifier = m, onClick = {
                    val c = crop
                    val out = if (c == null) img else {
                        val x = (c.left * iw).toInt().coerceIn(0, img.width - 1); val y = (c.top * ih).toInt().coerceIn(0, img.height - 1)
                        val w = (c.width * iw).toInt().coerceIn(1, img.width - x); val h = (c.height * ih).toInt().coerceIn(1, img.height - y)
                        Bitmap.createBitmap(img, x, y, w, h)
                    }
                    onSend(out)
                }, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)) {
                    Text(stringResource(R.string.send_to_stream), fontWeight = FontWeight.Bold)
                }
            }
            if (stacked) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onSkip, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.skip), maxLines = 1) }
                    OutlinedButton(onClick = { crop = null }, enabled = crop != null, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.whole_image), maxLines = 1) }
                }
                Spacer(Modifier.height(6.dp))
                sendButton(Modifier.fillMaxWidth().height(50.dp))
            } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onSkip) { Text(stringResource(R.string.skip)) }
                OutlinedButton(onClick = { crop = null }, enabled = crop != null) { Text(stringResource(R.string.whole_image)) }
                Spacer(Modifier.weight(1f))
                sendButton(Modifier)
            }
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.crop_hint), color = Dim, fontSize = 11.sp)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val land = maxWidth > maxHeight
    val narrow = maxWidth < 480.dp
    if (land) {
        Row(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding().displayCutoutPadding().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            cropArea(Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.width(280.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                title()
                controls(true)
            }
        }
    } else {
        Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding().padding(12.dp)) {
            title()
            cropArea(Modifier.weight(1f).fillMaxWidth().padding(vertical = 10.dp))
            controls(narrow)
        }
    }
    }
}

/** Version, description, what's new, all version notes, language, caption toggle. */
@Composable
fun InfoDialog(caption: Boolean, setCaption: (Boolean) -> Unit, onLanguage: (String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf<String?>(null) }
    var panel by remember { mutableStateOf<String?>(null) }   // "lang" or "look"
    val cur = VersionInfo.current(ctx)
    AlertDialog(onDismissRequest = onClose, confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
        title = {
            // language and interface sit on top, next to the name
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${stringResource(R.string.app_name)}  v$cur", modifier = Modifier.weight(1f))
                listOf("lang" to "🌐", "look" to "◐").forEach { (k, icon) ->
                    Text(icon, fontSize = 18.sp, color = if (panel == k) Color.Black else Color.White,
                        modifier = Modifier.padding(start = 6.dp).background(if (panel == k) Accent else Panel, RoundedCornerShape(50))
                            .clickable { panel = if (panel == k) null else k }.padding(horizontal = 9.dp, vertical = 4.dp))
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (panel == "lang") {
                    Text(stringResource(R.string.language), fontWeight = FontWeight.Bold)
                    val lang = Lang.get(ctx)
                    Lang.choices.forEach { (code, name) ->
                        Row(Modifier.fillMaxWidth().clickable { if (code != lang) onLanguage(code) }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = code == lang, onClick = { if (code != lang) onLanguage(code) })
                            Text(name ?: stringResource(R.string.system_language))
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                if (panel == "look") {
                    Text(stringResource(R.string.interface_look), fontWeight = FontWeight.Bold)
                    (Looks.all.map { it.id to it.name } + (Looks.ROULETTE to "🎲 " + stringResource(R.string.look_roulette))).forEach { (id, name) ->
                        Row(Modifier.fillMaxWidth().clickable { Looks.pick(ctx, id) }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = Looks.choice == id, onClick = { Looks.pick(ctx, id) })
                            Looks.all.firstOrNull { it.id == id }?.let { Box(Modifier.size(14.dp).background(it.accent, RoundedCornerShape(50))) ; Spacer(Modifier.width(8.dp)) }
                            Text(name)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                Text(stringResource(R.string.about), fontSize = 13.sp, color = Dim)
                Spacer(Modifier.height(10.dp))
                // update check against GitHub
                val upd = Updates.available(cur)
                Text(when { upd != null -> stringResource(R.string.update_available, upd); !Updates.checked -> stringResource(R.string.update_checking)
                        Updates.latest == null -> stringResource(R.string.update_offline); else -> stringResource(R.string.update_none) },
                    fontSize = 13.sp, color = if (upd != null) Accent else Dim, fontWeight = if (upd != null) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.clickable { openUrl(ctx, Updates.PAGE) })
                Spacer(Modifier.height(12.dp))
                val newest = VersionInfo.notes.first()
                Text(stringResource(R.string.new_in, newest.version), fontWeight = FontWeight.Bold)
                stringArrayResource(newest.added).forEach { Text("• $it", fontSize = 13.sp) }
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.all_notes, VersionInfo.notes.size), fontWeight = FontWeight.Bold)
                VersionInfo.notes.forEach { n ->
                    Text("v${n.version} · ${n.date}", color = Accent, modifier = Modifier.clickable { open = if (open == n.version) null else n.version }.padding(vertical = 4.dp))
                    if (open == n.version) stringArrayResource(n.added).forEach { Text("• $it", fontSize = 12.sp, color = Dim) }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = caption, onCheckedChange = setCaption)
                    Text(stringResource(R.string.caption_toggle), fontSize = 13.sp)
                }
            }
        })
}

fun openUrl(ctx: Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
