package io.github.mirageyep.personalagent.domain.tools.shell

/**
 * The wrapper script, read from the Java resource `termux/cupcake.sh`. The JVM tests run this same file with a real
 * bash (`TermuxScriptTest`).
 */
object ShellScript {
    val text: String by lazy {
        val stream =
            checkNotNull(ShellScript::class.java.getResourceAsStream("/termux/cupcake.sh")) { "cupcake.sh is missing" }
        stream.bufferedReader().use { it.readText() }
    }
}
