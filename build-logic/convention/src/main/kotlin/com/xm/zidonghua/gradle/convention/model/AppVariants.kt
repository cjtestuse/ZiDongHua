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
package com.xm.zidonghua.gradle.convention.model

/** Gradle build types for ZiDongHua */
enum class AppBuildType(val buildTypeName: String) {
    DEBUG("debug"),
    RELEASE("release");
}

/** Gradle flavour dimension for ZiDongHua versions */
enum class AppDimension(val flavourDimensionName: String) {
    VERSION("version");
}

/** Gradle flavours for ZiDongHua. */
enum class AppFlavour(val flavourName: String, val dimension: AppDimension) {
    /** Gradle flavour for FOSS fDroid ZiDongHua. */
    F_DROID("fDroid", AppDimension.VERSION);
}
