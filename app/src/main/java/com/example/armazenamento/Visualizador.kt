package com.example.armazenamento

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.PlaybackParams
import android.media.ExifInterface
import android.media.MediaPlayer
import android.media.ThumbnailUtils
import android.os.Build
import android.text.format.Formatter
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val EXT_IMG = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
val EXT_VID = setOf("mp4", "mkv", "webm", "3gp", "mov", "avi", "m4v")
fun ehMidia(f: File) = f.isFile && f.extension.lowercase().let { it in EXT_IMG || it in EXT_VID }

val cacheMini = LruCache<String, Bitmap>(80)

fun carregar(f: File, max: Int): Bitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.path, o)
    var s = 1
    while (o.outWidth / s > max || o.outHeight / s > max) s *= 2
    val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
    val rot = try {
        when (ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f }
    } catch (e: Exception) { 0f }
    return if (rot == 0f) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(rot) }, true)
}

@Composable
fun Miniatura(f: File) {
    val ext = f.extension.lowercase()
    val img = f.isFile && ext in EXT_IMG
    val vid = f.isFile && ext in EXT_VID
    Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
        if (!img && !vid) {
            Text(if (f.isDirectory) "📁" else "📄", fontSize = 28.sp)
        } else {
            val bmp by produceState(cacheMini.get(f.path), f) {
                if (value == null) value = withContext(Dispatchers.IO) {
                    try {
                        if (img) carregar(f, 160)
                        else if (Build.VERSION.SDK_INT >= 29) ThumbnailUtils.createVideoThumbnail(f, Size(160, 160), null)
                        else null
                    } catch (e: Exception) { null }
                }?.also { cacheMini.put(f.path, it) }
            }
            bmp?.let {
                Image(it.asImageBitmap(), null, Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
            } ?: Text(if (vid) "🎬" else "🖼️", fontSize = 26.sp)
            if (vid) Text("▶", color = Color.White, fontSize = 16.sp)
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun Visualizador(arqs: List<File>, inicio: Int, fechar: () -> Unit) {
    BackHandler { fechar() }
    val ctx = LocalContext.current
    val st = rememberPagerState(initialPage = inicio) { arqs.size }
    var zoom by remember { mutableStateOf(false) }
    LaunchedEffect(st.currentPage) { zoom = false }
    val f = arqs[st.currentPage]
    val data = SimpleDateFormat("d 'de' MMMM 'de' yyyy  HH:mm", Locale("pt", "BR")).format(Date(f.lastModified()))

    Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(fechar) { Text("←", color = Color.White, fontSize = 26.sp) }
            Column(Modifier.padding(start = 8.dp)) {
                Text(f.name, color = Color.White, fontSize = 16.sp, maxLines = 1)
                Text(data + "  •  " + Formatter.formatFileSize(ctx, f.length()), color = Color.Gray, fontSize = 12.sp)
            }
        }
        HorizontalPager(st, Modifier.weight(1f), userScrollEnabled = !zoom) { i ->
            val a = arqs[i]
            if (a.extension.lowercase() in EXT_VID) PaginaVideo(a, i == st.currentPage)
            else PaginaImagem(a) { zoom = it }
        }
    }
}

@Composable
fun PaginaImagem(f: File, onZoom: (Boolean) -> Unit) {
    val bmp by produceState<Bitmap?>(null, f) { value = withContext(Dispatchers.IO) { try { carregar(f, 4096) } catch (e: Exception) { null } } }
    var escala by remember { mutableFloatStateOf(1f) }
    var off by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val ev = awaitPointerEvent()
                        if (ev.changes.size > 1 || escala > 1f) {
                            escala = (escala * ev.calculateZoom()).coerceIn(1f, 6f)
                            off = if (escala == 1f) Offset.Zero else off + ev.calculatePan()
                            onZoom(escala > 1f)
                            ev.changes.forEach { it.consume() }
                        }
                    } while (ev.changes.any { it.pressed })
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    escala = if (escala > 1f) 1f else 2.5f
                    off = Offset.Zero
                    onZoom(escala > 1f)
                })
            },
        contentAlignment = Alignment.Center
    ) {
        bmp?.let {
            Image(
                it.asImageBitmap(), null,
                Modifier.fillMaxSize().graphicsLayer(scaleX = escala, scaleY = escala, translationX = off.x, translationY = off.y),
                contentScale = ContentScale.Fit
            )
        } ?: CircularProgressIndicator(color = Color.White)
    }
}

fun tempo(ms: Int): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }

@Composable
fun PaginaVideo(f: File, ativa: Boolean) {
    var vv by remember { mutableStateOf<VideoView?>(null) }
    var mp by remember { mutableStateOf<MediaPlayer?>(null) }
    var tocando by remember { mutableStateOf(false) }
    var mudo by remember { mutableStateOf(false) }
    var vel by remember { mutableFloatStateOf(1f) }
    var pos by remember { mutableIntStateOf(0) }
    var dur by remember { mutableIntStateOf(1) }

    fun aplicarVel(v: Float) {
        vel = v
        try {
            val estava = vv?.isPlaying == true
            mp?.playbackParams = PlaybackParams().setSpeed(v)
            if (!estava) vv?.pause()
        } catch (e: Exception) { }
    }

    LaunchedEffect(vv, tocando) { while (tocando) { pos = vv?.currentPosition ?: 0; delay(250) } }
    LaunchedEffect(ativa) { if (!ativa) { vv?.pause(); tocando = false } }
    DisposableEffect(Unit) { onDispose { vv?.stopPlayback() } }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { c ->
                val moldura = FrameLayout(c)
                val v = VideoView(c).apply {
                    setVideoPath(f.path)
                    setOnPreparedListener { m -> mp = m; dur = maxOf(m.duration, 1); seekTo(1) }
                    setOnCompletionListener { tocando = false; pos = 0 }
                }
                moldura.addView(v, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
                vv = v
                moldura
            },
            modifier = Modifier.fillMaxSize()
        )
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xAA000000)).padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tempo(pos), color = Color.White, fontSize = 12.sp)
                Slider(
                    value = pos.toFloat().coerceIn(0f, dur.toFloat()),
                    onValueChange = { pos = it.toInt(); vv?.seekTo(pos) },
                    valueRange = 0f..dur.toFloat(),
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                )
                Text(tempo(dur), color = Color.White, fontSize = 12.sp)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({
                    if (tocando) { vv?.pause(); tocando = false } else { vv?.start(); tocando = true; aplicarVel(vel) }
                }) { Text(if (tocando) "⏸" else "▶", color = Color.White, fontSize = 26.sp) }
                Row {
                    listOf(0.5f, 1f, 1.5f, 2f).forEach { v ->
                        TextButton({ aplicarVel(v) }) {
                            Text(
                                (if (v % 1f == 0f) v.toInt().toString() else v.toString()) + "×",
                                color = if (vel == v) Color(0xFF3E91FF) else Color.White,
                                fontSize = 15.sp
                            )
                        }
                    }
                }
                TextButton({ mudo = !mudo; val x = if (mudo) 0f else 1f; mp?.setVolume(x, x) }) {
                    Text(if (mudo) "🔇" else "🔊", fontSize = 22.sp)
                }
            }
        }
    }
}
