package com.scancade.scanner.desktop

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Hands a downloaded update over to its installer (installer.iss), which knows what to do from these words. */
object UpdateInstaller {

    /**
     * Starts the installer without its pages. It waits until Scancade is closed, puts the new version in its place
     * and opens it. Blocks for a moment, to notice an installer that can't run while Scancade is still here to say so.
     */
    fun start(setup: File) {
        val installer = ProcessBuilder(setup.path, "/SILENT", "/UPDATING")
            .directory(setup.parentFile)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        if (installer.waitFor(MOMENT_MS, TimeUnit.MILLISECONDS)) throw IOException("the installer stopped with code ${installer.exitValue()}")
    }

    private const val MOMENT_MS = 1_500L
}
