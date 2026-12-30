import java.util.Properties
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

abstract class SyncLegacyIndonesianResTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val sourceStrings: RegularFileProperty

    @get:OutputDirectory
    abstract val outputResDir: DirectoryProperty

    @TaskAction
    fun sync() {
        val targetFile = outputResDir.get().asFile.resolve("values-in/strings.xml")
        targetFile.parentFile.mkdirs()
        sourceStrings.get().asFile.copyTo(targetFile, overwrite = true)
    }
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.ardiw1123.scify"
    compileSdk = 37

    val keystorePropertiesFile = rootProject.file("keystore.properties")
    val keystoreProps = Properties().apply {
        if (keystorePropertiesFile.exists()) {
            keystorePropertiesFile.inputStream().use(::load)
        }
    }
    val releaseStorePath = keystoreProps.getProperty("storeFile")
        ?: System.getenv("SCIFY_KEYSTORE_PATH")
        ?: ""
    val releaseStorePassword = keystoreProps.getProperty("storePassword")
        ?: System.getenv("SCIFY_KEYSTORE_PASSWORD")
        ?: ""
    val releaseKeyAlias = keystoreProps.getProperty("keyAlias")
        ?: System.getenv("SCIFY_KEY_ALIAS")
        ?: ""
    val releaseKeyPassword = keystoreProps.getProperty("keyPassword")
        ?: System.getenv("SCIFY_KEY_PASSWORD")
        ?: ""
    val releaseKeystoreFile = if (releaseStorePath.isNotBlank()) rootProject.file(releaseStorePath) else null
    val hasAnySigningInput = keystorePropertiesFile.exists() ||
        releaseStorePath.isNotBlank() ||
        releaseStorePassword.isNotBlank() ||
        releaseKeyAlias.isNotBlank() ||
        releaseKeyPassword.isNotBlank()
    val hasReleaseSigning = releaseKeystoreFile != null &&
        releaseKeystoreFile.exists() &&
        releaseStorePassword.isNotBlank() &&
        releaseKeyAlias.isNotBlank() &&
        releaseKeyPassword.isNotBlank()
    val allowUnsignedRelease = providers.gradleProperty("scifyAllowUnsignedRelease")
        .map(String::toBoolean)
        .getOrElse(false)
    val verifyOfficialCert = providers.gradleProperty("scifyVerifyOfficialCert")
        .map(String::toBoolean)
        .getOrElse(true)

    if (hasAnySigningInput && !hasReleaseSigning) {
        throw GradleException(
            "Incomplete release signing configuration: provide storeFile (existing), storePassword, keyAlias, and keyPassword.",
        )
    }

    gradle.taskGraph.whenReady {
        val buildsRelease = allTasks.any { task ->
            task.project == project &&
                (task.name == "assembleRelease" || task.name == "bundleRelease" || task.name == "packageRelease")
        }
        if (buildsRelease && !hasReleaseSigning && !allowUnsignedRelease) {
            throw GradleException(
                "Release build requires signing credentials. Provide keystore.properties or pass -PscifyAllowUnsignedRelease=true for CI audit builds.",
            )
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    defaultConfig {
        applicationId = "io.github.ardiw1123.scify"
        minSdk = 26
        targetSdk = 36
        versionCode = 6
        versionName = "1.2.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            buildConfigField("boolean", "VERIFY_OFFICIAL_CERT", "false")
            buildConfigField("String", "OFFICIAL_CERT_SHA256", "\"\"")
        }
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            buildConfigField("boolean", "VERIFY_OFFICIAL_CERT", verifyOfficialCert.toString())
            buildConfigField(
                "String",
                "OFFICIAL_CERT_SHA256",
                "\"d9d29dc5f02fac9efeb82eb8eb735fd424e86c23ea78b490aed0a3add7f6bfe8\"",
            )
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        checkTestSources = false
    }
}

androidComponents {
    onVariants { variant ->
        val taskName = "sync${variant.name.replaceFirstChar { it.uppercase() }}LegacyIndonesianRes"
        val syncTask = tasks.register<SyncLegacyIndonesianResTask>(taskName) {
            sourceStrings.set(layout.projectDirectory.file("src/main/res/values-id/strings.xml"))
        }
        variant.sources.res?.addGeneratedSourceDirectory(
            syncTask,
            SyncLegacyIndonesianResTask::outputResDir,
        )
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.mozilla.geckoview)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.uiautomator)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
