package com.example.va.device

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

object InstalledApps {

    fun listLaunchable(context: Context): List<InstalledApp> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        return resolved.mapNotNull { info ->
            val packageName = info.activityInfo?.packageName ?: return@mapNotNull null
            val label = info.loadLabel(pm)?.toString()?.ifBlank { packageName } ?: packageName
            InstalledApp(label = label, packageName = packageName)
        }.distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    fun resolve(
        apps: List<InstalledApp>,
        packageName: String?,
        appName: String?,
    ): InstalledApp? {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isNotEmpty()) {
            apps.firstOrNull { it.packageName.equals(pkg, ignoreCase = true) }?.let { return it }
        }
        val rawName = appName?.trim().orEmpty()
        if (rawName.isEmpty()) return null
        match(apps, rawName)?.let { return it }
        val cleaned = com.example.va.agent.InstructionParser.cleanAppName(rawName, apps.map { it.label })
        if (!cleaned.isNullOrBlank() && !cleaned.equals(rawName, ignoreCase = true)) {
            match(apps, cleaned)?.let { return it }
        }
        leadingLabel(apps, rawName)?.let { return it }
        return null
    }

    private fun match(apps: List<InstalledApp>, name: String): InstalledApp? {
        apps.firstOrNull { it.label.equals(name, ignoreCase = true) }?.let { return it }
        apps.firstOrNull { it.packageName.equals(name, ignoreCase = true) }?.let { return it }
        val compactName = compact(name)
        apps.firstOrNull { compact(it.label) == compactName }?.let { return it }
        val lowered = name.lowercase()
        apps.firstOrNull { it.label.lowercase().startsWith(lowered) }?.let { return it }
        apps.firstOrNull { it.label.lowercase().contains(lowered) }?.let { return it }
        aliasPackage(lowered, compactName)?.let { known ->
            apps.firstOrNull { it.packageName == known }?.let { return it }
            apps.firstOrNull { it.packageName.contains(compactName) && compactName.length >= 5 }?.let { return it }
            return InstalledApp(label = name, packageName = known)
        }
        apps.firstOrNull { compact(it.packageName).contains(compactName) && compactName.length >= 6 }?.let { return it }
        if (compactName.length >= 6) {
            apps.minByOrNull { distance(compact(it.label), compactName) }
                ?.takeIf { distance(compact(it.label), compactName) <= 2 }
                ?.let { return it }
        }
        return null
    }

    private fun leadingLabel(apps: List<InstalledApp>, name: String): InstalledApp? {
        val words = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        for (count in minOf(4, words.size) downTo 1) {
            val prefix = words.take(count).joinToString(" ")
            if (prefix.equals(name, ignoreCase = true)) continue
            match(apps, prefix)?.let { return it }
        }
        return null
    }

    private fun aliasPackage(lowered: String, compactName: String): String? {
        KNOWN_PACKAGES[lowered]?.let { return it }
        KNOWN_PACKAGES[compactName]?.let { return it }
        ALIASES[compactName]?.let { alias -> KNOWN_PACKAGES[alias]?.let { return it } }
        return null
    }

    private fun compact(value: String): String = value.lowercase().replace(Regex("[^a-z0-9]+"), "")

    private fun distance(left: String, right: String): Int {
        if (left == right) return 0
        if (left.isEmpty()) return right.length
        if (right.isEmpty()) return left.length
        val previous = IntArray(right.length + 1) { it }
        for (i in 1..left.length) {
            var prior = previous[0]
            previous[0] = i
            for (j in 1..right.length) {
                val current = previous[j]
                val cost = if (left[i - 1] == right[j - 1]) 0 else 1
                previous[j] = minOf(previous[j] + 1, previous[j - 1] + 1, prior + cost)
                prior = current
            }
        }
        return previous[right.length]
    }

    private val ALIASES = mapOf(
        "caliclilator" to "calculator",
        "caliclator" to "calculator",
        "calculater" to "calculator",
        "calc" to "calculator",
        "youtube" to "youtube",
        "wifi" to "settings",
        "bluetooth" to "settings",
    )

    private val KNOWN_PACKAGES = mapOf(
        "youtube" to "com.google.android.youtube",
        "chrome" to "com.android.chrome",
        "settings" to "com.android.settings",
        "calculator" to "com.google.android.calculator",
        "maps" to "com.google.android.apps.maps",
        "gmail" to "com.google.android.gm",
        "photos" to "com.google.android.apps.photos",
        "play store" to "com.android.vending",
        "playstore" to "com.android.vending",
        "messages" to "com.google.android.apps.messaging",
        "phone" to "com.google.android.dialer",
        "camera" to "com.android.camera",
        "clock" to "com.google.android.deskclock",
        "calendar" to "com.google.android.calendar",
        "files" to "com.google.android.documentsui",
        "whatsapp" to "com.whatsapp",
    )
}
