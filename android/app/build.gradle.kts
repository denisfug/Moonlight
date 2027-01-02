import java.util.Base64

plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.serialization")
    kotlin("kapt")
}

// Chave própria: só existe fora do código, no segredo CHAVE do GitHub ("senha:arquivo em base64").
// Com ela o app sai como com.moonlight.android; sem ela (testes), sai com a chave pública de testes.
val ownKey = System.getenv("CHAVE")?.trim()?.takeIf { ':' in it }

android {
    namespace = "com.moonlight.android"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.moonlight.android"
        minSdk = 26          // Android 8.0 — ExoPlayer, MediaSession, Picture-in-Picture
        targetSdk = 34
        versionCode = 202
        versionName = "02.02"
    }

    // Assinatura de debug FIXA (versionada). Sem isto cada build da CI gerava uma
    // chave aleatória: o SHA-1 mudava sempre, então o login Google (que
    // identifica o app por pacote + SHA-1) nunca podia funcionar, e o Android
    // recusava instalar uma versão por cima da outra.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (ownKey != null) create("own") {
            val f = File(System.getenv("RUNNER_TEMP") ?: System.getProperty("java.io.tmpdir"), "moonlight.p12")
            f.writeBytes(Base64.getMimeDecoder().decode(ownKey.substringAfter(':')))
            storeFile = f
            storeType = "PKCS12"
            storePassword = ownKey.substringBefore(':')
            keyAlias = "moonlight"
            keyPassword = ownKey.substringBefore(':')
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            // É a versão que vai para o celular: otimizada pelo R8 e sem o modo de
            // depuração, que deixa o Compose várias vezes mais lento. Mantém o mesmo
            // pacote e assinatura do APK de testes para instalar por cima.
            if (ownKey == null) applicationIdSuffix = ".debug"
            signingConfig = signingConfigs.getByName(if (ownKey == null) "debug" else "own")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    buildFeatures {
        compose = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.8"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true   // exigido pelo NewPipeExtractor
    }
    kotlinOptions {
        jvmTarget = "17"
        // O NewPipeExtractor sai compilado com um Kotlin mais novo; só usamos ele
        // via Java (data/online/YtBridge.java), então o metadata não importa.
        freeCompilerArgs += "-Xskip-metadata-version-check"
        // Compose só redesenha o que mudou de verdade, mesmo em telas que recebem listas.
        freeCompilerArgs += listOf("-P", "plugin:androidx.compose.compiler.plugins.kotlin:experimentalStrongSkipping=true")
    }
    packaging {
        resources.excludes += setOf("META-INF/AL2.0", "META-INF/LGPL2.1", "META-INF/DEPENDENCIES",
            "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/INDEX.LIST")
    }

    testOptions {
        unitTests.all {
            // Sem isso, a CI mostra só "BUILD SUCCESSFUL" mesmo se os testes
            // nunca rodarem de verdade (ex.: 0 testes encontrados também é
            // "sucesso" para o Gradle) — aqui o log mostra cada teste.
            it.testLogging {
                events("passed", "skipped", "failed")
                showStandardStreams = false
            }
        }
    }
}

configurations.all {
    resolutionStrategy.force(
        "org.jetbrains.kotlin:kotlin-stdlib:1.9.22",
        "org.jetbrains.kotlin:kotlin-stdlib-jdk7:1.9.22",
        "org.jetbrains.kotlin:kotlin-stdlib-jdk8:1.9.22"
    )
}

dependencies {
    // Pré-compila as telas (src/main/baseline-prof.txt) em vez de interpretar no primeiro uso.
    implementation("androidx.profileinstaller:profileinstaller:1.3.1")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.0.4")

    // YouTube Music (busca + áudio via InnerTube), GPL-3.0 — ver NOTICE.md
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.2")
    implementation("com.github.TeamNewPipe:nanojson:e9d656ddb49a412a5a0a5d5ef20ca7ef09549996")   // a mesma que o extrator usa
    // Blur de vidro na barra/mini-player, Apache-2.0
    implementation("dev.chrisbanes.haze:haze:0.6.2")

    // AndroidX core
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.7.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")

    // Jetpack Compose
    val composeBom = platform("androidx.compose:compose-bom:2024.02.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.navigation:navigation-compose:2.7.7")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Media3 / ExoPlayer
    implementation("androidx.media3:media3-exoplayer:1.3.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.3.0")
    implementation("androidx.media3:media3-session:1.3.0")
    implementation("androidx.media3:media3-ui:1.3.0")
    implementation("androidx.media3:media3-cast:1.3.0")   // vídeo na TV (Chromecast)

    // Networking
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")

    // Google Sign-In (OAuth oficial — login + escopo youtube.readonly)
    implementation("com.google.android.gms:play-services-auth:21.0.0")

    // QR Code para conectar o celular na TV, Apache-2.0
    implementation("com.google.zxing:core:3.5.3")

    // Image loading
    implementation("io.coil-kt:coil-compose:2.5.0")

    // DataStore for preferences
    implementation("androidx.datastore:datastore-preferences:1.0.0")

    // Room for library/history
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    kapt("androidx.room:room-compiler:2.6.1")

    // Testes unitários JVM (auditoria YouTube Music, dez/2026): não existia
    // NENHUMA dependência de teste no módulo Android antes disto — o pedido
    // explícito era "testes reproduzíveis... use mocks para respostas de API
    // e erros de auth", então aqui ficam só as deps necessárias para isso,
    // sem Robolectric/instrumentação (que exigiria emulador na CI).
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
