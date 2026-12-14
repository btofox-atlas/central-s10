import java.util.Properties

plugins { id("com.android.application") }

// App minúsculo "Assistente S10": escolhido como "Aplicação Navi" no rádio, o botão NAVI abre ele, que chama o
// assistente da Central e fecha na hora. Vai DENTRO do APK da Central (botão "Instalar o Assistente S10").
val arqChave = rootProject.file("../chaves/assinatura.properties")
val chave = Properties().apply { if (arqChave.exists()) arqChave.inputStream().use { load(it) } }

android {
    namespace = "com.centrals10.assistente"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.centrals10.assistente"
        minSdk = 26
        targetSdk = 35
        versionCode = (project.findProperty("assistenteVersao") as String).toInt()
        versionName = project.findProperty("assistenteVersao") as String
    }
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
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("release") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
