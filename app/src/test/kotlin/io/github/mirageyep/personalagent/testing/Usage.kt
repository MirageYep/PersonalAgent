package io.github.mirageyep.personalagent.testing

import io.github.mirageyep.personalagent.domain.llm.TokenSums
import io.github.mirageyep.personalagent.domain.model.UsageEvent
import io.github.mirageyep.personalagent.domain.repository.UsageRepository
import io.github.mirageyep.personalagent.domain.usage.UsageStretch
import io.github.mirageyep.personalagent.domain.usage.UsageSum
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** What the usage query must give, counted call by call. [longAbove]: the long-prompt limit of the call's model. */
fun countUsage(
    events: List<UsageEvent>,
    day: (Long) -> LocalDate,
    longAbove: (UsageEvent) -> Int? = { null }
): List<UsageSum> = events.groupBy { e ->
    val long = longAbove(e)?.let { (e.usage.inputTokens ?: 0) > it } ?: false
    UsageSum(
        day(e.at), e.purpose, e.providerId, e.modelIdSnapshot, e.costUsd != null, long, 0, 0, 0.0, TokenSums()
    )
}.map { (key, group) ->
    key.copy(
        calls = group.size,
        silent = group.count { it.usage.inputTokens == null && it.usage.outputTokens == null },
        costUsd = group.sumOf { it.costUsd ?: 0.0 },
        tokens = group.map { TokenSums.of(it.usage) }.reduce(TokenSums::plus)
    )
}

class MemUsage(vararg initial: UsageEvent, private val longAbove: (UsageEvent) -> Int? = { null }) : UsageRepository {
    val rows = MutableStateFlow(initial.toList())
    val events: List<UsageEvent> get() = rows.value

    override suspend fun record(event: UsageEvent) = rows.update { it + event }

    override fun observeFirst(): Flow<Long?> = rows.map { all -> all.minOfOrNull { it.at } }

    override fun observeSums(stretches: List<UsageStretch>): Flow<List<UsageSum>> = rows.map { all ->
        stretches.flatMap { s ->
            val zone = ZoneOffset.ofTotalSeconds((s.offsetMillis / 1_000).toInt())
            val part = all.filter { it.at >= s.from && it.at < s.until }
            countUsage(part, { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }, longAbove)
        }
    }

    override suspend fun page(from: Long, until: Long, after: UsageEvent?, limit: Int): List<UsageEvent> {
        val sorted = rows.value.filter { it.at in from..<until }.sortedWith(compareBy({ it.at }, { it.id }))
        val start = after?.let { a -> sorted.indexOfFirst { it.id == a.id } + 1 } ?: 0
        return sorted.drop(start).take(limit)
    }
}
