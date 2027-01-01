package com.example.va.perception

import android.graphics.BitmapFactory
import com.example.va.device.UiBounds
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

class OcrProcessor {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun recognize(path: String): List<OcrHit> = withContext(Dispatchers.IO) {
        val bitmap = BitmapFactory.decodeFile(path) ?: return@withContext emptyList()
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val text = suspendCancellableCoroutine { continuation ->
                recognizer.process(image)
                    .addOnSuccessListener { continuation.resume(it) }
                    .addOnFailureListener { continuation.resumeWithException(it) }
            }
            text.textBlocks.flatMap { block ->
                block.lines.mapNotNull { line ->
                    val box = line.boundingBox ?: return@mapNotNull null
                    OcrHit(
                        text = line.text,
                        bounds = UiBounds(box.left, box.top, box.right, box.bottom),
                    )
                }
            }
        } finally {
            bitmap.recycle()
        }
    }
}
