/*
 * Copyright (C) 2025 Kevin Buzeau
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

import com.xm.zidonghua.gradle.convention.tasks.GenerateLegalNotices
import com.xm.zidonghua.gradle.convention.model.AppBuildType
import com.xm.zidonghua.gradle.convention.model.AppFlavour
import com.xm.zidonghua.gradle.convention.extensions.isBuildForVariant
import com.xm.zidonghua.gradle.obfuscation.getExtraActualApplicationId

plugins {
    alias(libs.plugins.zidonghua.androidApplication)
    alias(libs.plugins.zidonghua.androidUnitTest)
    alias(libs.plugins.zidonghua.flavour)
    alias(libs.plugins.zidonghua.obfuscation)
    alias(libs.plugins.zidonghua.buildParameters)
    alias(libs.plugins.zidonghua.hilt)
}

obfuscationConfig {
    obfuscatedApplication {
        create("com.xm.zidonghua.application.ZiDongHuaApplication")
    }
    obfuscatedComponents {
        create("com.xm.zidonghua.scenarios.ScenarioActivity")
        create("com.xm.zidonghua.ZiDongHuaService")
    }

    setup(
        applicationId = "com.xm.zidonghua",
        sourceNamespace = "com.xm.zidonghua",
        appNameResId = "@string/app_name",
        shouldRandomize = buildParameters.randomizeAppId.typedValue &&
                project.isBuildForVariant(AppFlavour.F_DROID),
    )
}

android {
    namespace = "com.xm.zidonghua"

    buildFeatures {
        aidl = true
        viewBinding = true
        buildConfig = true
    }

    defaultConfig {
        applicationId = getExtraActualApplicationId()

        versionCode = 101
        versionName = "0.0.1"
        externalNativeBuild.cmake.arguments.add("-DANDROID_STL=none")
    }

    externalNativeBuild.cmake {
        path = file("src/main/cpp/CMakeLists.txt")
        version = "3.22.1"
    }

    if (project.isBuildForVariant(AppFlavour.F_DROID, AppBuildType.DEBUG)) {
        buildTypes {
            debug {
                applicationIdSuffix = ".debug"
            }
        }
    }

    // Generate per-ABI APKs for fDroid (reduces download size; full APK also produced)
    if (project.isBuildForVariant(AppFlavour.F_DROID)) {
        splits {
            abi {
                isEnable = true
                reset()
                include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
                isUniversalApk = true
            }
        }
    }

    signingConfigs {
        create(AppBuildType.RELEASE.buildTypeName) {
            storeFile = file("./zidonghua.jks")
            storePassword = buildParameters.signingStorePassword.typedValue
            keyAlias = buildParameters.signingKeyAlias.typedValue
            keyPassword = buildParameters.signingKeyPassword.typedValue
        }
    }

}

// Assign unique versionCodes per ABI for fDroid multi-APK publishing
if (project.isBuildForVariant(AppFlavour.F_DROID)) {
    androidComponents.onVariants { variant ->
        variant.outputs.forEach { output ->
            val abiFilter = output.filters
                .find { it.filterType == com.android.build.api.variant.FilterConfiguration.FilterType.ABI }
                ?.identifier
            val abiVersionCode = when (abiFilter) {
                "armeabi-v7a" -> 1
                "arm64-v8a"   -> 2
                "x86"         -> 3
                "x86_64"      -> 4
                else          -> 0  // universal
            }
            val baseVersionCode = output.versionCode.get()
            output.versionCode.set(baseVersionCode * 10_000 + abiVersionCode)
        }
    }
}

// Apply signature convention after declaring the signingConfigs
apply(plugin = libs.plugins.zidonghua.androidSigning.get().pluginId)

dependencies {
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.androidx.appCompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.room.runtime)
    implementation(project(":core:smart:database"))
    implementation(libs.androidx.recyclerView)
    implementation(libs.androidx.fragment.ktx)

    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    implementation(libs.google.material)

    implementation(project(":core:common:accessibility"))
    implementation(project(":core:common:actions"))
    implementation(project(":core:common:base"))
    implementation(project(":core:common:bitmaps"))
    implementation(project(":core:common:display"))
    implementation(project(":core:common:overlays"))
    implementation(project(":core:common:permissions"))
    implementation(project(":core:common:quality"))
    implementation(project(":core:common:settings"))
    implementation(project(":core:common:ui"))
    implementation(project(":core:smart:detection"))
    implementation(project(":core:smart:detection-models"))
    implementation(project(":core:smart:domain"))
    implementation(project(":core:smart:processing"))

    implementation(project(":feature:backup"))
    implementation(project(":feature:notifications"))
    implementation(project(":feature:quick-settings-tile"))
    implementation(project(":feature:smart-config"))
    implementation(project(":feature:smart-debugging"))
    implementation(project(":feature:help"))
}

// Modified 2026-11-28: package the exact public licenses without duplicate source assets.
val generateLegalNotices = tasks.register<GenerateLegalNotices>("generateLegalNotices") {
    sourceDocuments.from(
        rootProject.file("LICENSE"),
        rootProject.file("THIRD_PARTY_NOTICES.md"),
        rootProject.file("documentation/third-party/runtime-components.json"),
        rootProject.fileTree("documentation/third-party") { include("*.txt") },
    )
    outputDirectory.set(layout.buildDirectory.dir("generated/legal-notices"))
}
androidComponents.onVariants { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(generateLegalNotices, GenerateLegalNotices::outputDirectory)
}
