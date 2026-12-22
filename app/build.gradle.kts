import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    id("kotlin-parcelize")
}

android {
    namespace = "us.webmy.coresdkdemo"
    compileSdk = CompileSdkVersion
    compileSdkMinor = CompileSdkMinorVersion

    defaultConfig {
        applicationId = namespace

        minSdk = MinSdkVersion
        targetSdk = TargetSdkVersion

        versionCode = 1
        versionName = computeVersionName()
    }
    buildFeatures {
        buildConfig = true
        compose = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
}

kotlin {
    compilerOptions {
        languageVersion = KotlinVersion.KOTLIN_2_2
    }
}

dependencies {
    implementation(project(":core"))
}
