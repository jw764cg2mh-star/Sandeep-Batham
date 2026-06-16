package com.example.viewmodel

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.HistoryEntity
import com.example.data.HistoryRepository
import com.example.data.ShareableFile
import com.example.network.LocalHttpServer
import com.example.network.NsdHelper
import com.example.utils.NetworkUtils
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AirBridgeViewModel(application: Application) : AndroidViewModel(application) {
    private val tag = "AirBridgeVM"
    private val prefs = application.getSharedPreferences("airbridge_settings", Context.MODE_PRIVATE)

    // Room Database Repository
    private val historyRepository: HistoryRepository

    // Native networking layers
    private val localHttpServer: LocalHttpServer
    private val nsdHelper: NsdHelper

    // UI States
    private val _selectedFiles = MutableStateFlow<List<ShareableFile>>(emptyList())
    val selectedFiles: StateFlow<List<ShareableFile>> = _selectedFiles.asStateFlow()

    private val _sharedText = MutableStateFlow("")
    val sharedText: StateFlow<String> = _sharedText.asStateFlow()

    private val _nickname = MutableStateFlow("")
    val nickname: StateFlow<String> = _nickname.asStateFlow()

    private val _deviceNicknames = MutableStateFlow<Map<String, String>>(emptyMap())
    val deviceNicknames: StateFlow<Map<String, String>> = _deviceNicknames.asStateFlow()

    private val _isServerRunning = MutableStateFlow(false)
    val isServerRunning: StateFlow<Boolean> = _isServerRunning.asStateFlow()

    private val _serverUrl = MutableStateFlow("")
    val serverUrl: StateFlow<String> = _serverUrl.asStateFlow()

    private val _qrCodeBitmap = MutableStateFlow<Bitmap?>(null)
    val qrCodeBitmap: StateFlow<Bitmap?> = _qrCodeBitmap.asStateFlow()

    val transferProgress: StateFlow<LocalHttpServer.TransferProgress?>
    val clientConnected: StateFlow<Boolean>

    val discoveredDevices: StateFlow<List<NsdHelper.DiscoveredDevice>>
    val isDiscovering: StateFlow<Boolean>

    // Persistence database flows
    val historyList: StateFlow<List<HistoryEntity>>

    // Manual Hindi/English Language Selector State ("en" or "hi")
    private val _appLanguage = MutableStateFlow(prefs.getString("selected_language", "en") ?: "en")
    val appLanguage: StateFlow<String> = _appLanguage.asStateFlow()

    init {
        // Init Database
        val database = AppDatabase.getDatabase(application)
        historyRepository = HistoryRepository(database.historyDao())
        historyList = historyRepository.allHistory.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

        // Setup Nickname
        val savedName = prefs.getString("nickname", "") ?: ""
        _nickname.value = savedName.ifEmpty {
            val modelName = Build.MODEL.replace(" ", "-")
            val randomNum = (1000..9999).random()
            "Android-${modelName}-$randomNum"
        }

        // Load device nicknames
        val nicknameMap = mutableMapOf<String, String>()
        prefs.all.forEach { (key, value) ->
            if (key.startsWith("device_nickname_") && value is String) {
                nicknameMap[key.substringAfter("device_nickname_")] = value
            }
        }
        _deviceNicknames.value = nicknameMap

        // Setup networks
        localHttpServer = LocalHttpServer(application) { _nickname.value }
        nsdHelper = NsdHelper(application)

        transferProgress = localHttpServer.transferProgress
        clientConnected = localHttpServer.clientConnected
        discoveredDevices = nsdHelper.discoveredDevices
        isDiscovering = nsdHelper.isDiscovering

        // Listens to download progress changes to save success/failure records
        viewModelScope.launch {
            transferProgress.collect { progress ->
                if (progress != null) {
                    val clientAddress = progress.clientIp ?: "iPhone Safari (Local Wi-Fi)"
                    if (!progress.isActive) {
                        val currentId = activeTransferHistoryId
                        val isSuccess = progress.progressPercentage >= 100f && !progress.isFailed
                        val statusStr = if (isSuccess) "SUCCESS" else "FAILED"
                        
                        if (currentId != null) {
                            withContext(Dispatchers.IO) {
                                val currentList = historyRepository.allHistory.first()
                                val currentItem = currentList.find { it.id == currentId.toInt() }
                                if (currentItem != null) {
                                    val updatedItem = currentItem.copy(
                                        status = statusStr,
                                        deviceName = clientAddress
                                    )
                                    historyRepository.insert(updatedItem)
                                } else {
                                    historyRepository.updateStatus(currentId.toInt(), statusStr)
                                }
                            }
                        } else {
                            saveTransferToHistory(
                                deviceName = clientAddress,
                                filesCount = if (_selectedFiles.value.isNotEmpty()) _selectedFiles.value.size else 1,
                                fileNames = if (_selectedFiles.value.isNotEmpty()) {
                                    _selectedFiles.value.joinToString(", ") { it.name }
                                } else {
                                    if (_sharedText.value.isNotEmpty()) "Shared Clipboard Text" else "Unknown file"
                                },
                                totalBytes = if (_selectedFiles.value.isNotEmpty()) {
                                    _selectedFiles.value.sumOf { it.size }
                                } else {
                                    _sharedText.value.toByteArray().size.toLong()
                                },
                                direction = "SENT",
                                status = statusStr
                            )
                        }
                    }
                }
            }
        }
    }

    private var activeTransferHistoryId: Long? = null

    fun updateNickname(newName: String) {
        val cleanName = newName.trim()
        if (cleanName.isNotEmpty()) {
            _nickname.value = cleanName
            prefs.edit().putString("nickname", cleanName).apply()
            // If server works, restart registration
            if (_isServerRunning.value) {
                nsdHelper.registerService(localHttpServer.portState.value ?: 8080, cleanName)
            }
        }
    }

    fun switchLanguage(lang: String) {
        if (lang == "en" || lang == "hi") {
            _appLanguage.value = lang
            prefs.edit().putString("selected_language", lang).apply()
        }
    }

    fun addFiles(uris: List<Uri>) {
        viewModelScope.launch(Dispatchers.IO) {
            val context = getApplication<Application>()
            val newFiles = uris.mapNotNull { uri ->
                var name = "Unknown_File"
                var size: Long = 0
                val mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream"

                // Try to query filename and size
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (cursor.moveToFirst()) {
                        if (nameIdx != -1) name = cursor.getString(nameIdx)
                        if (sizeIdx != -1) size = cursor.getLong(sizeIdx)
                    }
                }

                ShareableFile(
                    uriString = uri.toString(),
                    name = name,
                    size = size,
                    mimeType = mimeType
                )
            }
            val current = _selectedFiles.value.toMutableList()
            current.addAll(newFiles)
            _selectedFiles.value = current

            // Sync with local HTTP server if working
            localHttpServer.filesToShare = current
        }
    }

    fun removeFileAt(index: Int) {
        val current = _selectedFiles.value.toMutableList()
        if (index in current.indices) {
            current.removeAt(index)
            _selectedFiles.value = current
            localHttpServer.filesToShare = current
        }
    }

    fun clearSelectedFiles() {
        _selectedFiles.value = emptyList()
        localHttpServer.filesToShare = emptyList()
    }

    fun setSharedText(text: String) {
        _sharedText.value = text
        localHttpServer.textToShare = text
    }

    fun startTransfer() {
        if (_selectedFiles.value.isEmpty() && _sharedText.value.isEmpty()) {
            Log.e(tag, "Nothing to share! Select files or enter text.")
            return
        }

        viewModelScope.launch {
            try {
                val ip = withContext(Dispatchers.IO) { NetworkUtils.getLocalIpAddress() }
                localHttpServer.filesToShare = _selectedFiles.value
                localHttpServer.textToShare = _sharedText.value

                val port = withContext(Dispatchers.IO) { localHttpServer.start() }
                val url = "http://$ip:$port/"
                _serverUrl.value = url

                // Render QR Code as Background task
                val qrBmp = withContext(Dispatchers.Default) { generateQrCode(url) }
                _qrCodeBitmap.value = qrBmp

                // Service Discovery advertising
                nsdHelper.registerService(port, _nickname.value)

                _isServerRunning.value = true

                // Save active sharing transfer to history database
                val historyId = saveTransferToHistory(
                    deviceName = "iPhone Safari (Local Wi-Fi)",
                    filesCount = if (_selectedFiles.value.isNotEmpty()) _selectedFiles.value.size else 1,
                    fileNames = if (_selectedFiles.value.isNotEmpty()) {
                        _selectedFiles.value.joinToString(", ") { it.name }
                    } else {
                        "Shared Clipboard Text"
                    },
                    totalBytes = if (_selectedFiles.value.isNotEmpty()) {
                        _selectedFiles.value.sumOf { it.size }
                    } else {
                        _sharedText.value.toByteArray().size.toLong()
                    },
                    direction = "SENT",
                    status = "TRANSFERRING"
                )
                activeTransferHistoryId = historyId

            } catch (e: Exception) {
                Log.e(tag, "Start transfer error: ${e.message}")
            }
        }
    }

    fun stopTransfer() {
        val currentId = activeTransferHistoryId
        if (currentId != null) {
            viewModelScope.launch(Dispatchers.IO) {
                val currentList = historyRepository.allHistory.first()
                val currentItem = currentList.find { it.id == currentId.toInt() }
                if (currentItem != null && currentItem.status == "TRANSFERRING") {
                    historyRepository.insert(currentItem.copy(status = "FAILED"))
                }
            }
            activeTransferHistoryId = null
        }
        viewModelScope.launch(Dispatchers.IO) {
            localHttpServer.stop()
            nsdHelper.unregisterService()
            _isServerRunning.value = false
            _serverUrl.value = ""
            _qrCodeBitmap.value = null
        }
    }

    fun startNetworkScanning() {
        nsdHelper.startDiscovery()
    }

    fun stopNetworkScanning() {
        nsdHelper.stopDiscovery()
    }

    fun clearHistory() {
        viewModelScope.launch(Dispatchers.IO) {
            historyRepository.clearAll()
        }
    }

    fun deleteHistoryItem(id: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            historyRepository.deleteById(id)
        }
    }

    fun setDeviceNickname(deviceName: String, nickname: String) {
        val clean = nickname.trim()
        val current = _deviceNicknames.value.toMutableMap()
        if (clean.isEmpty()) {
            current.remove(deviceName)
            prefs.edit().remove("device_nickname_$deviceName").apply()
        } else {
            current[deviceName] = clean
            prefs.edit().putString("device_nickname_$deviceName", clean).apply()
        }
        _deviceNicknames.value = current
    }

    private suspend fun saveTransferToHistory(
        deviceName: String,
        filesCount: Int,
        fileNames: String,
        totalBytes: Long,
        direction: String,
        status: String
    ): Long {
        return withContext(Dispatchers.IO) {
            val record = HistoryEntity(
                deviceName = deviceName,
                filesCount = filesCount,
                fileNames = fileNames,
                totalSizeBytes = totalBytes,
                direction = direction,
                status = status
            )
            historyRepository.insert(record)
        }
    }

    private fun generateQrCode(content: String, size: Int = 512): Bitmap? {
        return try {
            val writer = QRCodeWriter()
            val bitMatrix = writer.encode(content, BarcodeFormat.QR_CODE, size, size)
            val width = bitMatrix.width
            val height = bitMatrix.height
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
            for (x in 0 until width) {
                for (y in 0 until height) {
                    bitmap.setPixel(x, y, if (bitMatrix.get(x, y)) Color.BLACK else Color.WHITE)
                }
            }
            bitmap
         } catch (e: Exception) {
             Log.e(tag, "QR Code render fail: ${e.message}")
             null
         }
    }

    override fun onCleared() {
        super.onCleared()
        stopTransfer()
        stopNetworkScanning()
    }

    // Dynamic localized string resources provider for Hindi/English UI
    fun getStringResource(key: String): String {
        val enMap = mapOf(
            "app_title" to "AirBridge",
            "app_tagline" to "Cross-Platform Sharing to iOS",
            "send_header" to "AirDrop directly to iPhones via Safari",
            "share_files" to "Local Files",
            "share_text" to "Text or Links",
            "add_files" to "Select Files",
            "clear_all" to "Clear All",
            "text_placeholder" to "Paste clipboard text, URLs, or links to share...",
            "device_nickname" to "Device Nickname",
            "save" to "Save",
            "start_sharing" to "Create Bridge",
            "stop_sharing" to "Disconnect",
            "sharing_active" to "AirBridge Active!",
            "instructions" to "Scan this QR Code with your iPhone camera, or open the link below in Safari:",
            "discovered_devices" to "Nearby Active Senders",
            "scan_network" to "Discover Senders",
            "stop_scanning" to "Stop Discovery",
            "history" to "Transfer History",
            "no_history" to "No past transfers logged yet.",
            "empty_files" to "No files selected",
            "transfer_speed" to "Speed",
            "transfer_eta" to "Time left",
            "sent_label" to "Sent",
            "success" to "Completed",
            "transferring" to "Sharing...",
            "bytes_label" to "Bytes",
            "client_connected" to "iPhone connected to Bridge!",
            "client_waiting" to "Awaiting Safari receiver...",
            "assign_nickname" to "Assign Nickname",
            "edit_nickname" to "Edit Nickname",
            "enter_nickname" to "Enter custom nickname...",
            "search_history" to "Search file name or device...",
            "sort_by" to "Sort By",
            "sort_latest" to "Latest",
            "sort_name" to "Name",
            "sort_size" to "Size",
            "sort_status" to "Status",
            "recipient" to "Recipient",
            "choose_source" to "Select Media Source",
            "source_photos" to "Photos & Videos",
            "source_photos_desc" to "Select multiple images or videos from gallery",
            "source_docs" to "Documents & Files",
            "source_docs_desc" to "Browse documents, PDFs, ZIPs or other files",
            "cancel" to "Cancel"
        )

        val hiMap = mapOf(
            "app_title" to "एयरब्रिज (AirBridge)",
            "app_tagline" to "आईफोन (iOS) पर फ़ाइलें भेजें",
            "send_header" to "सफ़ारी (Safari) के माध्यम से सीधे आईफोन पर एयरड्रॉप",
            "share_files" to "स्थानीय फ़ाइलें",
            "share_text" to "टेक्स्ट या लिंक",
            "add_files" to "फ़ाइलें चुनें",
            "clear_all" to "सब साफ करें",
            "text_placeholder" to "साझा करने के लिए क्लिपबोर्ड टेक्स्ट, यूआरएल या लिंक पेस्ट करें...",
            "device_nickname" to "डिवाइस का उपनाम",
            "save" to "सहेजें",
            "start_sharing" to "ब्रिज शुरू करें",
            "stop_sharing" to "डिस्कनेक्ट करें",
            "sharing_active" to "एयरब्रिज सक्रिय है!",
            "instructions" to "अपने आईफोन कैमरे से इस क्यूआर कोड को स्कैन करें, या सफारी में नीचे दिए गए लिंक को खोलें:",
            "discovered_devices" to "आस-पास के सक्रिय सेंडर",
            "scan_network" to "सेंडर खोजें",
            "stop_scanning" to "खोज बंद करें",
            "history" to "स्थानांतरण का इतिहास",
            "no_history" to "अभी तक कोई स्थानांतरण रिकॉर्ड नहीं मिला।",
            "empty_files" to "कोई फ़ाइल नहीं चुनी गई",
            "transfer_speed" to "गति",
            "transfer_eta" to "शेष समय",
            "sent_label" to "भेजा गया",
            "success" to "सफल",
            "transferring" to "साझा हो रहा है...",
            "bytes_label" to "बाइट्स",
            "client_connected" to "आईफोन ब्रिज से जुड़ गया है!",
            "client_waiting" to "सफारी रिसीवर का इंतजार...",
            "assign_nickname" to "उपनाम असाइन करें",
            "edit_nickname" to "उपनाम बदलें",
            "enter_nickname" to "एक कस्टम उपनाम दर्ज करें...",
            "search_history" to "फ़ाइल नाम या डिवाइस खोजें...",
            "sort_by" to "इसके अनुसार क्रमबद्ध करें",
            "sort_latest" to "नवीनतम",
            "sort_name" to "नाम",
            "sort_size" to "आकार",
            "sort_status" to "स्थिति",
            "recipient" to "प्राप्तकर्ता",
            "choose_source" to "मीडिया स्रोत चुनें",
            "source_photos" to "फ़ोटो और वीडियो",
            "source_photos_desc" to "गैलरी से एकाधिक चित्र या वीडियो चुनें",
            "source_docs" to "दस्तावेज़ और फ़ाइलें",
            "source_docs_desc" to "दस्तावेज़, पीडीएफ़, ज़िप या अन्य फ़ाइलें खोजें",
            "cancel" to "रद्द करें"
        )

        return if (_appLanguage.value == "hi") {
            hiMap[key] ?: enMap[key] ?: key
        } else {
            enMap[key] ?: key
        }
    }
}
