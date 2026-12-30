import java.util.Base64
import java.util.Properties

plugins {
    alias(libs.plugins.android.library)
}

// Only public settings go into the app: the project address, the publishable key and
// the address of the API. Every other line of .env stays on the computer.
fun setting(name: String): String {
    val local = Properties().apply {
        val file = rootProject.file("local.properties")
        if (file.exists()) file.inputStream().use { load(it) }
    }
    local.getProperty(name)?.let { return it.trim() }
    val env = rootProject.file("../.env")
    if (!env.exists()) return ""
    return env.readLines().firstOrNull { it.startsWith("$name=") }
        ?.substringAfter('=')?.trim()?.trim('"') ?: ""
}

fun publicKey(): String {
    val key = setting("SUPABASE_ANON_KEY")
    val role = key.split('.').getOrNull(1)
        ?.let { String(Base64.getUrlDecoder().decode(it)) } ?: ""
    require(!key.startsWith("sb_secret_") && "service_role" !in role) {
        "SUPABASE_ANON_KEY must be the publishable key, never a secret one."
    }
    return key
}

android {
    namespace = "dev.bastion.core.network"
    compileSdk = 36
    defaultConfig {
        minSdk = 26
        buildConfigField("String", "SUPABASE_URL", "\"${setting("SUPABASE_URL").trimEnd('/')}\"")
        buildConfigField("String", "SUPABASE_KEY", "\"${publicKey()}\"")
        buildConfigField("String", "API_URL", "\"${setting("BASTION_API_URL").trimEnd('/')}\"")
    }
    buildFeatures {
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core:model"))
    api(libs.coroutines)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
}
