package ru.health360.app.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import kotlin.math.abs

/** Local preflight: conservative image-quality checks, not a document/identity classifier. */
internal object LabPhotoPrivacy {
    data class Quality(val warnings: List<String>,val unusable:Boolean)

    fun decode(context:Context,uri:Uri):Bitmap {
        require(uri.scheme=="content")
        val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        requireNotNull(context.contentResolver.openInputStream(uri)).use{BitmapFactory.decodeStream(it,null,bounds)}
        require(bounds.outWidth>0 && bounds.outHeight>0){"Не удалось открыть изображение"}
        var sample=1
        while(maxOf(bounds.outWidth,bounds.outHeight)/sample>3200)sample*=2
        val options=BitmapFactory.Options().apply{inSampleSize=sample;inPreferredConfig=Bitmap.Config.ARGB_8888}
        val bitmap=requireNotNull(context.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,options)})
        try {
            val orientation=runCatching {
                context.contentResolver.openInputStream(uri)?.use{
                    ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION,1)
                } ?: 1
            }.getOrDefault(1)
            val rotated=OcrOrientation.correct(bitmap,orientation)
            if(rotated!==bitmap)bitmap.recycle()
            return rotated
        } catch(e:Throwable){bitmap.recycle();throw e}
    }

    /** Detect presence only, never identity. Null means the local check failed. */
    fun facePresent(bitmap: Bitmap): Boolean? {
        return try {
            val scale = minOf(1f, 1600f / maxOf(bitmap.width, bitmap.height))
            val width = ((bitmap.width * scale).toInt().coerceAtLeast(2) / 2) * 2
            val height = (bitmap.height * scale).toInt().coerceAtLeast(2)
            val rgb = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
            try {
                android.graphics.Canvas(rgb).drawBitmap(bitmap, null, android.graphics.Rect(0, 0, width, height),
                    android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                val faces = arrayOfNulls<android.media.FaceDetector.Face>(8)
                android.media.FaceDetector(width, height, faces.size).findFaces(rgb, faces) > 0
            } finally { rgb.recycle() }
        } catch (_: Exception) { null }
    }

    /** A positive finding blocks OCR; an unavailable check requires manual review. */
    fun reviewQuality(bitmap: Bitmap): Quality {
        val base = assess(bitmap)
        if (base.unusable) return base
        val faces = applyFaceFinding(base, facePresent(bitmap))
        if (faces.unusable) return faces
        return applyCodeFinding(faces, LabPhotoCodes.present(bitmap))
    }

    internal fun applyCodeFinding(base: Quality, finding: Boolean?): Quality {
        if (base.unusable) return base
        return when (finding) {
            true -> Quality(base.warnings + "На фото найден QR-код или штрихкод. Уберите его из выбранной области или переснимите фото.", true)
            null -> Quality(base.warnings + "Проверка кодов недоступна. Внимательно проверьте фото вручную.", false)
            false -> base
        }
    }

    internal fun applyFaceFinding(base: Quality, finding: Boolean?): Quality {
        if (base.unusable) return base
        return when (finding) {
            true -> Quality(base.warnings + "На фото возможно лицо. Обрежьте лишнее или выберите другое фото.", true)
            null -> Quality(base.warnings + "Проверка лиц недоступна. Внимательно проверьте фото вручную.", false)
            false -> base
        }
    }

    fun crop(source:Bitmap,left:Float,top:Float,right:Float,bottom:Float):Bitmap {
        require(left>=0 && top>=0 && right<=1 && bottom<=1 && right>left && bottom>top)
        val x=(source.width*left).toInt().coerceIn(0,source.width-1)
        val y=(source.height*top).toInt().coerceIn(0,source.height-1)
        val endX=(source.width*right).toInt().coerceIn(x+1,source.width)
        val endY=(source.height*bottom).toInt().coerceIn(y+1,source.height)
        return Bitmap.createBitmap(source,x,y,endX-x,endY-y)
    }

    fun assess(bitmap:Bitmap):Quality {
        val warnings=mutableListOf<String>()
        val tooSmall=minOf(bitmap.width,bitmap.height)<400 || maxOf(bitmap.width,bitmap.height)<800
        if(tooSmall)warnings+="Слишком низкое разрешение для надёжного чтения."
        val scale=minOf(1f,360f/maxOf(bitmap.width,bitmap.height))
        val small=Bitmap.createScaledBitmap(bitmap,(bitmap.width*scale).toInt().coerceAtLeast(1),(bitmap.height*scale).toInt().coerceAtLeast(1),true)
        try {
            val w=small.width;val h=small.height
            val pixels=IntArray(w*h)
            small.getPixels(pixels,0,w,0,0,w,h)
            val histogram=IntArray(256)
            val gray=IntArray(pixels.size){i->
                val p=pixels[i]
                ((Color.red(p)*299+Color.green(p)*587+Color.blue(p)*114)/1000).also{histogram[it]++}
            }
            fun percentile(f:Double):Int {
                var count=0
                val target=(pixels.size*f).toInt().coerceAtLeast(1)
                return histogram.indices.firstOrNull{count+=histogram[it];count>=target}?:255
            }
            // Sparse but legible laboratory tables may contain very little dark ink.
            val contrast=percentile(.99)-percentile(.01)
            val mean=gray.average()
            val veryDark=mean<38
            val nearlyBlank=contrast<12
            var edges=0.0;var n=0
            for(y in 1 until h-1)for(x in 1 until w-1){
                val i=y*w+x
                edges+=abs(gray[i]*4-gray[i-1]-gray[i+1]-gray[i-w]-gray[i+w])
                n++
            }
            if(veryDark)warnings+="Фото слишком тёмное."
            if(nearlyBlank)warnings+="Почти нет различимого текста или контраста."
            if(!nearlyBlank && contrast<45)warnings+="Низкий контраст. Проверьте освещение."
            if(n>0 && edges/n<2.0)warnings+="Возможна нерезкость. Проверьте мелкий текст."
            val multipleDocuments = !tooSmall && !veryDark && !nearlyBlank && LabDocumentRegions.multiple(gray,w,h)
            if(multipleDocuments)warnings+="На фото возможно несколько документов. Оставьте только нужный бланк или переснимите фото."
            return Quality(warnings,tooSmall||veryDark||nearlyBlank||multipleDocuments)
        } finally {if(small!==bitmap)small.recycle()}
    }

    /** Re-encode pixels, never copy original bytes/EXIF. File belongs only to the current session. */
    fun sanitized(context:Context,bitmap:Bitmap):File {
        val directory=File(context.cacheDir,"lab-preview").apply{check(isDirectory||mkdirs())}
        val file=File.createTempFile("lab-", ".jpg",directory)
        try {
            file.outputStream().use{check(bitmap.compress(Bitmap.CompressFormat.JPEG,95,it))}
            check(file.length()>0)
            return file
        } catch(e:Throwable){file.delete();throw e}
    }

    /** A post-OCR warning, not proof that personal details were found or absent. */
    fun sensitiveText(text:String):Boolean {
        val patterns=listOf(
            Regex("""(?<![\p{L}\p{N}_])(?:паспорт|снилс|полис|адрес|телефон|фио|ф\.\s*и\.\s*о\.?|банковская\s+карта|дата\s+рождения|место\s+жительства|номер\s+карты)(?![\p{L}\p{N}_])""",RegexOption.IGNORE_CASE),
            Regex("""\b\d{3}[- ]\d{3}[- ]\d{3}[- ]\d{2}\b"""),
            Regex("""\b(?:\d[ -]?){16}\b"""),
            Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}"""),
            Regex("""(?:\+7|8)[ -]?\(?\d{3}\)?[ -]?\d{3}[ -]?\d{2}[ -]?\d{2}""")
        )
        return patterns.any{it.containsMatchIn(text)}
    }
    data class OcrText(val text: String, val privacyWarning: Boolean)

    /** Do not discard a privacy warning merely because another OCR pass scores higher. */
    fun selectOcrText(candidates: List<String>): OcrText {
        if (candidates.any(::sensitiveText)) return OcrText("", true)
        val selected = candidates.maxByOrNull { text ->
            text.length + text.count { it.isDigit() } * 3 + text.count { it.isLetter() }
        }.orEmpty()
        return OcrText(selected, false)
    }

    fun prune(context:Context) {
        val cutoff=System.currentTimeMillis()-24*60*60_000L
        File(context.cacheDir,"lab-preview").listFiles()?.filter{it.name.startsWith("lab-")&&it.lastModified()<cutoff}?.forEach{it.delete()}
    }
}
