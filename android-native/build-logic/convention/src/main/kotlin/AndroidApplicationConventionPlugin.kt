import com.android.build.api.dsl.ApplicationExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.JavaVersion
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

            pluginManager.apply("com.android.application")
            pluginManager.apply("org.jetbrains.kotlin.android")
            pluginManager.apply("org.jetbrains.kotlin.plugin.compose")

            extensions.configure<ApplicationExtension> {
                compileSdk = 36
                // Do not pin buildToolsVersion. AGP 8.10.1 defaults to build-tools
                // 35.0.0, which is the revision every Android workflow installs
                // (build-signed-candidate, android-repair, android-visual-check,
                // validate-groups, gaga-play-ownership-verification,
                // publish-signed-android). Pinning 36.0.0 here forced AGP to
                // auto-download a revision CI never provisions, which fails the
                // build outright when that download is blocked or unlicensed.
                defaultConfig {
                    minSdk = 26
                    targetSdk = 36
                    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
                    vectorDrawables.useSupportLibrary = true
                }
                compileOptions {
                    sourceCompatibility = JavaVersion.VERSION_17
                    targetCompatibility = JavaVersion.VERSION_17
                    isCoreLibraryDesugaringEnabled = true
                }
                buildFeatures {
                    compose = true
                    buildConfig = true
                }
                packaging {
                    resources.excludes += setOf(
                        "/META-INF/{AL2.0,LGPL2.1}",
                        "META-INF/DEPENDENCIES",
                        "META-INF/LICENSE*",
                    )
                }
                lint {
                    // Release lint analysis is memory-heavy and not required for CI
                    // packaging; it was crashing the constrained build daemon.
                    checkReleaseBuilds = false
                    abortOnError = false
                }
            }

            extensions.configure<KotlinAndroidProjectExtension> {
                compilerOptions {
                    jvmTarget.set(JvmTarget.JVM_17)
                    freeCompilerArgs.add("-Xjvm-default=all")
                }
            }

            dependencies.add("coreLibraryDesugaring", libs.findLibrary("desugar-jdk-libs").get())
        }
    }
}
