plugins {
    id("gaga.android.feature")
}

android {
    namespace = "app.gagachat.feature.groups"
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.lifecycle.runtime.compose)

    testImplementation(libs.junit)
}
