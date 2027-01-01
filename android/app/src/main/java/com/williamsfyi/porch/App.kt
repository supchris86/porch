package com.williamsfyi.porch

import android.app.Application
import android.content.Context

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Accounts.init(this)
        Packages.init(this)
        // Maps: OpenStreetMap asks apps to say who they are; tiles are cached in the app's own folder.
        org.osmdroid.config.Configuration.getInstance().apply {
            userAgentValue = packageName
            osmdroidBasePath = cacheDir.resolve("osmdroid")
            osmdroidTileCache = cacheDir.resolve("osmdroid/tiles")
        }
        if (Accounts.account.value != null) Packages.schedule(this)
    }
}

/** The app's version, for About. */
object BuildConfigLite {
    fun version(ctx: Context): String = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""
}
