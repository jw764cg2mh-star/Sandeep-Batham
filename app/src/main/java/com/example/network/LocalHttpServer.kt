package com.example.network

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.data.ShareableFile
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.*
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LocalHttpServer(
    private val context: Context,
    private val nicknameProvider: () -> String
) {
    private val tag = "AirBridgeServer"
    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    // Tracks HTTP server port
    private val _portState = MutableStateFlow<Int?>(null)
    val portState: StateFlow<Int?> = _portState.asStateFlow()

    // Active transfers and metrics
    data class TransferProgress(
        val fileName: String,
        val totalBytes: Long,
        val sentBytes: Long,
        val progressPercentage: Float,
        val speedBytesPerSec: Long,
        val estimatedSecondsRemaining: Long,
        val isActive: Boolean,
        val clientIp: String? = null,
        val isFailed: Boolean = false
    )

    private val _transferProgress = MutableStateFlow<TransferProgress?>(null)
    val transferProgress: StateFlow<TransferProgress?> = _transferProgress.asStateFlow()

    private val _clientConnected = MutableStateFlow(false)
    val clientConnected: StateFlow<Boolean> = _clientConnected.asStateFlow()

    var filesToShare: List<ShareableFile> = emptyList()
    var textToShare: String = ""

    fun start(preferredPort: Int = 8080): Int {
        if (serverJob != null && serverJob?.isActive == true) {
            return _portState.value ?: preferredPort
        }

        var port = preferredPort
        var bound = false
        while (!bound && port < preferredPort + 50) {
            try {
                serverSocket = ServerSocket(port)
                bound = true
                Log.d(tag, "LocalHttpServer started on port $port")
            } catch (e: Exception) {
                Log.d(tag, "Port $port already in use, trying next...")
                port++
            }
        }

        if (!bound) {
            throw IOException("Could not find an empty port to host the server.")
        }

        _portState.value = port
        _clientConnected.value = false

        serverJob = scope.launch {
            while (isActive) {
                try {
                    val clientSocket = serverSocket?.accept() ?: break
                    _clientConnected.value = true
                    launch {
                        handleClient(clientSocket)
                    }
                } catch (e: Exception) {
                    Log.d(tag, "Server accept exception: ${e.message}")
                    break
                }
            }
        }
        return port
    }

    fun stop() {
        Log.d(tag, "Stopping server...")
        serverJob?.cancel()
        serverJob = null
        try {
            serverSocket?.close()
        } catch (e: Exception) {
            Log.e(tag, "Error closing server socket", e)
        }
        serverSocket = null
        _portState.value = null
        _transferProgress.value = null
        _clientConnected.value = false
    }

    private suspend fun handleClient(socket: Socket) {
        withContext(Dispatchers.IO) {
            var reader: BufferedReader? = null
            var output: BufferedOutputStream? = null
            try {
                reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                output = BufferedOutputStream(socket.getOutputStream())

                val firstLine = reader.readLine() ?: return@withContext
                val parts = firstLine.split(" ")
                if (parts.size < 2) return@withContext

                val method = parts[0]
                val fullPath = parts[1]

                // Extract query parameters
                val pathAndQuery = fullPath.split("?", limit = 2)
                val path = pathAndQuery[0]
                val query = if (pathAndQuery.size > 1) pathAndQuery[1] else ""

                // Simple headers reading to parse Range header
                var line: String?
                var rangeHeader: String? = null
                while (reader.readLine().also { line = it } != null) {
                    if (line!!.isEmpty()) break
                    if (line!!.startsWith("Range:", ignoreCase = true)) {
                        rangeHeader = line!!.substring(6).trim()
                    }
                }

                val clientIp = socket.inetAddress?.hostAddress ?: "iPhone Safari (Local Wi-Fi)"
                when {
                    path == "/" -> {
                        serveWebPortal(output)
                    }
                    path == "/file" -> {
                        val index = getQueryParam(query, "index")?.toIntOrNull() ?: 0
                        serveSingleFile(output, index, rangeHeader, clientIp)
                    }
                    path == "/zip" -> {
                        serveZipFiles(output, clientIp)
                    }
                    path == "/ping" -> {
                        sendPlainTextResponse(output, "pong")
                    }
                    else -> {
                        send404Response(output)
                    }
                }
            } catch (e: Exception) {
                Log.e(tag, "Exception handling client: ${e.message}", e)
                _transferProgress.value = null
            } finally {
                try { socket.close() } catch (ignored: Exception) {}
            }
        }
    }

    private fun getQueryParam(query: String, name: String): String? {
        val pairs = query.split("&")
        for (pair in pairs) {
            val idx = pair.indexOf("=")
            if (idx > 0) {
                val key = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
                if (key == name) {
                    return URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                }
            }
        }
        return null
    }

    private fun sendPlainTextResponse(output: BufferedOutputStream, text: String) {
        val body = text.toByteArray()
        val headers = "HTTP/1.1 200 OK\r\n" +
                "Content-Type: text/plain\r\n" +
                "Content-Length: ${body.size}\r\n" +
                "Connection: close\r\n" +
                "Access-Control-Allow-Origin: *\r\n\r\n"
        output.write(headers.toByteArray())
        output.write(body)
        output.flush()
    }

    private fun send404Response(output: BufferedOutputStream) {
        val body = "404 Not Found".toByteArray()
        val headers = "HTTP/1.1 404 Not Found\r\n" +
                "Content-Type: text/plain\r\n" +
                "Content-Length: ${body.size}\r\n" +
                "Connection: close\r\n\r\n"
        output.write(headers.toByteArray())
        output.write(body)
        output.flush()
    }

    private fun serveWebPortal(output: BufferedOutputStream) {
        val html = buildWebPortalHtml()
        val body = html.toByteArray()
        val headers = "HTTP/1.1 200 OK\r\n" +
                "Content-Type: text/html; charset=utf-8\r\n" +
                "Content-Length: ${body.size}\r\n" +
                "Connection: close\r\n" +
                "Access-Control-Allow-Origin: *\r\n\r\n"
        output.write(headers.toByteArray())
        output.write(body)
        output.flush()
    }

    private fun serveSingleFile(output: BufferedOutputStream, index: Int, rangeHeader: String?, clientIp: String) {
        if (index < 0 || index >= filesToShare.size) {
            send404Response(output)
            return
        }

        val shareableFile = filesToShare[index]
        var inputStream: InputStream? = null
        try {
            inputStream = context.contentResolver.openInputStream(shareableFile.uri)
            if (inputStream == null) {
                send404Response(output)
                return
            }

            val totalLength = shareableFile.size
            var startRange: Long = 0
            var endRange: Long = totalLength - 1
            var isPartial = false

            // Range parsing (for resuming large files/Safari player streams)
            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                val ranges = rangeHeader.substring(6).split("-")
                try {
                    if (ranges[0].isNotEmpty()) {
                        startRange = ranges[0].toLong()
                    }
                    if (ranges.size > 1 && ranges[1].isNotEmpty()) {
                        endRange = ranges[1].toLong()
                    }
                    isPartial = true
                } catch (e: Exception) {
                    Log.e(tag, "Range parsing failed: $rangeHeader")
                }
            }

            if (startRange >= totalLength) {
                send416Response(output, totalLength)
                return
            }

            val responseLength = endRange - startRange + 1
            val statusLine = if (isPartial) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
            val mimeType = if (shareableFile.mimeType.isEmpty()) "application/octet-stream" else shareableFile.mimeType

            val rangeHeaderResponse = if (isPartial) {
                "Content-Range: bytes $startRange-$endRange/$totalLength\r\n"
            } else ""

            val headers = "$statusLine\r\n" +
                    "Content-Type: $mimeType\r\n" +
                    "Content-Length: $responseLength\r\n" +
                    "Content-Disposition: attachment; filename=\"${shareableFile.name}\"\r\n" +
                    "Accept-Ranges: bytes\r\n" +
                    rangeHeaderResponse +
                    "Access-Control-Allow-Origin: *\r\n" +
                    "Connection: close\r\n\r\n"

            output.write(headers.toByteArray())
            output.flush()

            // Seek to starting point
            if (startRange > 0) {
                var skipped: Long = 0
                while (skipped < startRange) {
                    val skipResult = inputStream.skip(startRange - skipped)
                    if (skipResult <= 0) break
                    skipped += skipResult
                }
            }

            // Stream file contents with detailed progress tracking
            val buffer = ByteArray(16 * 1024)
            var bytesToSendRemaining = responseLength
            var lastProgressUpdate = System.currentTimeMillis()
            var speedTrackLastBytes: Long = 0
            var speedTrackLastTime = lastProgressUpdate
            var totalBytesSentForMetric: Long = 0
            var currentSpeed: Long = 0

            _transferProgress.value = TransferProgress(
                fileName = shareableFile.name,
                totalBytes = totalLength,
                sentBytes = startRange,
                progressPercentage = (startRange.toFloat() / totalLength) * 100f,
                speedBytesPerSec = 0,
                estimatedSecondsRemaining = -1,
                isActive = true,
                clientIp = clientIp,
                isFailed = false
            )

            while (bytesToSendRemaining > 0) {
                val readLimit = minOf(buffer.size.toLong(), bytesToSendRemaining).toInt()
                val bytesRead = inputStream.read(buffer, 0, readLimit)
                if (bytesRead == -1) break

                output.write(buffer, 0, bytesRead)
                bytesToSendRemaining -= bytesRead
                totalBytesSentForMetric += bytesRead

                val now = System.currentTimeMillis()
                // Update speed metrics every 500ms
                if (now - speedTrackLastTime >= 500) {
                    val durationSec = (now - speedTrackLastTime) / 1000.0
                    val deltaBytes = totalBytesSentForMetric - speedTrackLastBytes
                    currentSpeed = if (durationSec > 0) (deltaBytes / durationSec).toLong() else 0

                    speedTrackLastBytes = totalBytesSentForMetric
                    speedTrackLastTime = now
                }

                // Update UI progress StateFlow every 200ms
                if (now - lastProgressUpdate >= 200 || bytesToSendRemaining == 0L) {
                    val currentSentBytes = startRange + totalBytesSentForMetric
                    val percent = (currentSentBytes.toFloat() / totalLength) * 100f
                    val remainingBytes = totalLength - currentSentBytes
                    val eta = if (currentSpeed > 0) remainingBytes / currentSpeed else -1L

                    _transferProgress.value = TransferProgress(
                        fileName = shareableFile.name,
                        totalBytes = totalLength,
                        sentBytes = currentSentBytes,
                        progressPercentage = percent,
                        speedBytesPerSec = currentSpeed,
                        estimatedSecondsRemaining = eta,
                        isActive = true,
                        clientIp = clientIp,
                        isFailed = false
                    )
                    lastProgressUpdate = now
                }
            }
            output.flush()

            // Completion state
            _transferProgress.value = TransferProgress(
                fileName = shareableFile.name,
                totalBytes = totalLength,
                sentBytes = totalLength,
                progressPercentage = 100f,
                speedBytesPerSec = 0,
                estimatedSecondsRemaining = 0,
                isActive = false,
                clientIp = clientIp,
                isFailed = false
            )

        } catch (e: Exception) {
            Log.e(tag, "Error sending file: ${e.message}")
            _transferProgress.value = TransferProgress(
                fileName = shareableFile.name,
                totalBytes = shareableFile.size,
                sentBytes = 0,
                progressPercentage = 0f,
                speedBytesPerSec = 0,
                estimatedSecondsRemaining = 0,
                isActive = false,
                clientIp = clientIp,
                isFailed = true
            )
        } finally {
            try { inputStream?.close() } catch (ignored: Exception) {}
        }
    }

    private fun serveZipFiles(output: BufferedOutputStream, clientIp: String) {
        if (filesToShare.isEmpty()) {
            send404Response(output)
            return
        }

        val zipName = "AirBridge_Transfer_${System.currentTimeMillis() % 100000}.zip"
        val mimeType = "application/zip"

        val headers = "HTTP/1.1 200 OK\r\n" +
                "Content-Type: $mimeType\r\n" +
                "Content-Disposition: attachment; filename=\"$zipName\"\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "Connection: close\r\n\r\n"

        try {
            output.write(headers.toByteArray())
            output.flush()

            val zipOutputStream = ZipOutputStream(output)
            val buffer = ByteArray(16 * 1024)

            // Setup aggregate progress metric
            val totalBytesAll = filesToShare.sumOf { it.size }
            var totalBytesSentAll: Long = 0
            var currentSpeed: Long = 0
            var lastProgressUpdate = System.currentTimeMillis()
            var speedTrackLastBytes = totalBytesSentAll
            var speedTrackLastTime = lastProgressUpdate

            _transferProgress.value = TransferProgress(
                fileName = "Creating Combined ZIP Archive...",
                totalBytes = totalBytesAll,
                sentBytes = 0,
                progressPercentage = 0f,
                speedBytesPerSec = 0,
                estimatedSecondsRemaining = -1,
                isActive = true,
                clientIp = clientIp,
                isFailed = false
            )

            for ((index, fileItem) in filesToShare.withIndex()) {
                var fileInputStream: InputStream? = null
                try {
                    fileInputStream = context.contentResolver.openInputStream(fileItem.uri)
                    if (fileInputStream == null) continue

                    zipOutputStream.putNextEntry(ZipEntry(fileItem.name))

                    var bytesRead: Int
                    while (fileInputStream.read(buffer).also { bytesRead = it } != -1) {
                        zipOutputStream.write(buffer, 0, bytesRead)
                        totalBytesSentAll += bytesRead

                        val now = System.currentTimeMillis()
                        // Metrics estimation
                        if (now - speedTrackLastTime >= 500) {
                            val durationSec = (now - speedTrackLastTime) / 1000.0
                            val deltaBytes = totalBytesSentAll - speedTrackLastBytes
                            currentSpeed = if (durationSec > 0) (deltaBytes / durationSec).toLong() else 0

                            speedTrackLastBytes = totalBytesSentAll
                            speedTrackLastTime = now
                        }

                        if (now - lastProgressUpdate >= 200) {
                            val percent = (totalBytesSentAll.toFloat() / totalBytesAll) * 100f
                            val remainingBytes = totalBytesAll - totalBytesSentAll
                            val eta = if (currentSpeed > 0) remainingBytes / currentSpeed else -1L

                            _transferProgress.value = TransferProgress(
                                fileName = "Archiving: ${fileItem.name} (${index + 1}/${filesToShare.size})",
                                totalBytes = totalBytesAll,
                                sentBytes = totalBytesSentAll,
                                progressPercentage = percent,
                                speedBytesPerSec = currentSpeed,
                                estimatedSecondsRemaining = eta,
                                isActive = true,
                                clientIp = clientIp,
                                isFailed = false
                            )
                            lastProgressUpdate = now
                        }
                    }
                    zipOutputStream.closeEntry()
                } catch (e: Exception) {
                    Log.e(tag, "Error streaming zip component: ${fileItem.name}", e)
                } finally {
                    try { fileInputStream?.close() } catch (ignored: Exception) {}
                }
            }

            zipOutputStream.finish()
            zipOutputStream.flush()

            _transferProgress.value = TransferProgress(
                fileName = "Zip Transfer Completed!",
                totalBytes = totalBytesAll,
                sentBytes = totalBytesAll,
                progressPercentage = 100f,
                speedBytesPerSec = 0,
                estimatedSecondsRemaining = 0,
                isActive = false,
                clientIp = clientIp,
                isFailed = false
            )

        } catch (e: Exception) {
            Log.e(tag, "Error generating dynamic ZIP: ${e.message}")
            _transferProgress.value = TransferProgress(
                fileName = "Creating Combined ZIP Archive...",
                totalBytes = filesToShare.sumOf { it.size },
                sentBytes = 0,
                progressPercentage = 0f,
                speedBytesPerSec = 0,
                estimatedSecondsRemaining = 0,
                isActive = false,
                clientIp = clientIp,
                isFailed = true
            )
        }
    }

    private fun send416Response(output: BufferedOutputStream, totalLength: Long) {
        val body = "Requested Range Not Satisfiable".toByteArray()
        val headers = "HTTP/1.1 416 Range Not Satisfiable\r\n" +
                "Content-Range: bytes */$totalLength\r\n" +
                "Content-Type: text/plain\r\n" +
                "Content-Length: ${body.size}\r\n" +
                "Connection: close\r\n\r\n"
        output.write(headers.toByteArray())
        output.write(body)
        output.flush()
    }

    private fun buildWebPortalHtml(): String {
        val senderNickname = nicknameProvider()
        val filesCount = filesToShare.size

        // Build HTML lists dynamically
        val itemsListHtml = StringBuilder()
        for ((idx, file) in filesToShare.withIndex()) {
            val sizeMb = String.format("%.2f", file.size.toFloat() / (1024 * 1024))
            val fileIcon = getSvgIconForMime(file.mimeType)
            itemsListHtml.append("""
                <div class="file-card">
                    <div class="file-icon-container">
                        $fileIcon
                    </div>
                    <div class="file-details">
                        <div class="file-name">${escapeHtml(file.name)}</div>
                        <div class="file-meta">$sizeMb MB &middot; ${escapeHtml(file.mimeType)}</div>
                    </div>
                    <a href="/file?index=$idx" class="individual-download-btn" title="Download">
                        <svg class="icon" viewBox="0 0 24 24"><path fill="currentColor" d="M12 16L5 9h4V3h6v6h4l-7 7zm-7 2h14v2H5v-2z"/></svg>
                    </a>
                </div>
            """.trimIndent())
        }

        val textShareBoxHtml = if (textToShare.isNotEmpty()) {
            """
            <div class="text-share-card">
                <div class="card-title-row">
                    <svg class="card-icon" viewBox="0 0 24 24" width="20" height="20"><path fill="currentColor" d="M19 3H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm-1 16H6c-.55 0-1-.45-1-1V6c0-.55.45-1 1-1h12c.55 0 1 .45 1 1v12c0 .55-.45 1-1 1zm-2-10H8v2h8V9zm0 4H8v2h8v-2z"/></svg>
                    <h3>Shared Text / Clipboard</h3>
                </div>
                <textarea id="sharedTextArea" readonly onclick="this.select()">${escapeHtml(textToShare)}</textarea>
                <button type="button" class="copy-btn" id="copyClipboardBtn" onclick="copySharedContent()">
                    Copy Text Content
                </button>
                <div id="copyToast" class="toast">Copied to clipboard!</div>
            </div>
            """.trimIndent()
        } else ""

        val actionButtonsHtml = if (filesCount > 1) {
            """
            <a href="/zip" class="primary-download-btn">
                <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"></path><polyline points="7 10 12 15 17 10"></polyline><line x1="12" y1="15" x2="12" y2="3"></line></svg>
                Download Compiled ZIP
            </a>
            """.trimIndent()
        } else if (filesCount == 1) {
            """
            <a href="/file?index=0" class="primary-download-btn">
                <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"></path><polyline points="7 10 12 15 17 10"></polyline><line x1="12" y1="15" x2="12" y2="3"></line></svg>
                Download File
            </a>
            """.trimIndent()
        } else {
            """
            <div class="empty-files-text">
                No files attached. View clipboard or text above!
            </div>
            """.trimIndent()
        }

        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
                <meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
                <title>AirBridge - Connected</title>
                <style>
                    :root {
                        --bg-primary: #0a0e17;
                        --bg-card: #151b26;
                        --accent: #2e82ff;
                        --accent-glow: rgba(46, 130, 255, 0.25);
                        --text-primary: #ffffff;
                        --text-secondary: #8c9ba5;
                        --border-color: rgba(255, 255, 255, 0.08);
                    }
                    * {
                        box-sizing: border-box;
                        margin: 0;
                        padding: 0;
                    }
                    body {
                        background-color: var(--bg-primary);
                        font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif;
                        color: var(--text-primary);
                        display: flex;
                        flex-direction: column;
                        align-items: center;
                        min-height: 100vh;
                        padding: 24px 16px;
                    }
                    .background-blur {
                        position: fixed;
                        top: 0;
                        left: 0;
                        right: 0;
                        bottom: 0;
                        background: radial-gradient(circle at 50% 20%, #1e2a3e 0%, #0a0e17 80%);
                        z-index: -1;
                    }
                    .portal-container {
                        width: 100%;
                        max-width: 520px;
                        background: rgba(21, 27, 38, 0.7);
                        backdrop-filter: blur(20px);
                        -webkit-backdrop-filter: blur(20px);
                        border: 1px solid var(--border-color);
                        border-radius: 28px;
                        padding: 32px 24px;
                        box-shadow: 0 24px 60px rgba(0,0,0,0.4);
                        margin-top: 40px;
                    }
                    .header {
                        text-align: center;
                        margin-bottom: 32px;
                    }
                    .airdrop-pulsing-rings {
                        position: relative;
                        width: 90px;
                        height: 90px;
                        margin: 0 auto 20px auto;
                        display: flex;
                        justify-content: center;
                        align-items: center;
                    }
                    .ring {
                        position: absolute;
                        border-radius: 50%;
                        border: 2px solid var(--accent);
                        animation: pulse-ring 2.5s cubic-bezier(0.215, 0.610, 0.355, 1) infinite;
                        opacity: 0;
                    }
                    .ring1 { width: 50px; height: 50px; animation-delay: 0s; }
                    .ring2 { width: 70px; height: 70px; animation-delay: 0.5s; }
                    .ring3 { width: 90px; height: 90px; animation-delay: 1.0s; }
                    .central-icon {
                        width: 44px;
                        height: 44px;
                        background-color: var(--accent);
                        border-radius: 50%;
                        display: flex;
                        justify-content: center;
                        align-items: center;
                        z-index: 2;
                        box-shadow: 0 0 20px var(--accent);
                    }
                    .central-icon svg {
                        color: white;
                        width: 22px;
                        height: 22px;
                    }
                    h1 {
                        font-size: 24px;
                        font-weight: 700;
                        letter-spacing: -0.5px;
                        margin-bottom: 6px;
                    }
                    .subtitle {
                        color: var(--text-secondary);
                        font-size: 14px;
                    }
                    .sender-tag {
                        display: inline-block;
                        background-color: rgba(255, 255, 255, 0.08);
                        color: var(--text-primary);
                        padding: 4px 12px;
                        border-radius: 12px;
                        font-weight: 600;
                        margin-top: 8px;
                        font-size: 13px;
                    }
                    .file-list {
                        margin-bottom: 32px;
                        max-height: 280px;
                        overflow-y: auto;
                        padding-right: 4px;
                    }
                    .file-list::-webkit-scrollbar {
                        width: 4px;
                    }
                    .file-list::-webkit-scrollbar-thumb {
                        background: rgba(255, 255, 255, 0.2);
                        border-radius: 2px;
                    }
                    .file-card {
                        background-color: rgba(255, 255, 255, 0.04);
                        border: 1px solid var(--border-color);
                        border-radius: 16px;
                        display: flex;
                        align-items: center;
                        padding: 14px 16px;
                        margin-bottom: 12px;
                        transition: background-color 0.2s;
                    }
                    .file-card:hover {
                        background-color: rgba(255, 255, 255, 0.08);
                    }
                    .file-icon-container {
                        width: 42px;
                        height: 42px;
                        background-color: rgba(46, 130, 255, 0.1);
                        border-radius: 12px;
                        display: flex;
                        justify-content: center;
                        align-items: center;
                        color: var(--accent);
                        margin-right: 14px;
                        flex-shrink: 0;
                    }
                    .file-icon-container svg {
                        width: 22px;
                        height: 22px;
                    }
                    .file-details {
                        flex-grow: 1;
                        min-width: 0;
                    }
                    .file-name {
                        color: var(--text-primary);
                        font-size: 15px;
                        font-weight: 600;
                        white-space: nowrap;
                        overflow: hidden;
                        text-overflow: ellipsis;
                        margin-bottom: 3px;
                    }
                    .file-meta {
                        color: var(--text-secondary);
                        font-size: 12px;
                    }
                    .individual-download-btn {
                        width: 36px;
                        height: 36px;
                        border-radius: 50%;
                        background-color: rgba(255, 255, 255, 0.06);
                        display: flex;
                        justify-content: center;
                        align-items: center;
                        color: var(--text-primary);
                        text-decoration: none;
                        transition: background-color 0.2s, transform 0.1s;
                        border: 1px solid var(--border-color);
                        margin-left: 10px;
                        flex-shrink: 0;
                    }
                    .individual-download-btn:hover {
                        background-color: var(--accent);
                        color: white;
                        transform: scale(1.08);
                    }
                    .individual-download-btn svg {
                        width: 18px;
                        height: 18px;
                    }
                    .primary-download-btn {
                        background-color: var(--accent);
                        color: white;
                        text-decoration: none;
                        display: flex;
                        justify-content: center;
                        align-items: center;
                        width: 100%;
                        padding: 16px;
                        border-radius: 16px;
                        font-size: 16px;
                        font-weight: 700;
                        text-shadow: 0 1px 2px rgba(0,0,0,0.2);
                        transition: background-color 0.2s, transform 0.15s, box-shadow 0.2s;
                        box-shadow: 0 10px 25px rgba(46, 130, 255, 0.4);
                        gap: 10px;
                    }
                    .primary-download-btn:hover {
                        background-color: #4a94ff;
                        box-shadow: 0 12px 30px rgba(46, 130, 255, 0.5);
                        transform: translateY(-2px);
                    }
                    .primary-download-btn:active {
                        transform: translateY(1px);
                    }
                    .text-share-card {
                        background-color: rgba(255,255,255,0.03);
                        border: 1px solid var(--border-color);
                        border-radius: 18px;
                        padding: 16px;
                        margin-bottom: 24px;
                    }
                    .card-title-row {
                        display: flex;
                        align-items: center;
                        gap: 8px;
                        margin-bottom: 12px;
                        color: var(--text-primary);
                    }
                    .card-icon {
                        color: var(--accent);
                    }
                    .card-title-row h3 {
                        font-size: 14px;
                        font-weight: 600;
                        text-transform: uppercase;
                        letter-spacing: 0.5px;
                        color: var(--text-secondary);
                    }
                    textarea {
                        width: 100%;
                        background-color: rgba(0,0,0,0.25);
                        border: 1px solid var(--border-color);
                        border-radius: 10px;
                        height: 90px;
                        padding: 10px;
                        color: #cce5ff;
                        font-family: inherit;
                        font-size: 13px;
                        resize: none;
                        outline: none;
                        margin-bottom: 12px;
                    }
                    .copy-btn {
                        width: 100%;
                        background-color: rgba(255,255,255,0.08);
                        border: 1px solid var(--border-color);
                        color: white;
                        font-weight: 600;
                        padding: 10px;
                        border-radius: 10px;
                        cursor: pointer;
                        font-size: 13px;
                        transition: background-color 0.2s;
                    }
                    .copy-btn:hover {
                        background-color: rgba(255,255,255,0.15);
                    }
                    .toast {
                        text-align: center;
                        color: #4cd964;
                        font-size: 12px;
                        font-weight: 600;
                        margin-top: 6px;
                        opacity: 0;
                        transition: opacity 0.3sEase-in-out;
                    }
                    .toast.show {
                        opacity: 1;
                    }
                    .empty-files-text {
                        text-align: center;
                        color: var(--text-secondary);
                        font-size: 14px;
                    }
                    @keyframes pulse-ring {
                        0% { transform: scale(0.33); opacity: 0; }
                        50% { opacity: 0.7; }
                        100% { transform: scale(1.1); opacity: 0; }
                    }
                </style>
                <script>
                    function copySharedContent() {
                        const copyText = document.getElementById("sharedTextArea");
                        copyText.select();
                        copyText.setSelectionRange(0, 99999);
                        navigator.clipboard.writeText(copyText.value);

                        const toast = document.getElementById("copyToast");
                        toast.classList.add("show");
                        setTimeout(() => {
                            toast.classList.remove("show");
                        }, 2000);
                    }

                    // Periodic connection keep-alive
                    setInterval(() => {
                        fetch('/ping').catch(e => console.log('Keep-alive ping error'));
                    }, 5000);
                </script>
            </head>
            <body>
                <div class="background-blur"></div>
                
                <div class="portal-container">
                    <div class="header">
                        <div class="airdrop-pulsing-rings">
                            <div class="ring ring1"></div>
                            <div class="ring ring2"></div>
                            <div class="ring ring3"></div>
                            <div class="central-icon">
                                <svg fill="currentColor" viewBox="0 0 24 24"><path d="M16 17.01V10h-2v7.01h-3L15 21l4-3.99h-3zM9 3L5 6.99h3V14h2V6.99h3L9 3z"/></svg>
                            </div>
                        </div>
                        <h1>AirBridge Connection</h1>
                        <div class="subtitle">Securely discoverable inside local Wi-Fi</div>
                        <div class="sender-tag">From ${escapeHtml(senderNickname)}</div>
                    </div>

                    $textShareBoxHtml

                    ${if (filesCount > 0) """
                    <div style="margin-bottom: 12px; font-size: 14px; font-weight: 600; color: var(--text-secondary); padding-left: 4px;">
                        Incoming Files ($filesCount)
                    </div>
                    <div class="file-list">
                        $itemsListHtml
                    </div>
                    """ else ""}

                    $actionButtonsHtml
                </div>
            </body>
            </html>
        """.trimIndent()
    }

    private fun escapeHtml(s: String): String {
        return s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
    }

    private fun getSvgIconForMime(mime: String): String {
        return when {
            mime.startsWith("image/") -> {
                "<svg fill=\"currentColor\" viewBox=\"0 0 24 24\"><path d=\"M21 19V5c0-1.1-.9-2-2-2H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2zM8.5 13.5l2.5 3.01L14.5 12l4.5 6H5l3.5-4.5z\"/></svg>"
            }
            mime.startsWith("video/") -> {
                "<svg fill=\"currentColor\" viewBox=\"0 0 24 24\"><path d=\"M18 4l2 4h-3l-2-4h-2l2 4h-3l-2-4H8l2 4H7L5 4H4c-1.1 0-1.99.9-1.99 2L2 18c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V4h-4z\"/></svg>"
            }
            mime.startsWith("audio/") -> {
                "<svg fill=\"currentColor\" viewBox=\"0 0 24 24\"><path d=\"M12 3v10.55c-.59-.34-1.27-.55-2-.55-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4V7h4V3h-6z\"/></svg>"
            }
            mime == "text/plain" || mime.contains("text") -> {
                "<svg fill=\"currentColor\" viewBox=\"0 0 24 24\"><path d=\"M14 2H6c-1.1 0-1.99.9-1.99 2L4 20c0 1.1.89 2 1.99 2H18c1.1 0 2-.9 2-2V8l-6-6zm2 16H8v-2h8v2zm0-4H8v-2h8v2zm-3-5V3.5L18.5 9H13z\"/></svg>"
            }
            else -> {
                "<svg fill=\"currentColor\" viewBox=\"0 0 24 24\"><path d=\"M14 2H6c-1.1 0-1.99.9-1.99 2L4 20c0 1.1.89 2 1.99 2H18c1.1 0 2-.9 2-2V8l-6-6zm-1 7V3.5L18.5 9H13z\"/></svg>"
            }
        }
    }
}
