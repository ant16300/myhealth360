package ru.health360.app

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import ru.health360.app.data.PreparedReport
import ru.health360.app.data.ReportFormat

/** Shared full-width report flow; scroll the body, keep dismissal and primary action accessible. */
@Composable
internal fun ReportFlowDialog(title: String, closeLabel: String, onClose: () -> Unit,
    busy: Boolean = false, bottomAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = { if (!busy) onClose() },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false,
            dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets(bottom = 56.dp)))
                .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onClose, enabled = !busy) { Text(closeLabel) }
                }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
                bottomAction?.invoke()
            }
        }
    }
}

@Composable
internal fun ReportReadyDialog(report: PreparedReport, busy:Boolean, onView:()->Unit,
    onShare:()->Unit,onPrint:()->Unit,onSave:()->Unit,onClose:()->Unit) {
    ReportFlowDialog(title = "Отчёт готов", closeLabel = "Готово", onClose = onClose, busy = busy) {
            Card(Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_nav_document), null,
                        tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Отчёт для врача", style = MaterialTheme.typography.titleMedium)
                        Text(report.period)
                        Text("Формат: ${report.format.label}")
                        Text("В отчёте: " + russianQuantity(R.plurals.events, report.events))
                        report.pages?.let { Text(russianQuantity(R.plurals.pages, it)) }
                    }
                }
            }
            Button(onClick=onView,enabled=!busy,modifier=Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Visibility,null); Spacer(Modifier.width(8.dp)); Text("Посмотреть отчёт")
            }
            OutlinedButton(onClick=onShare,enabled=!busy,modifier=Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Share,null); Spacer(Modifier.width(8.dp)); Text("Отправить")
            }
            OutlinedButton(onClick=onPrint,enabled=!busy,modifier=Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.Print,null); Spacer(Modifier.width(8.dp)); Text(if(report.format==ReportFormat.PDF)"Распечатать" else "Подготовить PDF для печати")
            }
            OutlinedButton(onClick=onSave,enabled=!busy,modifier=Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.FileDownload,null); Spacer(Modifier.width(8.dp)); Text("Сохранить")
            }
            Text("Файл содержит медицинские данные. Передавайте его только доверенному получателю.",style=MaterialTheme.typography.bodySmall)
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun PdfPreview(report: PreparedReport, busy: Boolean, onShare: () -> Unit, onPrint: () -> Unit,
    onSave: () -> Unit, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = { if (!busy) onClose() },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false,
            dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets(bottom = 56.dp)))
                .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Просмотр отчёта", modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onClose, enabled = !busy) { Text("Закрыть") }
                }
                Text("Для увеличения страницы разведите два пальца.", style = MaterialTheme.typography.bodySmall)
                LazyColumn(Modifier.weight(1f).fillMaxWidth().semantics { testTagsAsResourceId = true }
                    .testTag("report-pdf-viewport"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items((0 until (report.pages ?: 0)).toList(), key = { it }) { index ->
                        PdfPreviewPage(report, index)
                    }
                }
                Button(onClick = onShare, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Share, null); Spacer(Modifier.width(8.dp)); Text("Отправить")
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val effectiveWidth = maxWidth.value / maxOf(1f, androidx.compose.ui.platform.LocalDensity.current.fontScale)
                    if (effectiveWidth >= 300f) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onPrint, enabled = !busy, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Outlined.Print, null); Spacer(Modifier.width(6.dp)); Text("Распечатать")
                            }
                            OutlinedButton(onClick = onSave, enabled = !busy, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Outlined.FileDownload, null); Spacer(Modifier.width(6.dp)); Text("Сохранить")
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedButton(onClick = onPrint, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Outlined.Print, null); Spacer(Modifier.width(8.dp)); Text("Распечатать")
                            }
                            OutlinedButton(onClick = onSave, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Outlined.FileDownload, null); Spacer(Modifier.width(8.dp)); Text("Сохранить")
                            }
                        }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Файл содержит медицинские данные. Передавайте его только доверенному получателю.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

// The pinned Compose Foundation version marks the canPan overload experimental.
// Keep the opt-in local to the PDF gesture handler.
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PdfPreviewPage(report:PreparedReport,index:Int) {
    var bitmap by remember(report.file,index){mutableStateOf<Bitmap?>(null)}
    var failed by remember(report.file,index){mutableStateOf(false)}
    var scale by remember(report.file,index){mutableFloatStateOf(1f)}
    var offsetX by remember(report.file,index){mutableFloatStateOf(0f)}
    var offsetY by remember(report.file,index){mutableFloatStateOf(0f)}
    LaunchedEffect(report.file,index) {
        try {
            bitmap=withContext(Dispatchers.IO) {
                PdfRenderer(ParcelFileDescriptor.open(report.file,ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                    renderer.openPage(index).use { page ->
                        val width=1190
                        Bitmap.createBitmap(width,(width.toLong()*page.height/page.width).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888).also {
                            it.eraseColor(android.graphics.Color.WHITE)
                            page.render(it,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        }
                    }
                }
            }
        } catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){failed=true}
    }
    Column {
        Text("Страница ${index+1}",style=MaterialTheme.typography.labelSmall)
        val current=bitmap
        if(current!=null) {
            var viewport by remember(current) { mutableStateOf(IntSize.Zero) }
            val transform = rememberTransformableState { zoom, pan, _ ->
                scale = (scale * zoom).coerceIn(1f, 4f)
                val maxX = viewport.width * (scale - 1f) / 2f
                val maxY = viewport.height * (scale - 1f) / 2f
                offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                offsetY = (offsetY + pan.y).coerceIn(-maxY, maxY)
            }
            Box(Modifier.fillMaxWidth().aspectRatio(current.width.toFloat()/current.height)
                .onSizeChanged { size ->
                    viewport = size
                    val maxX = size.width * (scale - 1f) / 2f
                    val maxY = size.height * (scale - 1f) / 2f
                    offsetX = offsetX.coerceIn(-maxX, maxX)
                    offsetY = offsetY.coerceIn(-maxY, maxY)
                }
                .graphicsLayer { clip=true }
                // At normal size a single-finger drag must scroll the report,
                // not be swallowed by the page. Pinch remains available.
                .transformable(state = transform, canPan = { scale > 1f }, lockRotationOnZoomPan = true)) {
                Image(current.asImageBitmap(),"Страница ${index+1}, масштаб ${(scale * 100).roundToInt()} %",modifier=Modifier.fillMaxSize()
                    .graphicsLayer { scaleX=scale;scaleY=scale;translationX=offsetX;translationY=offsetY })
            }
        } else if(failed) Text("Не удалось открыть страницу. Сохраните или отправьте PDF.")
        else LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}
