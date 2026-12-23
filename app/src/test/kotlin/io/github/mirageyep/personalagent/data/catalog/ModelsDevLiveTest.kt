package io.github.mirageyep.personalagent.data.catalog

import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.domain.pricing.PriceHost
import io.github.mirageyep.personalagent.domain.pricing.PriceListResult
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Optional check of the real lists at models.dev, without a key. Skipped unless `PA_LIVE_MODELS_DEV=1`; never runs in
 * CI. Worth a run before each release: the format is experimental, and vendors change their prices.
 */
class ModelsDevLiveTest {
    @Before
    fun requireSwitch() = assumeTrue("PA_LIVE_MODELS_DEV not set", System.getenv("PA_LIVE_MODELS_DEV") == "1")

    @Test
    fun `every list can be read and agrees with our catalog`() = runBlocking {
        val client = ModelsDevClient.create("Cupcake/test", debugLogging = false)
        val catalog = CatalogParser.models(File("src/main/assets/catalog/models.json").readText()).models
        val differences = ArrayList<String>()
        for (host in PriceHost.entries) {
            val result = client.fetch(host.listId, LocalDate.now())
            assertWithMessage(host.listId).that(result).isInstanceOf(PriceListResult.Ok::class.java)
            val list = (result as PriceListResult.Ok).models
            for (model in catalog.filter { it.presetId == host.presetId }) {
                val ours = model.pricing ?: continue
                val theirs = list[model.modelId]?.pricing
                val same = theirs?.copy(cacheWritePerMTok = theirs.cacheWritePerMTok ?: ours.cacheWritePerMTok) == ours
                if (!same) differences += "${model.modelId}: ours $ours, theirs $theirs"
            }
        }
        assertWithMessage("prices that differ").that(differences).isEmpty()
    }
}
