package com.example.data

import android.net.Uri

data class ShareableFile(
    val uriString: String,
    val name: String,
    val size: Long,
    val mimeType: String
) {
    val uri: Uri get() = Uri.parse(uriString)
}
