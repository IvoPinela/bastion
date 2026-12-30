plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.bastion.core.data"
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
    api(project(":core:model"))
    api(project(":core:network"))
    implementation(libs.okhttp)
    testImplementation(libs.junit)
}
