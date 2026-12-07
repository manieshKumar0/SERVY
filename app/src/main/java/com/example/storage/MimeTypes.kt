package com.example.storage

import java.util.Locale

enum class MediaKind {
    FOLDER,
    VIDEO,
    AUDIO,
    IMAGE,
    DOCUMENT,
    ARCHIVE,
    OTHER,
}

object MimeTypes {

    private val extensionMap = mapOf(
        // Video
        "mp4" to "video/mp4",
        "m4v" to "video/mp4",
        "webm" to "video/webm",
        "mov" to "video/quicktime",
        "mkv" to "video/x-matroska",
        "avi" to "video/x-msvideo",
        "wmv" to "video/x-ms-wmv",
        "flv" to "video/x-flv",
        "3gp" to "video/3gpp",
        "3g2" to "video/3gpp2",
        "ts" to "video/mp2t",
        "m2ts" to "video/mp2t",
        "mts" to "video/mp2t",
        "mpg" to "video/mpeg",
        "mpeg" to "video/mpeg",
        "vob" to "video/mpeg",
        "ogv" to "video/ogg",
        "divx" to "video/x-msvideo",
        // Audio
        "mp3" to "audio/mpeg",
        "mp2" to "audio/mpeg",
        "m4a" to "audio/mp4",
        "m4b" to "audio/mp4",
        "aac" to "audio/aac",
        "wav" to "audio/wav",
        "wave" to "audio/wav",
        "ogg" to "audio/ogg",
        "oga" to "audio/ogg",
        "opus" to "audio/opus",
        "flac" to "audio/flac",
        "weba" to "audio/webm",
        "wma" to "audio/x-ms-wma",
        "ac3" to "audio/ac3",
        "eac3" to "audio/eac3",
        "dts" to "audio/vnd.dts",
        "amr" to "audio/3gpp",
        "awb" to "audio/amr-wb",
        "aiff" to "audio/aiff",
        "aif" to "audio/aiff",
        "mka" to "audio/x-matroska",
        "mid" to "audio/midi",
        "midi" to "audio/midi",
        // Images
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "jpe" to "image/jpeg",
        "png" to "image/png",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "svg" to "image/svg+xml",
        "bmp" to "image/bmp",
        "ico" to "image/x-icon",
        "heic" to "image/heic",
        "heif" to "image/heif",
        "avif" to "image/avif",
        "tif" to "image/tiff",
        "tiff" to "image/tiff",
        // Docs & Text & Office
        "pdf" to "application/pdf",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "odp" to "application/vnd.oasis.opendocument.presentation",
        "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "odt" to "application/vnd.oasis.opendocument.text",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ods" to "application/vnd.oasis.opendocument.spreadsheet",
        "rtf" to "application/rtf",
        "epub" to "application/epub+zip",
        "txt" to "text/plain; charset=utf-8",
        "md" to "text/markdown; charset=utf-8",
        "markdown" to "text/markdown; charset=utf-8",
        "csv" to "text/csv; charset=utf-8",
        "tsv" to "text/tab-separated-values; charset=utf-8",
        "json" to "application/json; charset=utf-8",
        "xml" to "application/xml; charset=utf-8",
        "yaml" to "text/yaml; charset=utf-8",
        "yml" to "text/yaml; charset=utf-8",
        "ini" to "text/plain; charset=utf-8",
        "cfg" to "text/plain; charset=utf-8",
        "conf" to "text/plain; charset=utf-8",
        "env" to "text/plain; charset=utf-8",
        "properties" to "text/plain; charset=utf-8",
        "gradle" to "text/plain; charset=utf-8",
        "html" to "text/html; charset=utf-8",
        "htm" to "text/html; charset=utf-8",
        "log" to "text/plain; charset=utf-8",
        "kt" to "text/plain; charset=utf-8",
        "kts" to "text/plain; charset=utf-8",
        "java" to "text/plain; charset=utf-8",
        "py" to "text/plain; charset=utf-8",
        "js" to "text/javascript; charset=utf-8",
        "ts" to "video/mp2t",
        "tsx" to "text/plain; charset=utf-8",
        "jsx" to "text/plain; charset=utf-8",
        "css" to "text/css; charset=utf-8",
        "c" to "text/plain; charset=utf-8",
        "cpp" to "text/plain; charset=utf-8",
        "h" to "text/plain; charset=utf-8",
        "rs" to "text/plain; charset=utf-8",
        "go" to "text/plain; charset=utf-8",
        "sh" to "text/plain; charset=utf-8",
        "sql" to "text/plain; charset=utf-8",
        "srt" to "text/plain; charset=utf-8",
        "vtt" to "text/vtt; charset=utf-8",
        "ass" to "text/plain; charset=utf-8",
        "ssa" to "text/plain; charset=utf-8",
        // Archives
        "zip" to "application/zip",
        "cbz" to "application/vnd.comicbook+zip",
        "jar" to "application/java-archive",
        "tar" to "application/x-tar",
        "gz" to "application/gzip",
        "7z" to "application/x-7z-compressed",
        "rar" to "application/vnd.rar",
        "apk" to "application/vnd.android.package-archive",
    )

    fun fromFileName(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return extensionMap[ext] ?: "application/octet-stream"
    }

    fun classify(name: String, isDirectory: Boolean, mimeType: String? = null): MediaKind {
        if (isDirectory) return MediaKind.FOLDER
        val mime = (mimeType ?: fromFileName(name)).lowercase(Locale.US)
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return when {
            mime.startsWith("video/") || ext in setOf(
                "mp4", "mkv", "webm", "mov", "avi", "m4v", "wmv", "flv", "3gp", "3g2",
                "ts", "m2ts", "mts", "mpg", "mpeg", "vob", "ogv", "divx",
            ) -> MediaKind.VIDEO
            mime.startsWith("audio/") || ext in setOf(
                "mp3", "mp2", "m4a", "m4b", "wav", "wave", "ogg", "oga", "flac", "aac",
                "opus", "weba", "wma", "ac3", "eac3", "dts", "amr", "awb", "aiff", "aif", "mka",
            ) -> MediaKind.AUDIO
            mime.startsWith("image/") || ext in setOf(
                "jpg", "jpeg", "jpe", "png", "gif", "webp", "svg", "bmp", "ico",
                "heic", "heif", "avif", "tif", "tiff",
            ) -> MediaKind.IMAGE
            ext in setOf("zip", "tar", "gz", "7z", "rar", "bz2", "xz", "jar", "apk", "cbz") -> MediaKind.ARCHIVE
            mime.startsWith("text/") || mime == "application/pdf" ||
                ext in setOf(
                    "pdf", "txt", "md", "markdown", "doc", "docx", "odt", "rtf",
                    "csv", "tsv", "json", "xml", "yaml", "yml", "ini", "cfg", "conf",
                    "ppt", "pptx", "odp", "xls", "xlsx", "ods", "epub", "html", "htm",
                    "log", "kt", "kts", "java", "py", "js", "jsx", "tsx", "css", "sh", "sql",
                    "srt", "vtt", "ass", "ssa",
                ) -> MediaKind.DOCUMENT
            else -> MediaKind.OTHER
        }
    }
}
