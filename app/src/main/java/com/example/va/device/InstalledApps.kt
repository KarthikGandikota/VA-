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
        val name = appName?.trim().orEmpty()
        if (name.isEmpty()) return null
        apps.firstOrNull { it.label.equals(name, ignoreCase = true) }?.let { return it }
        apps.firstOrNull { it.packageName.equals(name, ignoreCase = true) }?.let { return it }
        val lowered = name.lowercase()
        apps.firstOrNull { it.label.lowercase().startsWith(lowered) }?.let { return it }
        apps.firstOrNull { it.label.lowercase().contains(lowered) }?.let { return it }
        KNOWN_PACKAGES[lowered]?.let { known ->
            apps.firstOrNull { it.packageName == known }?.let { return it }
            return InstalledApp(label = name, packageName = known)
        }
        return null
    }

    private val KNOWN_PACKAGES = mapOf(
        "youtube" to "com.google.android.youtube",
        "chrome" to "com.android.chrome",
        "settings" to "com.android.settings",
        "maps" to "com.google.android.apps.maps",
        "gmail" to "com.google.android.gm",
        "photos" to "com.google.android.apps.photos",
        "play store" to "com.android.vending",
        "messages" to "com.google.android.apps.messaging",
        "phone" to "com.google.android.dialer",
        "camera" to "com.android.camera",
        "clock" to "com.google.android.deskclock",
        "calendar" to "com.google.android.calendar",
        "files" to "com.google.android.documentsui",
    )
}
