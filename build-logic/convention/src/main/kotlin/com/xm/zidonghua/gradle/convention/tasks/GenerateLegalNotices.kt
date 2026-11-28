/* Copyright (C) 2026 ZiDongHua contributors. SPDX-License-Identifier: GPL-3.0-or-later */
package com.xm.zidonghua.gradle.convention.tasks

import groovy.json.JsonSlurper
import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

@CacheableTask
abstract class GenerateLegalNotices : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceDocuments: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val output = outputDirectory.get().file("legal/OPEN_SOURCE_NOTICES.txt").asFile
        output.parentFile.mkdirs()
        output.writeText(sourceDocuments.files.sortedBy { it.name }.joinToString("\n\n") {
            val (title, body) = document(it)
            title + "\n" + "=".repeat(40) + "\n" + body
        }, Charsets.UTF_8)
    }

    private fun document(file: File): Pair<String, String> {
        if (file.name == "runtime-components.json") {
            val metadata = JsonSlurper().parse(file, "UTF-8") as Map<*, *>
            val components = metadata["components"] as List<*>
            val text = components.joinToString("\n\n") { value ->
                val component = value as Map<*, *>
                val licenses = (component["licenses"] as List<*>).joinToString(" / ") {
                    (it as Map<*, *>)["spdx"].toString()
                }
                "${component["group"]}:${component["name"]} ${component["version"]}\n许可：$licenses"
            }
            return "运行依赖与版本" to text
        }
        val text = file.readText(Charsets.UTF_8)
        if (file.extension == "md") {
            val readable = text.lineSequence().mapNotNull { line ->
                when {
                    line.startsWith("| ---") -> null
                    line.startsWith("| 组件 |") -> null
                    line.startsWith("|") -> line.trim('|', ' ').split('|').joinToString("\n") { it.trim() } + "\n"
                    else -> line.trimStart('#', ' ')
                }
            }.joinToString("\n").replace(Regex("\\[([^]]+)]\\(([^)]+)\\)")) {
                it.groupValues[1] + " (" + it.groupValues[2] + ")"
            }
            return "第三方组件与归属" to readable
        }
        val title = if (file.name == "LICENSE") "GNU GPL v3 许可全文" else file.name.removeSuffix(".txt").replace("-LICENSE", " 许可")
        return title to text
    }
}
