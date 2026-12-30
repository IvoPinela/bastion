plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.bastion.core.domain"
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
    api(project(":core:data"))
    testImplementation(libs.junit)
}
