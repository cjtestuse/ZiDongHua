package com.xm.zidonghua.feature.backup.data.smart

internal fun hasDifferentScreenSize(
    currentWidth: Int,
    currentHeight: Int,
    backupWidth: Int,
    backupHeight: Int,
): Boolean {
    val sameOrientation = currentWidth == backupWidth && currentHeight == backupHeight
    val rotatedOrientation = currentWidth == backupHeight && currentHeight == backupWidth

    return !sameOrientation && !rotatedOrientation
}
