import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// Загружаем keystore.properties (локально, файл в .gitignore)
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(keystorePropertiesFile.inputStream())
}

android {
    namespace = "com.kosmos86.urizzworkguide"
    compileSdk { version = release(37) }

    signingConfigs {
        create("release") {
            // Приоритет 1: keystore.properties (локально)
            if (keystorePropertiesFile.exists()) {
                storeFile = rootProject.file(keystoreProperties["storeFile"] as String)
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
            } else {
                // Приоритет 2: переменные окружения (CI GitHub Actions)
                val keystorePath = System.getenv("SIGNING_KEY_PATH") ?: "my-release.jks"
                val keyFile = rootProject.file(keystorePath)
                if (keyFile.exists()) {
                    storeFile = keyFile
                    storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                    keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                    keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
                }
            }
        }

        androidComponents {
            onVariants { variant ->
                variant.outputs.forEach { output ->
                    if (output is com.android.build.api.variant.impl.VariantOutputImpl) {
                        output.outputFileName.set("URIZZ_ProfUchet.apk")
                    }
                }
            }
        }
    }

    defaultConfig {
        applicationId = "com.kosmos86.urizzworkguide"
        minSdk = 26
        targetSdk = 37
        versionCode = 5
        versionName = "1.2"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        viewBinding = true
    }

    buildTypes {
        debug {
            // Подписываем debug тем же ключом, что и release.
            // Это позволяет ставить debug-сборку из Studio поверх release-версии
            // из Яндекс.Диска без конфликта и без потери данных.
            // Применяется только если есть keystore.properties (локально).
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        release {
            signingConfig = signingConfigs.getByName("release")
//            optimization {
//                enable = true
//                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
//            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

}

dependencies {
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}