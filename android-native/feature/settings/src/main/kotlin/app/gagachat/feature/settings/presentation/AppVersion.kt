package app.gagachat.feature.settings.presentation

import android.content.Context

/**
 * Turns whatever the package manager reported into the string shown on the
 * About / Settings rows.
 *
 * Split out from [appVersionLabel] so the fallback behaviour is testable on the
 * JVM: `PackageManager` cannot be exercised in a plain unit test, but the part
 * that decides *what to display* can. A missing or blank version name used to
 * render as an empty row; it now renders an em dash so the row never collapses.
 */
internal fun formatVersionLabel(raw: String?): String =
    raw?.takeIf { it.isNotBlank() } ?: "\u2014"

/**
 * Resolves the installed app's version name from the package manager so the
 * value always reflects the real build (the settings feature module does not
 * own the app's BuildConfig).
 */
internal fun appVersionLabel(context: Context): String =
    formatVersionLabel(
        runCatching {
            val pm = context.packageManager
            val info = pm.getPackageInfo(context.packageName, 0)
            info.versionName
        }.getOrNull(),
    )
