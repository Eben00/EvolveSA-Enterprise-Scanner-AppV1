package com.evolvesa.scanner.camera

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.evolvesa.scanner.model.CardDetectionResult
import com.evolvesa.scanner.model.CardType
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.DetectedObject
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.ObjectDetector
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import kotlinx.coroutines.*
import timber.log.Timber
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * CameraX Analyzer for real-time card detection and barcode scanning
 * 
 * Features:
 * - PDF417 barcode detection for driver's licenses
 * - Card boundary detection for alignment guidance
 * - Frame rate limiting for performance
 * - Multi-format support
 */
class CardAnalyzer(
    private val onBarcodeDetected: (Barcode, CardType) -> Unit,
    private val onCardDetected: (CardDetectionResult) -> Unit,
    private val onError: (Exception) -> Unit,
    private val coroutineScope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
) : ImageAnalysis.Analyzer {

    private val barcodeScanner: BarcodeScanner = BarcodeScanning.getClient()
    private val objectDetector: ObjectDetector

    private var lastAnalyzedTimestamp = 0L
    private val analysisIntervalMs = 150L // Analyze every 150ms (~6-7 FPS)

    // Card aspect ratios (width/height)
    private val LICENSE_CARD_RATIO = 1.586 // ID-1 format (85.60mm × 53.98mm)
    private val VEHICLE_DISK_RATIO = 1.0   // Circular/oval disk
    private val RATIO_TOLERANCE = 0.2

    init {
        val options = ObjectDetectorOptions.Builder()
            .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
            .enableClassification()
            .build()
        objectDetector = ObjectDetection.getClient(options)
    }

    @SuppressLint("UnsafeOptInUsageError")
    override fun analyze(imageProxy: ImageProxy) {
        val currentTimestamp = System.currentTimeMillis()

        // Throttle analysis rate
        if (currentTimestamp - lastAnalyzedTimestamp < analysisIntervalMs) {
            imageProxy.close()
            return
        }
        lastAnalyzedTimestamp = currentTimestamp

        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }

        val rotationDegrees = imageProxy.imageInfo.rotationDegrees
        val image = InputImage.fromMediaImage(mediaImage, rotationDegrees)

        coroutineScope.launch {
            try {
                // Parallel processing
                val barcodeDeferred = async { detectBarcodes(image) }
                val cardDeferred = async { detectCardBoundary(image, imageProxy) }

                val barcodes = barcodeDeferred.await()
                val cardResult = cardDeferred.await()

                // Process results
                withContext(Dispatchers.Main) {
                    processResults(barcodes, cardResult)
                }
            } catch (e: Exception) {
                Timber.e(e, "Analysis error")
                withContext(Dispatchers.Main) {
                    onError(e)
                }
            } finally {
                imageProxy.close()
            }
        }
    }

    private suspend fun detectBarcodes(image: InputImage): List<Barcode> = 
        suspendCancellableCoroutine { continuation ->
            barcodeScanner.process(image)
                .addOnSuccessListener { barcodes ->
                    continuation.resume(barcodes, null)
                }
                .addOnFailureListener { e ->
                    continuation.resume(emptyList(), null)
                }
        }

    private suspend fun detectCardBoundary(image: InputImage, imageProxy: ImageProxy): CardDetectionResult =
        suspendCancellableCoroutine { continuation ->
            objectDetector.process(image)
                .addOnSuccessListener { objects ->
                    val cardResult = findCardObject(objects, imageProxy)
                    continuation.resume(cardResult, null)
                }
                .addOnFailureListener { e ->
                    continuation.resume(CardDetectionResult(detected = false), null)
                }
        }

    private fun findCardObject(objects: List<DetectedObject>, imageProxy: ImageProxy): CardDetectionResult {
        if (objects.isEmpty()) return CardDetectionResult(detected = false)

        val imageWidth = imageProxy.width.toFloat()
        val imageHeight = imageProxy.height.toFloat()
        val imageCenterX = imageWidth / 2
        val imageCenterY = imageHeight / 2

        // Find best card candidate
        var bestCard: DetectedObject? = null
        var bestScore = Float.MIN_VALUE

        for (obj in objects) {
            val box = obj.boundingBox
            val boxCenterX = box.centerX().toFloat()
            val boxCenterY = box.centerY().toFloat()

            // Calculate distance from center (prefer centered objects)
            val distanceFromCenter = kotlin.math.hypot(
                (boxCenterX - imageCenterX).toDouble(),
                (boxCenterY - imageCenterY).toDouble()
            )

            // Calculate aspect ratio
            val ratio = box.width().toFloat() / box.height().toFloat()

            // Check if ratio matches known card types
            val licenseMatch = abs(ratio - LICENSE_CARD_RATIO) < RATIO_TOLERANCE
            val diskMatch = ratio > 0.8 && ratio < 1.2 // Roughly square/circular

            // Score based on: size, centrality, and aspect ratio match
            val sizeScore = (box.width() * box.height()) / (imageWidth * imageHeight)
            val centerScore = 1.0 - (distanceFromCenter / kotlin.math.hypot(imageWidth.toDouble(), imageHeight.toDouble()))
            val ratioScore = if (licenseMatch) 1.0f else if (diskMatch) 0.7f else 0.3f

            val totalScore = (sizeScore * 0.4f + centerScore.toFloat() * 0.3f + ratioScore * 0.3f)

            if (totalScore > bestScore && sizeScore > 0.05) { // Must be at least 5% of frame
                bestScore = totalScore
                bestCard = obj
            }
        }

        return if (bestCard != null && bestScore > 0.3f) {
            val ratio = bestCard.boundingBox.width().toFloat() / bestCard.boundingBox.height()
            val cardType = when {
                abs(ratio - LICENSE_CARD_RATIO) < RATIO_TOLERANCE -> CardType.DRIVERS_LICENSE
                ratio > 0.8 && ratio < 1.2 -> CardType.VEHICLE_DISK
                else -> CardType.UNKNOWN
            }

            CardDetectionResult(
                detected = true,
                boundingBox = bestCard.boundingBox,
                corners = detectCorners(bestCard),
                confidence = bestScore,
                cardType = cardType
            )
        } else {
            CardDetectionResult(detected = false)
        }
    }

    private fun detectCorners(detectedObject: DetectedObject): List<android.graphics.PointF> {
        // ML Kit Object Detection doesn't provide corners directly
        // We estimate corners from bounding box
        val box = detectedObject.boundingBox
        return listOf(
            android.graphics.PointF(box.left.toFloat(), box.top.toFloat()),
            android.graphics.PointF(box.right.toFloat(), box.top.toFloat()),
            android.graphics.PointF(box.right.toFloat(), box.bottom.toFloat()),
            android.graphics.PointF(box.left.toFloat(), box.bottom.toFloat())
        )
    }

    private fun processResults(barcodes: List<Barcode>, cardResult: CardDetectionResult) {
        // Report card detection
        onCardDetected(cardResult)

        // Process barcodes
        for (barcode in barcodes) {
            val valueType = barcode.valueType
            val rawValue = barcode.rawValue ?: continue

            when (barcode.format) {
                Barcode.FORMAT_PDF417 -> {
                    // Likely SA Driver's License
                    if (isLikelySaLicense(rawValue)) {
                        onBarcodeDetected(barcode, CardType.DRIVERS_LICENSE)
                        return // Prioritize license barcodes
                    }
                }
                Barcode.FORMAT_QR_CODE -> {
                    // Could be digital license or other
                    onBarcodeDetected(barcode, CardType.UNKNOWN)
                }
                else -> {
                    // Other formats
                }
            }
        }
    }

    private fun isLikelySaLicense(rawValue: String): Boolean {
        return rawValue.length >= 100 && 
               (rawValue.contains(Regex("\d{13}")) || // Has ID number
                rawValue.uppercase().contains("DRIVING") ||
                rawValue.uppercase().contains("LICENCE"))
    }

    /**
     * Convert ImageProxy to Bitmap for processing
     */
    fun ImageProxy.toBitmap(): Bitmap? {
        val yBuffer = planes[0].buffer // Y
        val uBuffer = planes[1].buffer // U
        val vBuffer = planes[2].buffer // V

        val ySize = yBuffer.remaining()
        val uSize = uBuffer.remaining()
        val vSize = vBuffer.remaining()

        val nv21 = ByteArray(ySize + uSize + vSize)

        yBuffer.get(nv21, 0, ySize)
        vBuffer.get(nv21, ySize, vSize)
        uBuffer.get(nv21, ySize + vSize, uSize)

        val yuvImage = YuvImage(nv21, ImageFormat.NV21, width, height, null)
        val out = ByteArrayOutputStream()
        yuvImage.compressToJpeg(Rect(0, 0, width, height), 100, out)
        val imageBytes = out.toByteArray()
        return android.graphics.BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
    }

    fun shutdown() {
        coroutineScope.cancel()
        barcodeScanner.close()
        objectDetector.close()
    }
}

/**
 * Analyzer for Vehicle Disk OCR
 */
class DiskOcrAnalyzer(
    private val onTextDetected: (String, Rect) -> Unit,
    private val onError: (Exception) -> Unit,
    private val coroutineScope: CoroutineScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
) : ImageAnalysis.Analyzer {

    private var lastAnalyzedTimestamp = 0L
    private val analysisIntervalMs = 300L // Slower for OCR

    @SuppressLint("UnsafeOptInUsageError")
    override fun analyze(imageProxy: ImageProxy) {
        val currentTimestamp = System.currentTimeMillis()
        if (currentTimestamp - lastAnalyzedTimestamp < analysisIntervalMs) {
            imageProxy.close()
            return
        }
        lastAnalyzedTimestamp = currentTimestamp

        val mediaImage = imageProxy.image ?: run {
            imageProxy.close()
            return
        }

        val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)

        // OCR processing would go here using ML Kit Text Recognition
        // For now, we'll pass the image to the callback for processing

        imageProxy.close()
    }

    fun shutdown() {
        coroutineScope.cancel()
    }
}
