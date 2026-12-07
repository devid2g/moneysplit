import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val releaseStoreFilePath = keystoreProps.getProperty("storeFile")?.trim().orEmpty()
val hasReleaseKeystore = releaseStoreFilePath.isNotEmpty() && file(releaseStoreFilePath).exists()

// La build release si ferma subito se manca il keystore di release (keystore.properties + file).
gradle.taskGraph.whenReady {
    val releaseTasks = allTasks.filter { task ->
        task.project == project && task.name.contains("Release") &&
            (task.name.startsWith("assemble") || task.name.startsWith("bundle") || task.name.startsWith("package"))
    }
    if (releaseTasks.isNotEmpty() && !hasReleaseKeystore) {
        throw GradleException(
            "Build release bloccata: manca il keystore di release. Crea native-android/keystore.properties " +
                "(storeFile, storePassword, keyAlias, keyPassword) che punti al file release.keystore. " +
                "Per provare l'app usa la build debug (assembleDebug)."
        )
    }
}

android {
    namespace = "com.moneysplit.app"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.moneysplit.app"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0-beta"
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = file(releaseStoreFilePath)
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Mai firmare una release con la chiave debug pubblica: passare poi alla chiave vera
            // richiederebbe di disinstallare l'app e perdere i dati locali.
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(project(":core"))

    val composeBom = platform("androidx.compose:compose-bom:2025.05.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    // OCR scontrini, interamente sul telefono
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // QR d'invito: scanner di Google Play Services (nessun permesso fotocamera) + generazione locale
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation("com.google.zxing:core:3.5.3")

    testImplementation("junit:junit:4.13.2")
}

// Pagina web (cartella web/, senza i test) inclusa negli asset come assets/web/…:
// il modulo locale per gli ospiti (docs/SPEC.md §7.1) la serve dal telefono.
abstract class CopyWebAssets : DefaultTask() {
    @get:InputDirectory
    abstract val source: DirectoryProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = output.get().asFile
        out.deleteRecursively()
        val target = File(out, "web")
        source.get().asFile.copyRecursively(target)
        File(target, "test").deleteRecursively()
    }
}

val copyWebAssets = tasks.register<CopyWebAssets>("copyWebAssets") {
    source.set(rootProject.layout.projectDirectory.dir("web"))
    output.set(layout.buildDirectory.dir("generated/webAssets"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyWebAssets, CopyWebAssets::output)
    }
}
