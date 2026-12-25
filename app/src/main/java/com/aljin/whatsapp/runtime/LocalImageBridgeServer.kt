package com.aljin.whatsapp.runtime

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.util.Base64
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class LocalImageBridgeServer(private val authToken: String) {
    private var serverSocket: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()

    var port: Int = 0
        private set

    fun start(): Int {
        if (serverSocket != null && !serverSocket!!.isClosed) return port
        val ss = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        serverSocket = ss
        port = ss.localPort
        pool.execute {
            while (!ss.isClosed) {
                try {
                    val client = ss.accept()
                    pool.execute { handleClient(client) }
                } catch (_: Exception) {
                    if (ss.isClosed) break
                }
            }
        }
        return port
    }

    fun stop() {
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            val input = BufferedInputStream(s.getInputStream(), 16384)
            val output = s.getOutputStream()
            val reqLine = readLine(input) ?: return
            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                }
            }
            if (authToken.isNotEmpty() && headers["x-aljin-token"] != authToken) {
                writeJson(output, 401, JSONObject().put("error", "Unauthorized"))
                return
            }
            if (!reqLine.startsWith("POST /internal/img")) {
                writeJson(output, 404, JSONObject().put("error", "Not found"))
                return
            }
            val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
            if (contentLength <= 0 || contentLength > 30 * 1024 * 1024) {
                writeJson(output, 400, JSONObject().put("error", "Invalid content-length"))
                return
            }
            val bodyBytes = readExactly(input, contentLength)
            try {
                val req = JSONObject(String(bodyBytes, Charsets.UTF_8))
                val op = req.optString("op")
                val dataB64 = req.optString("dataBase64", "")
                val params = req.optJSONObject("params") ?: JSONObject()
                val inputBytes = if (dataB64.isNotEmpty()) Base64.decode(dataB64, Base64.DEFAULT) else null
                val resultBytes = processOp(op, inputBytes, params)
                val outB64 = Base64.encodeToString(resultBytes, Base64.NO_WRAP)
                writeJson(output, 200, JSONObject().put("dataBase64", outB64))
            } catch (e: Exception) {
                writeJson(output, 500, JSONObject().put("error", e.message ?: "Image error"))
            }
        }
    }

    private fun processOp(op: String, input: ByteArray?, params: JSONObject): ByteArray {
        if (op == "solidColor") {
            val hex = params.optString("hex", "#00A884")
            val size = params.optInt("size", 320).coerceIn(32, 1024)
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val color = try { Color.parseColor(hex) } catch (_: Exception) { Color.BLACK }
            bmp.eraseColor(color)
            return encodePng(bmp).also { bmp.recycle() }
        }
        val srcBytes = input ?: throw IllegalArgumentException("Empty image input")
        val src = BitmapFactory.decodeByteArray(srcBytes, 0, srcBytes.size)
            ?: throw IllegalArgumentException("Could not decode image")

        return try {
            when (op) {
                "resizeSquare" -> {
                    val size = params.optInt("size", 640).coerceIn(64, 2048)
                    val q = params.optInt("quality", 90).coerceIn(10, 100)
                    val out = coverSquare(src, size)
                    encodeJpeg(out, q).also { if (out !== src) out.recycle() }
                }
                "containSquare" -> {
                    val size = params.optInt("size", 640).coerceIn(64, 2048)
                    val bg = if (params.optString("background") == "white") Color.WHITE else Color.BLACK
                    val q = params.optInt("quality", 92).coerceIn(10, 100)
                    val out = containSquare(src, size, bg)
                    encodeJpeg(out, q).also { out.recycle() }
                }
                "fitInside" -> {
                    val maxSide = params.optInt("maxSide", 1280).coerceIn(64, 4096)
                    val q = params.optInt("quality", 92).coerceIn(10, 100)
                    val out = fitInside(src, maxSide)
                    encodeJpeg(out, q).also { if (out !== src) out.recycle() }
                }
                "toJpeg" -> {
                    val maxSide = params.optInt("maxSide", 1700).coerceIn(64, 4096)
                    val q = params.optInt("quality", 88).coerceIn(10, 100)
                    val fitted = fitInside(src, maxSide)
                    val flat = Bitmap.createBitmap(fitted.width, fitted.height, Bitmap.Config.ARGB_8888)
                    val c = Canvas(flat)
                    c.drawColor(Color.WHITE)
                    c.drawBitmap(fitted, 0f, 0f, null)
                    if (fitted !== src) fitted.recycle()
                    encodeJpeg(flat, q).also { flat.recycle() }
                }
                "toSticker" -> {
                    val crop = params.optBoolean("crop", false)
                    val out = if (crop) coverSquare(src, 512) else containSquare(src, 512, Color.TRANSPARENT)
                    encodeWebpUnderCap(out, 95 * 1024).also { if (out !== src) out.recycle() }
                }
                "circleSticker" -> {
                    val sq = coverSquare(src, 512)
                    val out = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
                    val c = Canvas(out)
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                    val path = Path().apply { addCircle(256f, 256f, 256f, Path.Direction.CW) }
                    c.clipPath(path)
                    c.drawBitmap(sq, 0f, 0f, paint)
                    if (sq !== src) sq.recycle()
                    encodeWebpUnderCap(out, 95 * 1024).also { out.recycle() }
                }
                "greyscaleImage" -> {
                    val fitted = fitInside(src, 1600)
                    val out = Bitmap.createBitmap(fitted.width, fitted.height, Bitmap.Config.ARGB_8888)
                    val c = Canvas(out)
                    val cm = ColorMatrix().apply { setSaturation(0f) }
                    val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
                    c.drawBitmap(fitted, 0f, 0f, paint)
                    if (fitted !== src) fitted.recycle()
                    encodeJpeg(out, 85).also { out.recycle() }
                }
                "pixelateImage" -> {
                    val block = params.optInt("block", 12).coerceIn(2, 64)
                    val fitted = fitInside(src, 1200)
                    val sw = max(1, fitted.width / block)
                    val sh = max(1, fitted.height / block)
                    val tiny = Bitmap.createScaledBitmap(fitted, sw, sh, false)
                    val out = Bitmap.createScaledBitmap(tiny, fitted.width, fitted.height, false)
                    tiny.recycle()
                    if (fitted !== src) fitted.recycle()
                    encodeJpeg(out, 85).also { out.recycle() }
                }
                "blurImage" -> {
                    val sigma = params.optDouble("sigma", 8.0).coerceIn(1.0, 50.0)
                    val fitted = fitInside(src, 1600)
                    val factor = (sigma / 2.5).coerceIn(2.0, 24.0)
                    val bw = max(1, (fitted.width / factor).roundToInt())
                    val bh = max(1, (fitted.height / factor).roundToInt())
                    val small = Bitmap.createScaledBitmap(fitted, bw, bh, true)
                    val blurred = Bitmap.createScaledBitmap(small, fitted.width, fitted.height, true)
                    small.recycle()
                    if (fitted !== src) fitted.recycle()
                    encodeJpeg(blurred, 85).also { blurred.recycle() }
                }
                "sharpenImage" -> {
                    val fitted = fitInside(src, 1600)
                    val out = Bitmap.createBitmap(fitted.width, fitted.height, Bitmap.Config.ARGB_8888)
                    val c = Canvas(out)
                    val contrast = 1.18f
                    val translate = (-0.5f * contrast + 0.5f) * 255f
                    val cm = ColorMatrix(
                        floatArrayOf(
                            contrast, 0f, 0f, 0f, translate,
                            0f, contrast, 0f, 0f, translate,
                            0f, 0f, contrast, 0f, translate,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                    val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
                    c.drawBitmap(fitted, 0f, 0f, paint)
                    if (fitted !== src) fitted.recycle()
                    encodeJpeg(out, 92).also { out.recycle() }
                }
                else -> throw IllegalArgumentException("Unsupported image op: $op")
            }
        } finally {
            src.recycle()
        }
    }

    private fun coverSquare(src: Bitmap, size: Int): Bitmap {
        val scale = max(size.toFloat() / src.width, size.toFloat() / src.height)
        val w = (src.width * scale).roundToInt()
        val h = (src.height * scale).roundToInt()
        val scaled = Bitmap.createScaledBitmap(src, w, h, true)
        val x = max(0, (w - size) / 2)
        val y = max(0, (h - size) / 2)
        val cropped = Bitmap.createBitmap(scaled, x, y, min(size, w - x), min(size, h - y))
        if (scaled !== src && scaled !== cropped) scaled.recycle()
        return cropped
    }

    private fun containSquare(src: Bitmap, size: Int, bgColor: Int): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        if (bgColor != Color.TRANSPARENT) c.drawColor(bgColor)
        val scale = min(size.toFloat() / src.width, size.toFloat() / src.height)
        val dw = src.width * scale
        val dh = src.height * scale
        val left = (size - dw) / 2f
        val top = (size - dh) / 2f
        val dst = RectF(left, top, left + dw, top + dh)
        c.drawBitmap(src, Rect(0, 0, src.width, src.height), dst, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    private fun fitInside(src: Bitmap, maxSide: Int): Bitmap {
        val longest = max(src.width, src.height)
        if (longest <= maxSide) return src
        val scale = maxSide.toFloat() / longest
        val w = max(1, (src.width * scale).roundToInt())
        val h = max(1, (src.height * scale).roundToInt())
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    private fun encodeJpeg(bmp: Bitmap, quality: Int): ByteArray {
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        return baos.toByteArray()
    }

    private fun encodePng(bmp: Bitmap): ByteArray {
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
        return baos.toByteArray()
    }

    private fun encodeWebpUnderCap(bmp: Bitmap, maxBytes: Int): ByteArray {
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        var last = ByteArray(0)
        for (q in intArrayOf(80, 60, 40, 25, 15)) {
            val baos = ByteArrayOutputStream()
            bmp.compress(format, q, baos)
            last = baos.toByteArray()
            if (last.size <= maxBytes) return last
        }
        return last
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) sb.append(b.toChar())
        }
        return sb.toString()
    }

    private fun readExactly(input: InputStream, len: Int): ByteArray {
        val buf = ByteArray(len)
        var off = 0
        while (off < len) {
            val r = input.read(buf, off, len - off)
            if (r < 0) break
            off += r
        }
        return buf
    }

    private fun writeJson(output: OutputStream, code: Int, json: JSONObject) {
        val body = json.toString().toByteArray(Charsets.UTF_8)
        val statusText = when (code) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            else -> "Internal Server Error"
        }
        val header = "HTTP/1.1 $code $statusText\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.US_ASCII))
        output.write(body)
        output.flush()
    }
}
