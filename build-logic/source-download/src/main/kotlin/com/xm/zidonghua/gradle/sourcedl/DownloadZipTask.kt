/*
* Copyright (C) 2024 Kevin Buzeau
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
package com.xm.zidonghua.gradle.sourcedl

import org.gradle.work.DisableCachingByDefault
import org.gradle.api.DefaultTask
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import java.io.File

import java.net.URI
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption

@DisableCachingByDefault(because = "Verifies external archives and maintains local dependency sources")
abstract class DownloadZipTask : DefaultTask() {

    @get:Input
    abstract val projectAccount: Property<String>
    @get:Input
    abstract val projectName: Property<String>
    @get:Input
    abstract val projectVersion: Property<String>

    @get:Input
    abstract val archiveSha256: Property<String>

    @get:OutputFile
    abstract val outputFile: Property<File>

    @TaskAction
    fun download() {
        val zipFile = outputFile.get()
        if (zipFile.isFile && runCatching { verifySourceArchive(zipFile, archiveSha256.get()) }.isSuccess) return
        project.mkdir(zipFile.parentFile)
        val temporary = File(zipFile.parentFile, zipFile.name + ".download")
        try {
            getUrlFromInputs().openConnection().apply {
                connectTimeout = 30_000
                readTimeout = 60_000
            }.getInputStream().use { input -> temporary.outputStream().use { input.copyTo(it) } }
            verifySourceArchive(temporary, archiveSha256.get())
            Files.move(temporary.toPath(), zipFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }

    private fun getUrlFromInputs(): URL =
        URI("https://github.com/${projectAccount.get()}/${projectName.get()}/archive/refs/tags/${projectVersion.get()}.zip")
            .toURL()
}