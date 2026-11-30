plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

tasks.register<PushAndTag>("pushAndTag") {
    // A failing unit test fails these tasks, so the release is not committed, pushed or tagged
    dependsOn(
        ":core:testDebugUnitTest",
        ":core-monetization-billing:testDebugUnitTest",
        ":core-monetization-ads:testDebugUnitTest",
    )
}
