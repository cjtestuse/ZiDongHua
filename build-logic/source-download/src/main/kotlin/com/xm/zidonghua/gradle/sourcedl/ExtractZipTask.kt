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
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

@DisableCachingByDefault(because = "Verifies external archives and maintains local dependency sources")
abstract class ExtractZipTask : DefaultTask() {

    @get:Input
    abstract val sourceVersion: Property<String>
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val inputZipFile: Property<File>
    @get:Input
    abstract val archiveSha256: Property<String>

    @get:Input
    abstract val fileFiltersRegexes: ListProperty<String>
    @get:Input
    abstract val foldersMapping: MapProperty<String, String>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun extract() {
        verifySourceArchive(inputZipFile.get(), archiveSha256.get())
        val marker = sourceVersion.get() + "\n" + archiveSha256.get()
        val outputDir = outputDirectory.get()

        val sourceCodeVersionFile = project.file("${outputDir.asFile.path}/version.txt")
        // Gradle already checks the output directory for up-to-date execution.
        // When this task runs, restore the verified archive instead of trusting an old marker.
        if (outputDir.asFile.exists()) project.delete(outputDir)
        project.mkdir(outputDir)


        val filters = fileFiltersRegexes.get().map { Regex(it) }
        val mapping = foldersMapping.get()

        ZipFile(inputZipFile.get()).use { zipFile ->
            zipFile.entries().asSequence().forEach { entry ->
                zipFile.copyZipEntryIfNeeded(entry, outputDir.asFile, filters, mapping)
            }
        }

        project.file(sourceCodeVersionFile.toPath())
            .writeText(marker)
    }

    private fun ZipFile.copyZipEntryIfNeeded(entry: ZipEntry, outputDir: File, filters: List<Regex>, mapping: Map<String, String>) {
        if (entry.isDirectory) return
        var entryPath = entry.name.split("/").drop(1).joinToString("/")

        // Filters unwanted files
        if (filters.isNotEmpty() && !entryPath.matchFilters(filters)) return

        // Map to new folder if needed
        entryPath.getMapping(mapping)?.let { (toReplace, replacement) ->
            entryPath = entryPath.replace(toReplace, replacement)
        }

        sourceEntryTarget(outputDir, entryPath).let { outputFile ->
            project.mkdir(outputFile.parentFile.toPath())
            getInputStream(entry).use { input ->
                FileOutputStream(outputFile).use { output ->
                    input.copyTo(output)
                }
            }
        }
    }

    private fun String.matchFilters(filters: List<Regex>): Boolean =
        filters.find { filter -> matches(filter) } != null

    private fun String.getMapping(mapping: Map<String, String>): Pair<String, String>? {
        mapping.forEach { (toReplace, replacement) ->
            if (startsWith(toReplace)) return toReplace to replacement
        }

        return null
    }
}