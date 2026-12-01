package com.example.armazenamento

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val Azul = Color(0xFF3E91FF)
val Fundo = Color(0xFFF4F4F6)

data class Cat(val nome: String, val bytes: Long, val cor: Color)
data class Arq(val nome: String, val bytes: Long)

fun soma(ctx: Context, uri: Uri): Long {
    var t = 0L
    ctx.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null)?.use { c ->
        while (c.moveToNext()) t += c.getLong(0)
    }
    return t
}

fun maiores(ctx: Context): List<Arq> {
    val l = mutableListOf<Arq>()
    ctx.contentResolver.query(
        MediaStore.Files.getContentUri("external"),
        arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE),
        "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (1,2,3)", null,
        "${MediaStore.MediaColumns.SIZE} DESC"
    )?.use { c ->
        while (c.moveToNext() && l.size < 10) l.add(Arq(c.getString(0) ?: "?", c.getLong(1)))
    }
    return l
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Tela() }
    }
}

@Composable
fun Tela() {
    val ctx = LocalContext.current
    val perms = if (Build.VERSION.SDK_INT >= 33)
        arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
    else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)

    var ok by remember { mutableStateOf(perms.all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) }
    val pedir = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        ok = r.values.all { it }
    }
    LaunchedEffect(Unit) { if (!ok) pedir.launch(perms) }

    val st = remember { StatFs(Environment.getDataDirectory().path) }
    val total = st.totalBytes
    val usado = total - st.availableBytes
    val frac = if (total > 0) usado.toFloat() / total else 0f

    val dados by produceState<Pair<List<Cat>, List<Arq>>>(Pair(emptyList(), emptyList()), ok) {
        value = if (!ok) Pair(emptyList(), emptyList()) else withContext(Dispatchers.IO) {
            Pair(
                listOf(
                    Cat("Imagens", soma(ctx, MediaStore.Images.Media.EXTERNAL_CONTENT_URI), Color(0xFF3E91FF)),
                    Cat("Vídeos", soma(ctx, MediaStore.Video.Media.EXTERNAL_CONTENT_URI), Color(0xFF7C5CFF)),
                    Cat("Áudio", soma(ctx, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI), Color(0xFFFF8A3D))
                ),
                maiores(ctx)
            )
        }
    }
    fun fmt(b: Long) = Formatter.formatFileSize(ctx, b)

    Column(
        Modifier.fillMaxSize().background(Fundo).verticalScroll(rememberScrollState())
            .statusBarsPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Armazenamento", fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 12.dp))

        Cartao {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(170.dp)) {
                        val s = Stroke(18.dp.toPx(), cap = StrokeCap.Round)
                        val p = s.width / 2
                        val tam = Size(size.width - s.width, size.height - s.width)
                        drawArc(Color(0xFFE3E3E8), 0f, 360f, false, Offset(p, p), tam, style = s)
                        drawArc(Azul, -90f, 360f * frac, false, Offset(p, p), tam, style = s)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${(frac * 100).toInt()}%", fontSize = 34.sp, fontWeight = FontWeight.Bold)
                        Text("${fmt(usado)} de ${fmt(total)}", fontSize = 12.sp, color = Color.Gray)
                    }
                }
            }
        }

        Cartao {
            Text("Categorias", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
            if (!ok) Text("Permita o acesso a arquivos para ver os detalhes.", color = Color.Gray, fontSize = 14.sp)
            dados.first.forEach { c ->
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).background(c.cor, CircleShape))
                    Text(c.nome, Modifier.padding(start = 12.dp).weight(1f))
                    Text(fmt(c.bytes), color = Color.Gray)
                }
            }
        }

        Cartao {
            Text("Maiores arquivos", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
            dados.second.forEach { a ->
                Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    Text(a.nome, Modifier.weight(1f), maxLines = 1, fontSize = 14.sp)
                    Text(fmt(a.bytes), color = Color.Gray, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

@Composable
fun Cartao(conteudo: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(24.dp)).padding(20.dp), content = conteudo)
}
