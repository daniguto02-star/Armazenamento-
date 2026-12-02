package com.example.armazenamento

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.Settings
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

val Fundo = Color(0xFFF4F4F6)

fun volumes(ctx: Context): List<Pair<String, File>> {
    if (Build.VERSION.SDK_INT < 30) return emptyList()
    return ctx.getSystemService(StorageManager::class.java).storageVolumes.mapNotNull { v ->
        v.directory?.let { (if (v.isPrimary) "Armazenamento interno" else v.getDescription(ctx)) to it }
    }
}

fun destino(pasta: File, f: File): File {
    var d = File(pasta, f.name)
    var i = 1
    while (d.exists()) {
        d = File(pasta, f.nameWithoutExtension + "_" + i + (if (f.extension.isEmpty()) "" else "." + f.extension))
        i++
    }
    return d
}

fun colar(pasta: File, itens: List<File>, mover: Boolean): Int {
    var n = 0
    itens.forEach { f ->
        try {
            val d = destino(pasta, f)
            if (d.absolutePath.startsWith(f.absolutePath + "/")) return@forEach
            if (mover && f.renameTo(d)) { n++; return@forEach }
            if (f.copyRecursively(d)) {
                if (mover) f.deleteRecursively()
                n++
            }
        } catch (e: Exception) { }
    }
    return n
}

fun abrir(ctx: Context, f: File) {
    try {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fp", f)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
    } catch (e: Exception) {
        Toast.makeText(ctx, "Nenhum app para abrir este arquivo", Toast.LENGTH_SHORT).show()
    }
}

class MainActivity : ComponentActivity() {
    private val retomar = mutableIntStateOf(0)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Tela(retomar.intValue) }
    }
    override fun onResume() {
        super.onResume()
        retomar.intValue++
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Tela(retomar: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var dir by remember { mutableStateOf<File?>(null) }
    val sel = remember { mutableStateListOf<File>() }
    var clip by remember { mutableStateOf<List<File>>(emptyList()) }
    var mover by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var dialogo by remember { mutableIntStateOf(0) }
    var texto by remember { mutableStateOf("") }
    var ocupado by remember { mutableStateOf(false) }
    var visor by remember { mutableStateOf<Pair<List<File>, Int>?>(null) }
    val lista = rememberLazyListState()

    val liberado = Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()
    val d = dir
    val vols = remember(retomar, tick) { volumes(ctx) }
    val raiz = d != null && vols.any { it.second.path == d.path }
    val itens = remember(d, tick) {
        d?.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: emptyList()
    }

    LaunchedEffect(d) { sel.clear() }
    BackHandler(enabled = sel.isNotEmpty() || d != null) {
        if (sel.isNotEmpty()) sel.clear() else dir = if (raiz) null else d?.parentFile
    }

    fun rodar(bloco: () -> String) {
        ocupado = true
        scope.launch {
            val msg = withContext(Dispatchers.IO) { bloco() }
            ocupado = false
            tick++
            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
        }
    }

    if (!liberado) {
        Column(
            Modifier.fillMaxSize().background(Fundo).padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Para gerenciar seus arquivos e o pen drive, permita o acesso a todos os arquivos.", fontSize = 16.sp)
            Spacer(Modifier.height(16.dp))
            Button(onClick = {
                ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + ctx.packageName))
                )
            }) { Text("Permitir acesso") }
        }
        return
    }

    val v = visor
    if (v != null) {
        Visualizador(v.first, v.second) { visor = null }
        return
    }

    Column(Modifier.fillMaxSize().background(Fundo).statusBarsPadding()) {
        val titulo = if (d == null) "Arquivos" else if (raiz) vols.first { it.second.path == d.path }.first else d.name
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(titulo, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
            if (d == null) TextButton({ tick++ }) { Text("Atualizar") }
            else TextButton({ texto = ""; dialogo = 2 }) { Text("Nova pasta") }
        }
        if (ocupado) LinearProgressIndicator(Modifier.fillMaxWidth())

        Box(Modifier.weight(1f)) {
            if (d == null) {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    vols.forEach { (nome, pasta) ->
                        Column(
                            Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(20.dp))
                                .clickable { dir = pasta }.padding(20.dp)
                        ) {
                            Text("💾  $nome", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                            val info = try {
                                val s = StatFs(pasta.path)
                                Formatter.formatFileSize(ctx, s.availableBytes) + " livres de " + Formatter.formatFileSize(ctx, s.totalBytes)
                            } catch (e: Exception) { "" }
                            Text(info, color = Color.Gray, fontSize = 13.sp)
                        }
                    }
                    Text("Pen drive não apareceu? Conecte-o e toque em Atualizar.", color = Color.Gray, fontSize = 13.sp)
                }
            } else {
                LazyColumn(Modifier.fillMaxSize(), state = lista) {
                    items(itens, key = { it.path }) { f ->
                        val marcado = f in sel
                        Row(
                            Modifier.fillMaxWidth()
                                .background(if (marcado) Color(0xFFD6E8FF) else Color.Transparent)
                                .combinedClickable(
                                    onClick = {
                                        if (sel.isNotEmpty()) { if (marcado) sel.remove(f) else sel.add(f) }
                                        else if (f.isDirectory) dir = f
                                        else if (ehMidia(f)) { val m = itens.filter { ehMidia(it) }; visor = Pair(m, m.indexOf(f)) }
                                        else abrir(ctx, f)
                                    },
                                    onLongClick = { if (marcado) sel.remove(f) else sel.add(f) }
                                )
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Miniatura(f)
                            Column(Modifier.padding(start = 14.dp)) {
                                Text(f.name, maxLines = 1)
                                Text(
                                    if (f.isDirectory) "${f.list()?.size ?: 0} itens" else Formatter.formatFileSize(ctx, f.length()),
                                    fontSize = 12.sp, color = Color.Gray
                                )
                            }
                        }
                    }
                }
            }
        }

        if (sel.isNotEmpty() || (clip.isNotEmpty() && d != null)) {
            Row(
                Modifier.fillMaxWidth().background(Color.White).navigationBarsPadding().padding(8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                if (sel.isNotEmpty()) {
                    TextButton({ clip = sel.toList(); mover = false; sel.clear() }) { Text("Copiar") }
                    TextButton({ clip = sel.toList(); mover = true; sel.clear() }) { Text("Mover") }
                    if (sel.size == 1) TextButton({ texto = sel[0].name; dialogo = 1 }) { Text("Renomear") }
                    TextButton({ dialogo = 3 }) { Text("Excluir") }
                } else {
                    TextButton({
                        val c = clip; val m = mover; val p = d!!
                        clip = emptyList()
                        rodar { colar(p, c, m).toString() + (if (m) " item(ns) movido(s)" else " item(ns) copiado(s)") }
                    }) { Text("Colar aqui (${clip.size})") }
                    TextButton({ clip = emptyList() }) { Text("Cancelar") }
                }
            }
        }
    }

    if (dialogo != 0) {
        AlertDialog(
            onDismissRequest = { dialogo = 0 },
            title = { Text(when (dialogo) { 1 -> "Renomear"; 2 -> "Nova pasta"; else -> "Excluir ${sel.size} item(ns)?" }) },
            text = { if (dialogo != 3) OutlinedTextField(texto, { texto = it }, singleLine = true) },
            confirmButton = {
                TextButton({
                    val modo = dialogo
                    val alvo = sel.toList()
                    val pasta = dir
                    val t = texto
                    dialogo = 0
                    sel.clear()
                    rodar {
                        when (modo) {
                            1 -> if (alvo[0].renameTo(File(alvo[0].parentFile, t))) "Renomeado" else "Não foi possível renomear"
                            2 -> if (File(pasta, t).mkdirs()) "Pasta criada" else "Não foi possível criar"
                            else -> { alvo.forEach { it.deleteRecursively() }; "Excluído" }
                        }
                    }
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ dialogo = 0 }) { Text("Cancelar") } }
        )
    }
}
