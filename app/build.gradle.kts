
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.royaleai.assistant"
    compileSdk = 35

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    defaultConfig {
        applicationId = "com.royaleai.assistant"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // On-device language model runtime (Qwen / LiteRT-LM).
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.18.0")
    // Vision / classical ML runtime; kept separate from LiteRT-LM.
    implementation("com.google.ai.edge.litert:litert:2.4.0")
    testImplementation("junit:junit:4.13.2")
}
