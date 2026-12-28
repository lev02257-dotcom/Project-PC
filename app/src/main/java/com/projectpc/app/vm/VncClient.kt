package com.projectpc.app.vm

import android.graphics.Bitmap
import android.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Socket

class VncClient {

    private var socket: Socket? = null
    private var input: DataInputStream? = null
    private var output: DataOutputStream? = null

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _framebuffer = MutableStateFlow<Bitmap?>(null)
    val framebuffer: StateFlow<Bitmap?> = _framebuffer.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private var fbWidth = 0
    private var fbHeight = 0
    private var running = false

    suspend fun connect(host: String = "127.0.0.1", port: Int = 5900): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                disconnect()
                val s = Socket(host, port)
                s.tcpNoDelay = true
                socket = s
                val dis = DataInputStream(s.getInputStream())
                val dos = DataOutputStream(s.getOutputStream())
                input = dis
                output = dos

                // 1. ProtocolVersion handshake
                val versionBytes = ByteArray(12)
                dis.readFully(versionBytes)
                dos.write("RFB 003.008\n".toByteArray(Charsets.US_ASCII))
                dos.flush()

                // 2. Security negotiation (expect None = 1)
                val secCount = dis.readUnsignedByte()
                if (secCount == 0) {
                    val errLen = dis.readInt()
                    val errBytes = ByteArray(errLen)
                    dis.readFully(errBytes)
                    throw IllegalStateException("VNC rejected: ${String(errBytes)}")
                }
                val secTypes = ByteArray(secCount)
                dis.readFully(secTypes)
                if (!secTypes.contains(1.toByte())) {
                    throw IllegalStateException("VNC server does not allow None auth on localhost.")
                }
                dos.writeByte(1)
                dos.flush()

                val secResult = dis.readInt()
                if (secResult != 0) {
                    throw IllegalStateException("VNC security handshake failed: $secResult")
                }

                // 3. ClientInit (shared = 1)
                dos.writeByte(1)
                dos.flush()

                // 4. ServerInit
                fbWidth = dis.readUnsignedShort()
                fbHeight = dis.readUnsignedShort()
                val pixelFormat = ByteArray(16)
                dis.readFully(pixelFormat)
                val nameLen = dis.readInt()
                val nameBytes = ByteArray(nameLen)
                dis.readFully(nameBytes)

                // Request 32-bit BGRA raw pixel format
                setPixelFormat32Bit(dos)
                // SetEncodings: Raw (0)
                dos.writeByte(2)
                dos.writeByte(0)
                dos.writeShort(1)
                dos.writeInt(0)
                dos.flush()

                val bmp = Bitmap.createBitmap(fbWidth.coerceAtLeast(1), fbHeight.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                _framebuffer.value = bmp
                _connected.value = true
                _lastError.value = null
                running = true

                // Start framebuffer read loop
                requestFramebufferUpdate(incremental = false)
                while (running) {
                    val msgType = dis.readUnsignedByte()
                    when (msgType) {
                        0 -> handleFramebufferUpdate(dis, bmp)
                        1 -> { // SetColorMapEntries (skip)
                            dis.readByte()
                            dis.readUnsignedShort()
                            val n = dis.readUnsignedShort()
                            dis.skipBytes(n * 6)
                        }
                        2 -> { /* Bell */ }
                        3 -> { // ServerCutText (skip)
                            dis.skipBytes(3)
                            val len = dis.readInt()
                            dis.skipBytes(len)
                        }
                        else -> break
                    }
                    requestFramebufferUpdate(incremental = true)
                }

                Result.success(Unit)
            } catch (e: Exception) {
                _lastError.value = e.message
                _connected.value = false
                running = false
                Result.failure(e)
            }
        }

    private fun setPixelFormat32Bit(dos: DataOutputStream) {
        dos.writeByte(0) // msg type SetPixelFormat
        dos.writeByte(0); dos.writeByte(0); dos.writeByte(0) // padding
        dos.writeByte(32) // bits-per-pixel
        dos.writeByte(24) // depth
        dos.writeByte(0)  // big-endian-flag = false
        dos.writeByte(1)  // true-color-flag = true
        dos.writeShort(255) // red-max
        dos.writeShort(255) // green-max
        dos.writeShort(255) // blue-max
        dos.writeByte(16) // red-shift
        dos.writeByte(8)  // green-shift
        dos.writeByte(0)  // blue-shift
        dos.writeByte(0); dos.writeByte(0); dos.writeByte(0) // padding
        dos.flush()
    }

    private fun requestFramebufferUpdate(incremental: Boolean) {
        val dos = output ?: return
        synchronized(dos) {
            dos.writeByte(3)
            dos.writeByte(if (incremental) 1 else 0)
            dos.writeShort(0)
            dos.writeShort(0)
            dos.writeShort(fbWidth)
            dos.writeShort(fbHeight)
            dos.flush()
        }
    }

    private fun handleFramebufferUpdate(dis: DataInputStream, bmp: Bitmap) {
        dis.readByte() // padding
        val rectCount = dis.readUnsignedShort()
        repeat(rectCount) {
            val x = dis.readUnsignedShort()
            val y = dis.readUnsignedShort()
            val w = dis.readUnsignedShort()
            val h = dis.readUnsignedShort()
            val encoding = dis.readInt()
            if (encoding == 0 && w > 0 && h > 0) {
                val rowBytes = ByteArray(w * 4)
                val rowPixels = IntArray(w)
                for (row in 0 until h) {
                    dis.readFully(rowBytes)
                    for (col in 0 until w) {
                        val b = rowBytes[col * 4].toInt() and 0xFF
                        val g = rowBytes[col * 4 + 1].toInt() and 0xFF
                        val r = rowBytes[col * 4 + 2].toInt() and 0xFF
                        rowPixels[col] = Color.rgb(r, g, b)
                    }
                    if (y + row < bmp.height && x + w <= bmp.width) {
                        bmp.setPixels(rowPixels, 0, w, x, y + row, w, 1)
                    }
                }
            }
        }
        // Trigger Compose repaint by emitting a copy reference
        _framebuffer.value = bmp.copy(Bitmap.Config.ARGB_8888, false)
    }

    suspend fun sendPointerEvent(x: Int, y: Int, buttonMask: Int) = withContext(Dispatchers.IO) {
        val dos = output ?: return@withContext
        try {
            synchronized(dos) {
                dos.writeByte(5)
                dos.writeByte(buttonMask)
                dos.writeShort(x.coerceIn(0, (fbWidth - 1).coerceAtLeast(0)))
                dos.writeShort(y.coerceIn(0, (fbHeight - 1).coerceAtLeast(0)))
                dos.flush()
            }
        } catch (_: Exception) {
        }
    }

    suspend fun sendKeyEvent(keysym: Int, pressed: Boolean) = withContext(Dispatchers.IO) {
        val dos = output ?: return@withContext
        try {
            synchronized(dos) {
                dos.writeByte(4)
                dos.writeByte(if (pressed) 1 else 0)
                dos.writeShort(0)
                dos.writeInt(keysym)
                dos.flush()
            }
        } catch (_: Exception) {
        }
    }

    fun disconnect() {
        running = false
        _connected.value = false
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        input = null
        output = null
    }
}
