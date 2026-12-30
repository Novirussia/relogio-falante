plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "br.relogiofalante"
    compileSdk = 35
    defaultConfig {
        applicationId = "br.relogiofalante"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "1.0.1"
    }
    signingConfigs {
        // Chave fixa de teste: permite instalar uma versao nova por cima da antiga.
        getByName("debug") {
            storeFile = file("teste.keystore")
            storePassword = "android"
            keyAlias = "teste"
            keyPassword = "android"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies { testImplementation("junit:junit:4.13.2") }
