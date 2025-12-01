package com.example.emotionapp

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import java.io.File
import java.io.IOException

// --- API Service ---
interface ApiService {
    @Multipart
    @POST("analyze")
    suspend fun analyzeAudio(@Part file: MultipartBody.Part): EmotionResponse
}

data class EmotionResponse(val emotion: String, val confidence: Float)

object RetrofitClient {
    // 10.0.2.2 is the special IP for the Android Emulator to access localhost
    // If using a physical device, change this to your PC's local IP (e.g., 192.168.x.x)
    private const val BASE_URL = "http://192.168.50.234:8000/" 

    val apiService: ApiService by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(ApiService::class.java)
    }
}

// --- Audio Recorder (WAV) ---
class AudioRecorder(private val context: Context) {
    private var recorder: android.media.AudioRecord? = null
    private var isRecording = false
    private var recordingThread: Thread? = null
    private var outputFile: File? = null
    @Volatile private var lastAmplitude = 0

    private val SAMPLE_RATE = 16000
    private val CHANNEL_CONFIG = android.media.AudioFormat.CHANNEL_IN_MONO
    private val AUDIO_FORMAT = android.media.AudioFormat.ENCODING_PCM_16BIT
    private val BUFFER_SIZE = android.media.AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG, AUDIO_FORMAT)

    fun getMaxAmplitude(): Int {
        return lastAmplitude
    }

    fun startRecording(): File? {
        outputFile = File(context.cacheDir, "audio_record.wav")
        if (androidx.core.app.ActivityCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        
        recorder = android.media.AudioRecord(
            android.media.MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            CHANNEL_CONFIG,
            AUDIO_FORMAT,
            BUFFER_SIZE
        )

        recorder?.startRecording()
        isRecording = true

        recordingThread = Thread {
            writeAudioDataToFile()
        }
        recordingThread?.start()

        return outputFile
    }

    fun stopRecording() {
        if (isRecording) {
            isRecording = false
            recorder?.stop()
            recorder?.release()
            recorder = null
            recordingThread = null
            lastAmplitude = 0
        }
    }

    private fun writeAudioDataToFile() {
        val shortBuffer = ShortArray(BUFFER_SIZE / 2)
        val fileOutputStream = java.io.FileOutputStream(outputFile)
        val bufferedOutputStream = java.io.BufferedOutputStream(fileOutputStream)
        val dataOutputStream = java.io.DataOutputStream(bufferedOutputStream)

        val totalAudioLen: Long = 0
        val totalDataLen: Long = totalAudioLen + 36
        val longSampleRate = SAMPLE_RATE.toLong()
        val channels = 1
        val byteRate = (SAMPLE_RATE * 16 * channels / 8).toLong()

        // Write placeholder header
        writeWavHeader(dataOutputStream, totalAudioLen, totalDataLen, longSampleRate, channels, byteRate)

        try {
            while (isRecording) {
                val readShorts = recorder?.read(shortBuffer, 0, shortBuffer.size) ?: 0
                if (readShorts > 0) {
                    // Calculate amplitude
                    var maxAmp = 0
                    for (i in 0 until readShorts) {
                        val absSample = Math.abs(shortBuffer[i].toInt())
                        if (absSample > maxAmp) {
                            maxAmp = absSample
                        }
                    }
                    lastAmplitude = maxAmp
                    // Log every few frames to avoid spam, or just log maxAmp
                    // if (maxAmp > 0) Log.d("AudioRecorder", "Amplitude: $maxAmp")

                    // Convert short array to byte array for writing
                    val byteBuffer = ByteArray(readShorts * 2)
                    for (i in 0 until readShorts) {
                        byteBuffer[i * 2] = (shortBuffer[i].toInt() and 0x00FF).toByte()
                        byteBuffer[i * 2 + 1] = (shortBuffer[i].toInt() shr 8).toByte()
                    }
                    dataOutputStream.write(byteBuffer, 0, readShorts * 2)
                } else {
                    // If read fails or returns 0, reset amplitude to prevent "stuck" visualizer
                    lastAmplitude = 0
                    if (readShorts < 0) {
                        Log.e("AudioRecorder", "AudioRecord read error: $readShorts")
                    }
                }
            }
        } catch (e: IOException) {
            Log.e("AudioRecorder", "Error writing audio", e)
            e.printStackTrace()
            lastAmplitude = 0 // Reset on exception
        }

        try {
            // Update header with correct lengths
            val audioLength = outputFile?.length()?.minus(44) ?: 0
            val dataLength = audioLength + 36
            
            val randomAccessFile = java.io.RandomAccessFile(outputFile, "rw")
            randomAccessFile.seek(4) // Write ChunkSize
            randomAccessFile.write(intToByteArray(dataLength.toInt()), 0, 4)
            
            randomAccessFile.seek(40) // Write Subchunk2Size
            randomAccessFile.write(intToByteArray(audioLength.toInt()), 0, 4)
            
            randomAccessFile.close()
            dataOutputStream.close()
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    private fun writeWavHeader(
        out: java.io.DataOutputStream,
        totalAudioLen: Long,
        totalDataLen: Long,
        longSampleRate: Long,
        channels: Int,
        byteRate: Long
    ) {
        val header = ByteArray(44)
        
        header[0] = 'R'.code.toByte() // RIFF/WAVE header
        header[1] = 'I'.code.toByte()
        header[2] = 'F'.code.toByte()
        header[3] = 'F'.code.toByte()
        
        // (4-7) Total Data Length (Placeholder)
        
        header[8] = 'W'.code.toByte()
        header[9] = 'A'.code.toByte()
        header[10] = 'V'.code.toByte()
        header[11] = 'E'.code.toByte()
        
        header[12] = 'f'.code.toByte() // 'fmt ' chunk
        header[13] = 'm'.code.toByte()
        header[14] = 't'.code.toByte()
        header[15] = ' '.code.toByte()
        
        header[16] = 16 // 4 bytes: size of 'fmt ' chunk
        header[17] = 0
        header[18] = 0
        header[19] = 0
        
        header[20] = 1 // format = 1 (PCM)
        header[21] = 0
        
        header[22] = channels.toByte()
        header[23] = 0
        
        header[24] = (longSampleRate and 0xff).toByte()
        header[25] = ((longSampleRate shr 8) and 0xff).toByte()
        header[26] = ((longSampleRate shr 16) and 0xff).toByte()
        header[27] = ((longSampleRate shr 24) and 0xff).toByte()
        
        header[28] = (byteRate and 0xff).toByte()
        header[29] = ((byteRate shr 8) and 0xff).toByte()
        header[30] = ((byteRate shr 16) and 0xff).toByte()
        header[31] = ((byteRate shr 24) and 0xff).toByte()
        
        header[32] = (channels * 16 / 8).toByte() // block align
        header[33] = 0
        
        header[34] = 16 // bits per sample
        header[35] = 0
        
        header[36] = 'd'.code.toByte()
        header[37] = 'a'.code.toByte()
        header[38] = 't'.code.toByte()
        header[39] = 'a'.code.toByte()
        
        // (40-43) Audio Data Length (Placeholder)

        out.write(header, 0, 44)
    }
    
    private fun intToByteArray(data: Int): ByteArray {
        return byteArrayOf(
            (data and 0xff).toByte(),
            ((data shr 8) and 0xff).toByte(),
            ((data shr 16) and 0xff).toByte(),
            ((data shr 24) and 0xff).toByte()
        )
    }
}

// --- UI ---
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            EmotionAppTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainScreen()
                }
            }
        }
    }
}

@Composable
fun AudioVisualizer(amplitude: Int, isRecording: Boolean) {
    val brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
        colors = listOf(
            androidx.compose.ui.graphics.Color(0xFF00E5FF), // Cyan
            androidx.compose.ui.graphics.Color(0xFF2979FF), // Blue
            androidx.compose.ui.graphics.Color(0xFF651FFF), // Deep Purple
            androidx.compose.ui.graphics.Color(0xFFFF1744)  // Red
        )
    )

    // Animate a phase value to drive the independent movement of bars
    val infiniteTransition = androidx.compose.animation.core.rememberInfiniteTransition(label = "visualizer")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 2f * Math.PI.toFloat(),
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(2000, easing = androidx.compose.animation.core.LinearEasing),
            repeatMode = androidx.compose.animation.core.RepeatMode.Restart
        ),
        label = "phase"
    )

    androidx.compose.foundation.Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(120.dp)
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.05f), shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
            .padding(4.dp)
            .clipToBounds()
    ) {
        val count = 30 // Number of bars
        val barWidth = size.width / count
        val gap = barWidth * 0.3f
        val effectiveBarWidth = barWidth - gap
        val centerY = size.height / 2f

        // Normalize amplitude (0-32767)
        // Use a larger divisor to prevent clipping at normal speech volumes
        // 20000f allows dynamic range up to loud speech
        val normalized = (amplitude / 20000f).coerceIn(0f, 1f)
        
        // Draw mirrored bars
        for (i in 0 until count) {
            // Create a symmetrical shape: higher in the middle, lower at edges
            val distanceFromCenter = Math.abs(i - count / 2f)
            val shapeFactor = 1f - (distanceFromCenter / (count / 2f)) // 1.0 at center, 0.0 at edges
            
            // Independent movement simulation:
            // Each bar has a different "speed" and "offset" based on its index.
            // We combine two sine waves to make it look less regular.
            val speed1 = 1.0f + (i % 3) * 0.5f
            val speed2 = 0.5f + (i % 5) * 0.3f
            
            val x = i * barWidth + barWidth / 2

            // Calculate dynamic height based on amplitude, shape, and phase
            // We modulate the height with a sine wave to simulate independent movement
            val wave = Math.sin(phase.toDouble() * speed1 + i).toFloat()
            val barHeight = (normalized * size.height * shapeFactor * (0.8f + 0.2f * wave)).coerceAtLeast(4f)

            drawLine(
                brush = brush,
                start = androidx.compose.ui.geometry.Offset(x, centerY - barHeight / 2),
                end = androidx.compose.ui.geometry.Offset(x, centerY + barHeight / 2),
                strokeWidth = effectiveBarWidth,
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
        }
    }
}

@Composable
fun MainScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isRecording by remember { mutableStateOf(false) }
    var emotionResult by remember { mutableStateOf("Press Record to start") }
    var confidenceResult by remember { mutableStateOf("") }
    
    val recorder = remember { AudioRecorder(context) }
    var recordedFile by remember { mutableStateOf<File?>(null) }
    
    // Visualizer state
    var currentAmplitude by remember { mutableStateOf(0) }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            while (isRecording) {
                val targetAmp = recorder.getMaxAmplitude()
                // Smooth decay, instant rise
                if (targetAmp > currentAmplitude) {
                    currentAmplitude = targetAmp
                } else {
                    currentAmplitude = (currentAmplitude * 0.8f).toInt()
                }
                kotlinx.coroutines.delay(30) // 30fps approx
            }
        } else {
             while (currentAmplitude > 0) {
                 currentAmplitude = (currentAmplitude * 0.8f).toInt()
                 kotlinx.coroutines.delay(30)
             }
        }
    }

    // Permission launcher
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            // Permission granted
        } else {
            emotionResult = "Microphone permission denied"
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(text = emotionResult, style = MaterialTheme.typography.headlineMedium)
        if (confidenceResult.isNotEmpty()) {
            Text(text = "Confidence: $confidenceResult", style = MaterialTheme.typography.bodyLarge)
        }
        
        Spacer(modifier = Modifier.height(32.dp))
        
        // Visualizer
        AudioVisualizer(amplitude = currentAmplitude, isRecording = isRecording)

        Spacer(modifier = Modifier.height(32.dp))

        Button(
            onClick = {
                if (androidx.core.app.ActivityCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                } else {
                    if (isRecording) {
                        // Stop Recording
                        recorder.stopRecording()
                        isRecording = false
                        emotionResult = "Analyzing..."
                        
                        // Upload
                        recordedFile?.let { file ->
                            scope.launch {
                                try {
                                    val requestFile = file.asRequestBody("audio/wav".toMediaTypeOrNull())
                                    val body = MultipartBody.Part.createFormData("file", file.name, requestFile)
                                    val response = RetrofitClient.apiService.analyzeAudio(body)
                                    emotionResult = "Emotion: ${response.emotion}"
                                    confidenceResult = String.format("%.2f", response.confidence)
                                } catch (e: Exception) {
                                    emotionResult = "Error: ${e.message}"
                                    Log.e("API", "Error", e)
                                }
                            }
                        }
                    } else {
                        // Start Recording
                        recordedFile = recorder.startRecording()
                        if (recordedFile != null) {
                            isRecording = true
                            emotionResult = "Recording..."
                            confidenceResult = ""
                        } else {
                            emotionResult = "Failed to start recording"
                        }
                    }
                }
            }
        ) {
            Text(if (isRecording) "Stop Recording" else "Start Recording")
        }
    }
}

@Composable
fun EmotionAppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(),
        content = content
    )
}
