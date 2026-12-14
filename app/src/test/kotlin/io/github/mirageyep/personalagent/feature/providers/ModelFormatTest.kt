package io.github.mirageyep.personalagent.feature.providers

import com.google.common.truth.Truth.assertThat
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import org.junit.Test

class ModelFormatTest {
    @Test
    fun tokens() {
        assertThat(ModelFormat.tokens(1_000_000)).isEqualTo("1M")
        assertThat(ModelFormat.tokens(1_050_000)).isEqualTo("1.05M")
        assertThat(ModelFormat.tokens(200_000)).isEqualTo("200K")
        assertThat(ModelFormat.tokens(32_768)).isEqualTo("33K")
        assertThat(ModelFormat.tokens(512)).isEqualTo("512")
    }

    @Test
    fun price() {
        assertThat(ModelFormat.price(ModelPricing(4.0, 20.0))).isEqualTo("$4/$20")
        assertThat(ModelFormat.price(ModelPricing(0.1, 0.5))).isEqualTo("$0.1/$0.5")
        assertThat(ModelFormat.price(ModelPricing(0.075, 0.3))).isEqualTo("$0.08/$0.3")
        assertThat(ModelFormat.price(ModelPricing(1.0, null))).isNull()
        assertThat(ModelFormat.price(null)).isNull()
        assertThat(modelMeta(1_000_000, ModelPricing(4.0, 20.0))).isEqualTo("1M · $4/$20")
        assertThat(modelMeta(null, null)).isEmpty()
    }

    @Test
    fun host() {
        assertThat(ModelFormat.host("https://api.anthropic.com/v1")).isEqualTo("api.anthropic.com")
        assertThat(ModelFormat.host("http://192.168.1.20:11434/v1")).isEqualTo("192.168.1.20:11434")
        assertThat(ModelFormat.host("not a url")).isEqualTo("not a url")
    }
}
