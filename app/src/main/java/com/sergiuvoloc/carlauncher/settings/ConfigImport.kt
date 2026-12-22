package com.sergiuvoloc.carlauncher.settings

/** Reads a small text file holding the folder link and the API key on separate lines, any order. */
data class ConfigImport(val folderLink: String?, val apiKey: String?) {
    companion object {
        private val KEY = Regex("[A-Za-z0-9._-]{30,}")

        fun parse(text: String): ConfigImport {
            val lines = text.removePrefix("\uFEFF").lines().map { it.trim() }.filter { it.isNotEmpty() }
            val link = lines.firstOrNull { it.contains("drive.google.com") }
            val key = lines.firstOrNull { KEY.matches(it) }
            return ConfigImport(link, key)
        }
    }
}
