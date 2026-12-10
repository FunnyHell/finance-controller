import java.util.Base64
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

/**
 * Постоянный ключ подписи, чтобы каждая новая сборка ставилась поверх предыдущей.
 * Порядок поиска:
 *  1. CI: переменные окружения KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD (секреты GitHub Actions);
 *  2. ручная сборка: ~/.android-keys/finance-controller-release.properties (storeFile, storePassword, keyAlias, keyPassword),
 *     путь к нему можно переопределить переменной KEYSTORE_PROPERTIES.
 * Сам ключ никогда не лежит в репозитории (*.jks / *.keystore в .gitignore).
 */
data class ReleaseKey(val file: File, val storePassword: String, val alias: String, val keyPassword: String)

fun releaseKey(): ReleaseKey? {
    val env = System.getenv()
    env["KEYSTORE_BASE64"]?.takeIf { it.isNotBlank() }?.let { encoded ->
        val file = layout.buildDirectory.file("signing/release.jks").get().asFile
        file.parentFile.mkdirs()
        file.writeBytes(Base64.getMimeDecoder().decode(encoded.trim()))
        val storePassword = env["KEYSTORE_PASSWORD"] ?: error("KEYSTORE_PASSWORD не задан")
        return ReleaseKey(file, storePassword, env["KEY_ALIAS"] ?: "finance-controller", env["KEY_PASSWORD"] ?: storePassword)
    }
    val propsFile = file(env["KEYSTORE_PROPERTIES"] ?: "${System.getProperty("user.home")}/.android-keys/finance-controller-release.properties")
    if (!propsFile.exists()) return null
    val props = Properties().apply { propsFile.inputStream().use(::load) }
    val store = file(props.getProperty("storeFile") ?: return null)
    if (!store.exists()) return null
    val storePassword = props.getProperty("storePassword") ?: return null
    return ReleaseKey(store, storePassword, props.getProperty("keyAlias") ?: "finance-controller", props.getProperty("keyPassword") ?: storePassword)
}

val releaseKey = releaseKey()
if (releaseKey == null) logger.warn("Ключ подписи не найден: сборки подписываются отладочным ключом и не встанут поверх релизных.")

android {
    namespace = "com.financecontroller"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.financecontroller"
        minSdk = 29
        targetSdk = 35
        // Номер сборки CI растёт монотонно, поэтому каждая новая версия ставится поверх старой.
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = providers.gradleProperty("app.versionName").get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseKey != null) {
            create("release") {
                storeFile = releaseKey.file
                storePassword = releaseKey.storePassword
                keyAlias = releaseKey.alias
                keyPassword = releaseKey.keyPassword
            }
        }
    }
    val appSigning = if (releaseKey != null) signingConfigs.getByName("release") else signingConfigs.getByName("debug")

    buildTypes {
        debug {
            isMinifyEnabled = false
            signingConfig = appSigning
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = appSigning
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/{AL2.0,LGPL2.1}",
                "META-INF/INDEX.LIST",
                "META-INF/io.netty.versions.properties",
                "META-INF/*.kotlin_module",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
            )
        }
    }
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:database"))
    implementation(project(":core:data"))
    implementation(project(":core:network"))
    implementation(project(":core:designsystem"))
    implementation(project(":feature:transactions"))
    implementation(project(":feature:sankey"))
    implementation(project(":feature:planning"))
    implementation(project(":feature:widgets"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.windowsize)
    implementation(libs.compose.icons.core)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.work.runtime)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.uiautomator)
}
