package com.xm.zidonghua.feature.smart.debugging.utils

import android.annotation.SuppressLint

@SuppressLint("DefaultLocale")
internal fun Double.formatDebugConfidenceRate(): String =
    "${String.format("%.2f", (this * 100).coerceIn(0.0, 100.0))} % "
