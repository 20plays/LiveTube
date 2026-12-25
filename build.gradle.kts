plugins {
    alias(libs.plugins.android.application) apply false
    // Not applied in :app (AGP compiles Kotlin itself); this pins the Kotlin version it uses.
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}
