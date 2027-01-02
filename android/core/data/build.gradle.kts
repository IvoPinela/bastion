plugins {
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.bastion.core.data"
    compileSdk = 36
    defaultConfig {
        minSdk = 26
    }
    testOptions {
        unitTests { isIncludeAndroidResources = true }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
    api(project(":core:model"))
    api(project(":core:network"))
    implementation(libs.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
