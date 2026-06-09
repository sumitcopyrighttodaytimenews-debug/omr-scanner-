package com.example

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Rect
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import java.io.FileOutputStream

object ScannerLogic {
    private const val TAG = "ScannerLogic"

    fun isTessDataAvailable(context: Context): Boolean {
        val tessDir = File(context.filesDir, "tesseract/tessdata")
        val engData = File(tessDir, "eng.traineddata")
        return engData.exists()
    }

    suspend fun downloadTessData(context: Context) = withContext(Dispatchers.IO) {
        try {
            val tessDir = File(context.filesDir, "tesseract/tessdata")
            if (!tessDir.exists()) {
                tessDir.mkdirs()
            }
            val engData = File(tessDir, "eng.traineddata")
            if (engData.exists()) return@withContext true

            val client = OkHttpClient()
            // Using the 'tessdata_fast' repository for smaller download
            val request = Request.Builder()
                .url("https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/main/eng.traineddata")
                .build()

            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val bytes = response.body?.bytes()
                    if (bytes != null) {
                        FileOutputStream(engData).use { output ->
                            output.write(bytes)
                        }
                        Log.d(TAG, "Tessdata downloaded successfully.")
                        return@withContext true
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to download tessdata", e)
        }
        false
    }

    suspend fun processScanning(context: Context, bitmap: Bitmap): ScanResult = withContext(Dispatchers.Default) {
        val initialized = OpenCVLoader.initDebug()
        if (!initialized) {
            return@withContext ScanResult(false, "OpenCV failed to initialize.", bitmap)
        }

        // 1. Convert to OpenCV Mat
        val mat = Mat()
        Utils.bitmapToMat(bitmap, mat)

        // 2. Pre-processing for OMR (Grayscale, Blur, Canny Edge Detection)
        val grayMat = Mat()
        Imgproc.cvtColor(mat, grayMat, Imgproc.COLOR_RGBA2GRAY)
        
        val blurredMat = Mat()
        Imgproc.GaussianBlur(grayMat, blurredMat, Size(5.0, 5.0), 0.0)

        val edgedMat = Mat()
        Imgproc.Canny(blurredMat, edgedMat, 75.0, 200.0)

        // Create a result bitmap to show the extracted or processed image
        val resultBitmap = Bitmap.createBitmap(edgedMat.cols(), edgedMat.rows(), Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(edgedMat, resultBitmap)

        // 3. Optional: Extract Text using Tesseract
        var extractedText = ""
        try {
            if (isTessDataAvailable(context)) {
                val tessApi = TessBaseAPI()
                val dataPath = File(context.filesDir, "tesseract").absolutePath
                if (tessApi.init(dataPath, "eng")) {
                    tessApi.setImage(bitmap) // OR use a cropped region
                    extractedText = tessApi.utF8Text
                    tessApi.end()
                } else {
                    extractedText = "Tesseract init failed."
                }
            } else {
                extractedText = "Tesseract data missing."
            }
        } catch (e: Exception) {
            extractedText = "OCR Error: ${e.message}"
        }

        // Clean up unneeded Mats to prevent memory leak
        mat.release()
        grayMat.release()
        blurredMat.release()
        edgedMat.release()

        ScanResult(true, extractedText, resultBitmap)
    }
}

data class ScanResult(
    val success: Boolean,
    val text: String,
    val processedImage: Bitmap
)
