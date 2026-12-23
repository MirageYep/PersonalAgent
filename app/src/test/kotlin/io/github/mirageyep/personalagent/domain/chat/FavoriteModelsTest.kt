package io.github.mirageyep.personalagent.domain.chat

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.testing.testModel
import io.github.mirageyep.personalagent.testing.testProvider
import org.junit.Test

class FavoriteModelsTest {
    private val providers = listOf(testProvider(), testProvider("off", enabled = false))

    private fun favorite(id: String, name: String = id, providerId: String = "p1", enabled: Boolean = true) =
        testModel(id, providerId, displayName = name, enabled = enabled).copy(favorite = true)

    @Test
    fun `favorites that can be used, by name whatever the case`() {
        val models =
            listOf(
                favorite("1", "beta"),
                testModel("2", displayName = "Alpha"),
                favorite("3", "Gamma"),
                favorite("4", "alpha two"),
                favorite("5", "Delta", enabled = false),
                favorite("6", "Epsilon", providerId = "off"),
                favorite("7", "Zeta", providerId = "deleted")
            )
        assertThat(FavoriteModels.of(models, providers).map { it.id }).containsExactly("4", "1", "3").inOrder()
    }

    @Test
    fun `equal names keep their order, so each one gets its turn`() {
        val models = listOf(favorite("b", "Same"), favorite("a", "same"), favorite("c", "Same"))
        val list = FavoriteModels.of(models, providers)
        assertThat(list.map { it.id }).containsExactly("b", "a", "c").inOrder()
        assertThat(generateSequence("b") { FavoriteModels.next(list, it)?.id }.take(4).toList())
            .containsExactly("b", "a", "c", "b").inOrder()
    }

    @Test
    fun `goes round, and starts at the front when the default is no favorite`() {
        val list = listOf(favorite("a"), favorite("b"))

        fun next(current: String?) = FavoriteModels.next(list, current)?.id
        assertThat(next("a")).isEqualTo("b")
        assertThat(next("b")).isEqualTo("a")
        assertThat(next("other")).isEqualTo("a")
        assertThat(next(null)).isEqualTo("a")
    }

    @Test
    fun `without another favorite there is no next one`() {
        val only = listOf(favorite("a"))
        assertThat(FavoriteModels.next(only, "a")).isNull()
        assertThat(FavoriteModels.next(only, "other")?.id).isEqualTo("a")
        assertThat(FavoriteModels.next(emptyList(), "a")).isNull()
        assertThat(FavoriteModels.next(emptyList(), null)).isNull()
    }
}
