package tech.shaffersoftworks.remotescreens.player.data.device

import timber.log.Timber
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/** Long enough for someone to answer the root manager's prompt. */
private const val ROOT_TIMEOUT_SECONDS = 60L

/** Runs fixed commands as root. */
interface RootShell {
    /** Runs [commands] in order. False when root was refused or did not answer; throws when there is no `su`. */
    fun run(commands: List<String>): Boolean
}

/**
 * Writes the commands to the standard input of `su`, which Magisk, KernelSU and Android's own `su` all accept; their
 * command-line options differ.
 */
class SuRootShell @Inject constructor() : RootShell {
    override fun run(commands: List<String>): Boolean {
        val process = ProcessBuilder("su").redirectErrorStream(true).start()

        try {
            val script = listOf("[ \"$(id -u)\" = 0 ] || exit 1") + commands + "exit 0"
            val input = script.joinToString(separator = "\n", postfix = "\n")
            process.outputStream.bufferedWriter().use { writer -> writer.write(input) }

            if (!process.waitFor(ROOT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                Timber.w("su did not answer in time")

                return false
            }

            val output = process.inputStream.bufferedReader().readText().trim()

            if (output.isNotEmpty()) Timber.i("su: %s", output)

            return process.exitValue() == 0
        } finally {
            process.destroy()
        }
    }
}
