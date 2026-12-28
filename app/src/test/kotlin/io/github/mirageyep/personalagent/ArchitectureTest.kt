package io.github.mirageyep.personalagent

import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.Test

/**
 * Enforces the package layering from docs/PLAN.md Section 3.2 in the single :app module:
 * - domain/ is pure Kotlin: no Android, AndroidX, data, feature or di imports.
 * - feature/ never reaches into data/ directly (it goes through domain/).
 * - core/ never depends on feature/.
 * - Tools and the Termux bridge never reach secrets (PLAN §9.2.7).
 * - Only one place knows the QR code library, and only one the camera library (PLAN §9.4.24).
 */
class ArchitectureTest {
    private val root = File("src/main/kotlin/io/github/mirageyep/personalagent")
    private val base = "io.github.mirageyep.personalagent"

    private fun importsIn(layer: String): Map<File, List<String>> {
        val dir = File(root, layer)
        if (!dir.exists()) return emptyMap()
        return dir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .associateWith { file ->
                file.readLines().map {
                    it.trim()
                }.filter { it.startsWith("import ") }.map { it.removePrefix("import ").trim() }
            }
    }

    private fun assertNoImports(layer: String, forbiddenPrefixes: List<String>) {
        val violations =
            importsIn(layer).flatMap { (file, imports) ->
                imports.filter { imp -> forbiddenPrefixes.any { imp.startsWith(it) } }.map { "${file.name}: $it" }
            }
        assertWithMessage("Forbidden imports in $layer/").that(violations).isEmpty()
    }

    @Test
    fun `source root exists`() {
        assertWithMessage("run from the app module directory").that(root.isDirectory).isTrue()
    }

    @Test
    fun `domain is free of android and outer layers`() {
        assertNoImports(
            "domain",
            listOf("android.", "androidx.", "$base.data.", "$base.feature.", "$base.di.", "$base.core.ui.")
        )
    }

    @Test
    fun `features do not use the data layer directly`() {
        assertNoImports("feature", listOf("$base.data."))
    }

    @Test
    fun `core does not depend on features`() {
        assertNoImports("core", listOf("$base.feature."))
    }

    @Test
    fun `tools never reach secrets`() {
        assertNoImports("domain/tools", listOf("$base.core.security."))
        assertNoImports("data/termux", listOf("$base.core.security."))
        assertNoImports("data/web", listOf("$base.core.security."))
    }

    @Test
    fun `the web client is separate from the provider client`() {
        assertNoImports("data/web", listOf("$base.data.llm."))
    }

    @Test
    fun `price lists are read without providers and secrets`() {
        assertNoImports("data/catalog", listOf("$base.data.llm.", "$base.core.security."))
    }

    @Test
    fun `QR codes and the camera stay in their places`() {
        assertOnlyIn("core/qr", "com.google.zxing.")
        assertOnlyIn("feature/providers", "androidx.camera.")
    }

    @Test
    fun `the lock and the encryption stay in their places`() {
        assertOnlyIn("core/ui", "android.hardware.biometrics.BiometricPrompt")
        assertOnlyIn("core/security", "com.google.crypto.tink.")
    }

    @Test
    fun `listening and speaking stay in their place`() {
        assertOnlyIn("data/speech", "android.speech.")
    }

    @Test
    fun `widgets stay in their place`() {
        assertOnlyIn("data/widget", "android.appwidget.")
    }

    private fun assertOnlyIn(layer: String, prefix: String) {
        val users =
            importsIn("").filterValues { imports -> imports.any { it.startsWith(prefix) } }.keys
                .map { it.relativeTo(root).parent }
        assertWithMessage("Packages that import $prefix").that(users.toSet()).containsExactly(layer)
    }
}
