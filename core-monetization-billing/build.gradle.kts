import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
}

android {
    namespace = "us.webmy.core.monetization.billing"

    compileSdk = CompileSdkVersion
    compileSdkMinor = CompileSdkMinorVersion

    defaultConfig {
        minSdk = MinSdkVersion
    }

    publishing {
        singleVariant("release")
    }

    // Android framework calls in JVM unit tests return 0/false/null instead of throwing
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        languageVersion = KotlinVersion.KOTLIN_2_2
        freeCompilerArgs.add("-opt-in=us.webmy.core.internal.InternalWebmyApi")
    }
}

dependencies {
    api(project(":core"))

    implementation(libs.billingclient)
    implementation(libs.facebook)
    implementation(libs.apphud)

    testImplementation(libs.junit)
}

configureMavenPublishing("core-monetization-billing")
