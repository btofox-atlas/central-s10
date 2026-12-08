import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// A chave de assinatura fica FORA do repositorio (pasta ..\chaves). Sem ela as atualizacoes nao instalam.
val arqChave = rootProject.file("../chaves/assinatura.properties")
val chave = Properties().apply { if (arqChave.exists()) arqChave.inputStream().use { load(it) } }

android {
    namespace = "com.centrals10.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.centrals10.app"
        minSdk = 26
        targetSdk = 35
        versionCode = (project.findProperty("versaoCodigo") as String).toInt()
        versionName = project.findProperty("versaoNome") as String
        buildConfigField("String", "REPO_GITHUB", "\"${project.findProperty("repoGithub") ?: ""}\"")
    }

    buildFeatures { buildConfig = true }

    signingConfigs {
        create("release") {
            if (arqChave.exists()) {
                storeFile = rootProject.file("../chaves/" + chave.getProperty("arquivo"))
                storePassword = chave.getProperty("senha")
                keyAlias = chave.getProperty("apelido")
                keyPassword = chave.getProperty("senha")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    testOptions { unitTests.isReturnDefaultValues = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
