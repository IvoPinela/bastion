plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
}

android {
    namespace = "dev.bastion.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.bastion.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.2"
    }
    buildFeatures {
        compose = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.navigation.compose)
    implementation(project(":core:model"))
    implementation(project(":core:ui"))
    implementation(project(":core:network"))
    implementation(project(":core:data"))
    implementation(project(":core:domain"))
    implementation(project(":feature:login"))
    implementation(project(":feature:home"))
    implementation(project(":feature:tenants"))
    implementation(project(":feature:tenant-detail"))
    implementation(project(":feature:calendar"))
    implementation(project(":feature:files"))
    implementation(project(":feature:works"))
    implementation(project(":feature:property"))
    implementation(project(":feature:finance"))
    implementation(project(":feature:security"))
    implementation(project(":feature:design"))
}
