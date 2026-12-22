package com.sergiuvoloc.carlauncher.settings

object ConfigImport {
    private val GUID = Regex("\\b[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}\\b")

    /** Finds the Microsoft application (client) ID in a small text file. */
    fun clientId(text: String): String? = GUID.find(text)?.value
}
