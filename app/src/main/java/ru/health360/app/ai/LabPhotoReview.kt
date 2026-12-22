package ru.health360.app.ai

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun LabPhotoReview(bitmap:Bitmap,onApprove:(File)->Unit,onManual:()->Unit,onCancel:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var left by rememberSaveable{mutableFloatStateOf(0f)}
    var top by rememberSaveable{mutableFloatStateOf(0f)}
    var right by rememberSaveable{mutableFloatStateOf(1f)}
    var bottom by rememberSaveable{mutableFloatStateOf(1f)}
    var reviewed by remember(bitmap,left,top,right,bottom){mutableStateOf(false)}
    var processing by remember{mutableStateOf(false)}
    var quality by remember(bitmap,left,top,right,bottom){mutableStateOf<LabPhotoPrivacy.Quality?>(null)}
    var error by remember{mutableStateOf(false)}
    LaunchedEffect(bitmap,left,top,right,bottom){
        quality=null
        reviewed=false
        // A failure is not a successful check. Never proceed on a stale crop.
        val l=left;val t=top;val r=right;val b=bottom
        try {
            // Debounce slider changes and interrupt obsolete CPU work on cancellation.
            kotlinx.coroutines.delay(250)
            quality=kotlinx.coroutines.runInterruptible(Dispatchers.Default){
                val cropped=LabPhotoPrivacy.crop(bitmap,l,t,r,b)
                try{LabPhotoPrivacy.reviewQuality(cropped)}finally{if(cropped!==bitmap)cropped.recycle()}
            }
        } catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){
            quality=LabPhotoPrivacy.Quality(listOf("Не удалось проверить фото. Выберите другое или введите вручную."),true)
        }
    }
    AlertDialog(onDismissRequest={if(!processing)onCancel()},title={Text("Проверить фото")},text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Оставьте только один медицинский бланк и нужные результаты. Уберите посторонние документы, лица, ФИО, адреса, номера, QR-коды и штрихкоды.")
            Box(Modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat()/bitmap.height)){
                Image(bitmap.asImageBitmap(),"Фото для проверки",Modifier.fillMaxSize(),contentScale=ContentScale.FillBounds)
                Canvas(Modifier.matchParentSize()){
                    val w=size.width;val h=size.height
                    val shade=Color.Black.copy(alpha=.65f)
                    drawRect(shade,size=Size(w,h*top))
                    drawRect(shade,topLeft=Offset(0f,h*bottom),size=Size(w,h*(1-bottom)))
                    drawRect(shade,topLeft=Offset(0f,h*top),size=Size(w*left,h*(bottom-top)))
                    drawRect(shade,topLeft=Offset(w*right,h*top),size=Size(w*(1-right),h*(bottom-top)))
                }
            }
            Text("Обрезка")
            Text("Слева");Slider(left,{left=it;reviewed=false},valueRange=0f..minOf(.9f,right-.1f),enabled=!processing)
            Text("Сверху");Slider(top,{top=it;reviewed=false},valueRange=0f..minOf(.9f,bottom-.1f),enabled=!processing)
            Text("Справа");Slider(right,{right=it;reviewed=false},valueRange=maxOf(.1f,left+.1f)..1f,enabled=!processing)
            Text("Снизу");Slider(bottom,{bottom=it;reviewed=false},valueRange=maxOf(.1f,top+.1f)..1f,enabled=!processing)
            TextButton(onClick={left=0f;top=0f;right=1f;bottom=1f;reviewed=false},enabled=!processing){Text("Сбросить обрезку")}
            if(quality==null)Text("Проверяю выбранную область…",style=MaterialTheme.typography.bodySmall)
            quality?.warnings?.forEach{Text(it,color=MaterialTheme.colorScheme.error)}
            Text("Автоматическая проверка может пропустить лица, документы, коды и личные данные. Проверьте изображение сами.",style=MaterialTheme.typography.bodySmall)
            Row(verticalAlignment=Alignment.CenterVertically){
                Checkbox(reviewed,{reviewed=it},enabled=!processing && quality?.unusable==false)
                Text("Один бланк, текст читаем, лишних данных нет. Даты и результаты сохранены.")
            }
            if(error)Text("Не удалось подготовить копию. Выберите другое фото или введите вручную.",color=MaterialTheme.colorScheme.error)
            TextButton(onClick=onManual,enabled=!processing){Text("Ввести вручную")}
        }
    },confirmButton={
        TextButton(enabled=reviewed && quality?.unusable==false && !processing,onClick={
            processing=true;error=false
            scope.launch {
                var file:File?=null
                try {
                    // Keep the temporary file reachable for finally even if cancellation
                    // happens while withContext returns to the main dispatcher.
                    withContext(Dispatchers.IO){
                        val cropped=LabPhotoPrivacy.crop(bitmap,left,top,right,bottom)
                        try{file=LabPhotoPrivacy.sanitized(context,cropped)}finally{if(cropped!==bitmap)cropped.recycle()}
                    }
                    onApprove(requireNotNull(file))
                    file=null
                } catch(e:kotlinx.coroutines.CancellationException){throw e}
                catch(_:Exception){error=true}
                finally{file?.delete();processing=false}
            }
        }){Text("Распознать")}
    },dismissButton={TextButton(onClick=onCancel,enabled=!processing){Text("Другое фото")}})
}
