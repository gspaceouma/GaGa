import java.util.Properties

plugins {
    id("gaga.android.library")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("gaga.android.hilt")
}

// ---------------------------------------------------------------------------
// Backend configuration resolution.
//
// IMPORTANT: Gradle does NOT read `local.properties` automatically (AGP only
// uses it for `sdk.dir`), so `project.findProperty("SUPABASE_URL")` returns null
// unless the value is passed with -P or defined in gradle.properties. That bug
// shipped an APK with an EMPTY SUPABASE_URL, which made every request fail at the
// transport layer and surface as "No internet connection" on the login screen.
//
// Resolution order (first non-blank wins):
//   1. -P<NAME>=... (gradle property / command line)
//   2. <NAME> environment variable
//   3. local.properties (developer machine / CI secret file)
//   4. ci/backend-public.json (the repo's published source of truth for the
//      PUBLIC client config -- these are publishable/anon keys, safe to commit)
//   5. provided default
//
// Step 4 exists so a clean checkout builds a WORKING app without any manual
// setup. `local.properties` is gitignored, so relying on it alone is exactly
// what shipped the broken "No internet connection" build. The values in
// ci/backend-public.json are the same public client credentials the app ships
// with; they are not secrets.
// ---------------------------------------------------------------------------
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

// Parsed lazily so a missing/corrupt file never breaks configuration.
val publishedBackend: Map<String, String> by lazy {
    val f = rootProject.file("ci/backend-public.json")
    if (!f.exists()) {
        emptyMap()
    } else {
        try {
            @Suppress("UNCHECKED_CAST")
            val parsed = groovy.json.JsonSlurper().parse(f) as? Map<String, Any?> ?: emptyMap()
            parsed.entries
                .filter { it.value is String }
                .associate { it.key to (it.value as String) }
        } catch (e: Exception) {
            logger.warn("[gaga] Could not parse ci/backend-public.json: ${e.message}")
            emptyMap()
        }
    }
}

fun backendValue(name: String, default: String = ""): String {
    val fromGradle = (project.findProperty(name) as String?)?.takeIf { it.isNotBlank() }
    val fromEnv = System.getenv(name)?.takeIf { it.isNotBlank() }
    val fromLocal = localProps.getProperty(name)?.takeIf { it.isNotBlank() }
    val fromPublished = publishedBackend[name]?.takeIf { it.isNotBlank() }
    return fromGradle ?: fromEnv ?: fromLocal ?: fromPublished ?: default
}

val supabaseUrl = backendValue("SUPABASE_URL")
val supabaseAnonKey = backendValue("SUPABASE_ANON_KEY")
val supabaseRealtimeAnonKey = backendValue("SUPABASE_REALTIME_ANON_KEY")
val supabaseBucket = backendValue("SUPABASE_STORAGE_BUCKET", "chat-media")

if (supabaseUrl.isBlank() || supabaseAnonKey.isBlank() || supabaseRealtimeAnonKey.isBlank()) {
    logger.warn(
        "[gaga] WARNING: Supabase URL, REST key, or Realtime anon key is empty. The built app " +
            "will fail every network call (\"No internet connection\"). Provide them via " +
            "local.properties, -PSUPABASE_URL=... / -PSUPABASE_ANON_KEY=..., or env vars.",
    )
}

android {
    namespace = "app.gagachat.core.network"

    defaultConfig {
        // Security baseline (PDF §11): secrets are NOT hard-coded. Values are
        // injected from local.properties / CI env at build time. The anon key is
        // a public client key; privileged service keys never ship in the APK.
        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"$supabaseAnonKey\"")
        buildConfigField("String", "SUPABASE_REALTIME_ANON_KEY", "\"$supabaseRealtimeAnonKey\"")
        buildConfigField("String", "SUPABASE_STORAGE_BUCKET", "\"$supabaseBucket\"")
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:common"))

    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.ktor.client.logging)
    implementation(libs.ktor.client.websockets)
    implementation(libs.ktor.client.auth)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.datastore.preferences)
    // On-device Play Integrity token minting (classic API). The server decides.
    implementation(libs.play.integrity)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)

    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.junit)
}
