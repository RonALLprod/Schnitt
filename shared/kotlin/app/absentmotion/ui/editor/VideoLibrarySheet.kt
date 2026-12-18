package app.absentmotion.ui.editor

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.absentmotion.R
import app.absentmotion.editor.EditorState
import app.absentmotion.platform.BackHandler
import app.absentmotion.tools.Mega
import app.absentmotion.tools.VideoDownloader
import app.absentmotion.tools.VideoLibrary
import app.absentmotion.ui.theme.Am
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

private val Thumbnails = ConcurrentHashMap<String, ImageBitmap?>()

/** The video library: YouTube, scene pack sites and overlays, in one sheet. */
@Composable
internal fun VideoLibrarySheet(state: EditorState, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var order by remember { mutableStateOf(VideoLibrary.Order.Relevance) }
    var site by remember { mutableStateOf<VideoLibrary.Site?>(null) }
    var results by remember { mutableStateOf<List<VideoLibrary.Hit>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<VideoLibrary.Hit?>(null) }
    var importing by remember { mutableStateOf<VideoLibrary.Hit?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var importProblem by remember { mutableStateOf<String?>(null) }
    BackHandler(onBack = onClose)

    fun addVideo(hit: VideoLibrary.Hit) {
        if (importing != null) return
        scope.launch {
            importing = hit
            progress = 0f
            importProblem = null
            try {
                if (hit.site == "YouTube") {
                    val saved = VideoDownloader.importBest(context, hit.page) { progress = it }
                    state.addingMedia = true
                    try { for (media in saved) state.addPicked(context, media.uri, video = true) } finally { state.addingMedia = false }
                } else {
                    val file = VideoLibrary.file(context, hit) { progress = it }
                    state.addingMedia = true
                    try { state.addPicked(context, Uri.fromFile(file), video = true, alwaysCopy = true) } finally { state.addingMedia = false }
                }
                android.widget.Toast.makeText(context, context.getString(R.string.video_library_imported), android.widget.Toast.LENGTH_SHORT).show()
                picked = null
            } catch (e: Exception) {
                importProblem = e.message ?: context.getString(R.string.video_library_failed)
            } finally {
                importing = null
            }
        }
    }

    val settled = debounced(query)
    var page by remember { mutableIntStateOf(0) }
    var canMore by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }

    suspend fun fetch(at: Int): List<VideoLibrary.Hit> = when (tab) {
        0 -> if (settled.length < 2) emptyList() else VideoLibrary.youtube(context, settled, order, at)
        1 -> when {
            settled.isNotBlank() && looksLikeLink(settled) -> if (at == 0) VideoLibrary.resolve(context, settled) else emptyList()
            settled.isBlank() -> emptyList()
            site?.host == "pinterest.com" -> if (at == 0) VideoLibrary.pinterest(settled) else emptyList()
            site == null || site?.host == "sakugabooru.com" -> VideoLibrary.sakugabooru(settled, order, at)
            else -> emptyList()
        }
        else -> if (at == 0) VideoLibrary.mixkit(settled) else emptyList()
    }

    LaunchedEffect(tab, settled, order, site) {
        loading = true
        problem = null
        results = emptyList()
        page = 0
        canMore = false
        try {
            val list = fetch(0)
            results = list
            canMore = (tab == 0 || (tab == 1 && !looksLikeLink(settled) && site?.host != "pinterest.com")) && list.size >= 20
        } catch (e: Exception) {
            problem = e.message ?: context.getString(R.string.video_library_failed)
        } finally {
            loading = false
        }
    }

    fun loadMore() {
        if (loadingMore || !canMore) return
        loadingMore = true
        val forQuery = settled
        scope.launch {
            try {
                val next = page + 1
                val list = fetch(next)
                if (settled != forQuery) return@launch
                val known = results.mapTo(HashSet()) { it.site + it.id + it.page }
                val fresh = list.filter { known.add(it.site + it.id + it.page) }
                results = (results + fresh).take(300)
                page = next
                canMore = fresh.isNotEmpty() && list.size >= 20
            } catch (e: Exception) {
                problem = e.message ?: context.getString(R.string.video_library_failed)
            } finally {
                loadingMore = false
            }
        }
    }

    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Am.Panel)) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.video_library), Modifier.weight(1f), color = Am.OnDark, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Box(Modifier.size(36.dp).clickable(onClick = onClose), Alignment.Center) {
                    Icon(ChromeIcons.CloseThick, stringResource(R.string.action_close), Modifier.size(20.dp), tint = Am.OnDark)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(R.string.video_library_videos, R.string.video_library_scene_packs, R.string.video_library_overlays).forEachIndexed { i, label ->
                    Box(
                        Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(18.dp))
                            .background(if (tab == i) Am.Accent else Am.Well)
                            .clickable { tab = i; query = ""; site = null; results = emptyList() },
                        Alignment.Center,
                    ) { Text(stringResource(label), color = if (tab == i) Am.OnAccent else Am.OnDark, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(10.dp)).background(Am.Well).padding(horizontal = 10.dp), Alignment.CenterStart) {
                    BasicTextField(
                        query, { query = it }, singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(color = Am.OnDark, fontSize = 14.sp),
                        decorationBox = { field ->
                            if (query.isEmpty()) Text(stringResource(R.string.video_library_search), color = Am.OnDarkDim, fontSize = 14.sp)
                            field()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (tab < 2) Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LibraryChip(stringResource(R.string.video_library_relevance), order == VideoLibrary.Order.Relevance) { order = VideoLibrary.Order.Relevance }
                LibraryChip(stringResource(R.string.video_library_newest), order == VideoLibrary.Order.Date) { order = VideoLibrary.Order.Date }
            }
            if (tab == 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LibraryChip(stringResource(R.string.video_library_all_sites), site == null) { site = null }
                VideoLibrary.SceneSites.forEach { s -> LibraryChip(s.label, site == s) { site = s } }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    loading -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), color = Am.Accent)
                    problem != null -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(problem!!, color = Am.OnDark, fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center)
                    }
                    tab == 1 && site != null && site?.host !in setOf("sakugabooru.com", "pinterest.com") -> Column(
                        Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(site!!.label, color = Am.OnDark, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.video_library_site_hint), Modifier.padding(top = 6.dp), color = Am.OnDarkDim, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
                        Box(Modifier.padding(top = 10.dp).height(36.dp).clip(RoundedCornerShape(18.dp)).background(Am.Accent)
                            .clickable { runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(site!!.open))) } }.padding(horizontal = 18.dp), Alignment.Center) {
                            Text(stringResource(R.string.video_library_open_site), color = Am.OnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    results.isEmpty() -> Text(
                        stringResource(if (query.isBlank()) R.string.video_library_start else R.string.video_library_none),
                        Modifier.align(Alignment.Center).padding(24.dp), color = Am.OnDarkDim, fontSize = 14.sp, textAlign = TextAlign.Center,
                    )
                    else -> LazyVerticalGrid(GridCells.Adaptive(if (results.any { it.site == "Pinterest" }) 130.dp else 118.dp), Modifier.fillMaxSize().padding(8.dp)) {
                        items(results, key = { it.site + it.id + it.page }) { hit ->
                            if (hit.site == "Pinterest") PinterestCard(hit) { picked = hit } else VideoCard(hit) { picked = hit }
                        }
                        if (canMore) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                            Box(
                                Modifier.fillMaxWidth().padding(6.dp).height(44.dp).clip(RoundedCornerShape(10.dp)).background(Am.Well)
                                    .clickable(enabled = !loadingMore) { loadMore() },
                                Alignment.Center,
                            ) {
                                if (loadingMore) CircularProgressIndicator(Modifier.size(18.dp), color = Am.Accent)
                                else Text(stringResource(R.string.video_library_more), color = Am.OnDark, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }

    picked?.let { hit ->
        Dialog({ if (importing == null) picked = null }, DialogProperties(usePlatformDefaultWidth = false)) {
            Column(Modifier.fillMaxSize().background(Am.SheetBg)) {
                Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(hit.site, Modifier.weight(1f), color = Am.Navy, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Box(Modifier.size(36.dp).clickable(enabled = importing == null) { picked = null }, Alignment.Center) {
                        Icon(ChromeIcons.CloseThick, stringResource(R.string.action_close), Modifier.size(20.dp), tint = Am.Navy)
                    }
                }
                Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)) {
                    if (hit.stream != null) VideoPreview(hit.stream, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)))
                    else NetworkThumb(hit.thumbnail, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(Color.Black))
                    Text(hit.title, Modifier.padding(top = 10.dp), color = Am.Navy, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(hit.author.takeIf { it.isNotBlank() }, hit.site, formatDuration(hit.durationMs).takeIf { it.isNotBlank() }).joinToString(" · "),
                        Modifier.padding(top = 4.dp), color = Am.HomeDim, fontSize = 13.sp,
                    )
                    if (importProblem != null) Text(importProblem!!, Modifier.padding(top = 8.dp), color = Am.Accent, fontSize = 13.sp)
                }
                Column(Modifier.fillMaxWidth().background(Am.Card).padding(16.dp)) {
                    if (importing == hit) {
                        LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)), color = Am.Accent, trackColor = Am.Navy.copy(alpha = 0.12f))
                        Spacer(Modifier.height(10.dp))
                    }
                    Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.weight(1f).fillMaxSize().clickable(enabled = importing == null) { picked = null }.background(Am.Well, RoundedCornerShape(10.dp)), Alignment.Center) {
                            Text(stringResource(R.string.cancel), color = Am.Navy, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                        Box(Modifier.weight(1f).fillMaxSize().clickable(enabled = importing == null) { addVideo(hit) }.background(Am.Accent, RoundedCornerShape(10.dp)), Alignment.Center) {
                            Text(stringResource(R.string.video_library_import), color = Am.OnAccent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

private fun looksLikeLink(text: String): Boolean =
    text.startsWith("http://") || text.startsWith("https://") || Mega.isLink(text)

private fun formatDuration(ms: Long): String {
    if (ms <= 0) return ""
    val seconds = ms / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

@Composable
private fun LibraryChip(label: String, active: Boolean, onClick: () -> Unit) {
    Box(Modifier.height(30.dp).clip(RoundedCornerShape(15.dp)).background(if (active) Am.Accent else Am.Well).clickable(onClick = onClick).padding(horizontal = 12.dp), Alignment.Center) {
        Text(label, color = if (active) Am.OnAccent else Am.OnDark, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun VideoCard(hit: VideoLibrary.Hit, onClick: () -> Unit) {
    Column(Modifier.padding(4.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Color.Black)) {
            NetworkThumb(hit.thumbnail, Modifier.fillMaxSize())
            if (hit.durationMs > 0) Text(
                formatDuration(hit.durationMs), Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
                color = Color.White, fontSize = 10.sp,
            )
        }
        Text(hit.title, Modifier.padding(top = 4.dp), color = Am.OnDark, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(hit.site, Modifier.padding(top = 1.dp), color = Am.OnDarkDim, fontSize = 10.sp, maxLines = 1)
    }
}

/** Pinterest pins are portrait videos: a tall tile with a play mark. */
@Composable
private fun PinterestCard(hit: VideoLibrary.Hit, onClick: () -> Unit) {
    Box(Modifier.padding(4.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.75f).clip(RoundedCornerShape(10.dp)).background(Color.Black)) {
            NetworkThumb(hit.thumbnail, Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.Center).size(34.dp).clip(RoundedCornerShape(50)).background(Color(0x66000000)), Alignment.Center) {
                Icon(ChromeIcons.Play, null, Modifier.size(18.dp), tint = Color.White)
            }
            Text("Pinterest", Modifier.align(Alignment.BottomStart).padding(6.dp), color = Color.White, fontSize = 10.sp)
        }
    }
}

@Composable
private fun NetworkThumb(url: String?, modifier: Modifier) {
    val image by produceState(if (url != null) Thumbnails[url] else null, url) {
        if (value != null || url == null) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val connection = URL(url).openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = 10_000
                    connection.readTimeout = 10_000
                    connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
                    if (connection.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
                    val bytes = connection.inputStream.use { input ->
                        val buffer = java.io.ByteArrayOutputStream()
                        val chunk = ByteArray(16 * 1024)
                        while (buffer.size() < 4 shl 20) {
                            val read = input.read(chunk)
                            if (read <= 0) break
                            buffer.write(chunk, 0, read)
                        }
                        buffer.toByteArray()
                    }
                    app.absentmotion.platform.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                } finally {
                    connection.disconnect()
                }
            }.getOrNull()
        }.also { if (Thumbnails.size < 300) Thumbnails[url] = it }
    }
    if (image != null) Image(image!!, null, modifier, contentScale = ContentScale.Crop)
    else Box(modifier.background(Am.Well))
}

/** Plays a direct video URL in the platform player, muted and looping. */
@Composable
private fun VideoPreview(url: String, modifier: Modifier) {
    AndroidView(
        factory = { context ->
            android.widget.VideoView(context).apply {
                setVideoURI(Uri.parse(url))
                setOnPreparedListener { it.isLooping = true; it.setVolume(0f, 0f); start() }
            }
        },
        modifier = modifier,
        onRelease = { it.stopPlayback() },
    )
}
