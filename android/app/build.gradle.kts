plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.nciautomation.dock"
    // Traducciones compartidas con las apps de computadora: se empaquetan como assets/lang/*.json
    sourceSets["main"].assets.srcDir("../../i18n")
    compileSdk = 35

    defaultConfig {
        applicationId = "com.nciautomation.dock"
        minSdk = 26
        targetSdk = 35
        versionCode = 33
        versionName = "0.7.14"
        // Dirección del update.json de la publicación. Vacía = sin aviso de actualizaciones (compilaciones locales).
        buildConfigField("String", "UPDATE_URL", "\"${project.findProperty("updateUrl") ?: ""}\"")
        manifestPlaceholders["testOnly"] = if (project.hasProperty("kioskSafe")) "true" else "false"
    }

    // full: todas las funciones (instalar por ADB). sideload: sin acceso a notificaciones, para instalar
    // desde Archivos cuando Play Protect bloquea apps con permisos sensibles instaladas fuera de la tienda.
    flavorDimensions += "dist"
    productFlavors {
        create("full") { dimension = "dist"; buildConfigField("boolean", "NOTIF_LISTENER", "true") }
        create("sideload") { dimension = "dist"; versionNameSuffix = "-sideload"; buildConfigField("boolean", "NOTIF_LISTENER", "false") }
    }

    // Firma de publicación: la clave la crea y guarda quien publica (scripts/crear-clave-android.sh). Nunca está en el
    // repositorio; se pasa por variables de entorno. Sin ella, la versión de «release» se firma con la clave de depuración.
    signingConfigs {
        System.getenv("NCI_KEYSTORE")?.let { path ->
            create("publicRelease") {
                storeFile = file(path)
                storePassword = System.getenv("NCI_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("NCI_KEY_ALIAS") ?: "ncidock"
                keyPassword = System.getenv("NCI_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            // Firma: clave de depuración local que genera el SDK de Android (~/.android/debug.keystore).
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Sin firma de publicación: se firma con la clave de depuración para instalar localmente.
            val publicKey = signingConfigs.findByName("publicRelease")
            // scripts/release.sh exige la clave de publicación: un APK de publicación nunca debe salir firmado con la clave de depuración.
            if (publicKey == null && System.getenv("NCI_REQUIRE_RELEASE_KEY") == "1") throw GradleException("Falta NCI_KEYSTORE: no se publica con la clave de depuración.")
            signingConfig = publicKey ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}
