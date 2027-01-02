plugins {
    alias(libs.plugins.android.library)
}

// What the screen tests of the feature modules share; only tests depend on it.
android {
    namespace = "dev.bastion.core.testing"
    compileSdk = 36
    defaultConfig {
        minSdk = 26
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(platform(libs.compose.bom))
    api(libs.compose.ui.test)
    api(libs.lifecycle.viewmodel)
    api(libs.junit)
    api(libs.robolectric)
}
