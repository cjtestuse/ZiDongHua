plugins {
    alias(libs.plugins.zidonghua.androidLibrary)
    alias(libs.plugins.zidonghua.androidUnitTest)
    alias(libs.plugins.zidonghua.flavour)
    alias(libs.plugins.zidonghua.hilt)
}
android {
    namespace = "com.xm.zidonghua.feature.help"
    buildFeatures.viewBinding = true
}
dependencies {
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.appCompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.recyclerView)
    implementation(libs.androidx.viewpager2)
    implementation(libs.google.material)
    implementation(project(":core:common:base"))
    implementation(project(":core:common:overlays"))
    implementation(project(":core:common:ui"))
}
