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

    // ==========================================
    // ПОДПИСЬ (release)
    // ==========================================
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
            // Явно указываем тип хранилища — иначе Gradle может читать PKCS12 как JKS
            // и получить "keystore password was incorrect" даже при правильном пароле.
            storeType = "PKCS12"

            // Включаем все схемы подписи (v1/v2/v3) для совместимости
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    defaultConfig {
        applicationId = "com.kosmos86.urizzworkguide"
        minSdk = 26
        targetSdk = 37
        versionCode = 10
        versionName = "1.6.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        viewBinding = true
    }

    testOptions {
        unitTests {
            // Robolectric нужны ресурсы приложения для создания SQLite в тестах
            isIncludeAndroidResources = true
        }
    }

    buildTypes {
        debug {
            // Локально (при наличии keystore.properties) подписываем debug тем же ключом,
            // что и release. Это позволяет ставить debug-сборку из Studio поверх release-версии
            // из Яндекс.Диска без конфликта и без потери данных.
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        release {
            signingConfig = signingConfigs.getByName("release")
            // optimization отключён — R8 «съедал» классы, из-за чего приложение падало при запуске
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

// ==========================================
// ПЕРЕИМЕНОВАНИЕ APK (верхний уровень скрипта — receiver типа Project)
// ==========================================
androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            if (output is com.android.build.api.variant.impl.VariantOutputImpl) {
                output.outputFileName.set("URIZZ_ProfUchet.apk")
            }
        }
    }
}

dependencies {
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.ui.text)
    implementation(libs.material)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core-ktx:1.6.1")
    testImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}
