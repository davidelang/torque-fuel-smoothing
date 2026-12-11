package com.davidlang.torque.fuelsmoothing

import java.io.File
import java.nio.file.Files

/** The one temporary-directory helper. Callers pass a prefix; the directory is under the JVM temp dir. */
internal object TestTemp {
    fun dir(prefix: String): File {
        val root = File(System.getProperty("java.io.tmpdir")).toPath()
        return Files.createTempDirectory(root, prefix).toFile()
    }
}
