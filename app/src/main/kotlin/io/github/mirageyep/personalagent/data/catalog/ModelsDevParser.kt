package io.github.mirageyep.personalagent.data.catalog

import io.github.mirageyep.personalagent.domain.model.LongPromptPrice
import io.github.mirageyep.personalagent.domain.model.ModelPricing
import io.github.mirageyep.personalagent.domain.pricing.ListedModel
import io.github.mirageyep.personalagent.domain.pricing.PriceNote
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reads a provider's file from models.dev, format 2 (PLAN §9.4.22): prices in USD per million tokens, with rules for
 * special cases. The order is upstream's: overrides that apply are merged field by field, then every multiplier that
 * applies is used, and a rule with an unknown condition is skipped.
 *
 * The result is the price of the requests the app makes: standard tier, no batch, worldwide address, a normal hour and
 * a short prompt. A model that does not fit is left out, because a wrong price is worse than none.
 */
object ModelsDevParser {
    /** Null when [text] is not such a file, or none of its models can be read. */
    fun parse(text: String, today: LocalDate): Map<String, ListedModel>? {
        val root =
            try {
                Json.parseToJsonElement(text) as? JsonObject
            } catch (e: SerializationException) {
                null
            }
        val models = root?.get("models") as? JsonObject ?: return null
        return models.mapNotNull { (id, entry) -> model(id, entry as? JsonObject, today) }
            .associateBy { it.id }
            .ifEmpty { null }
    }

    private fun model(id: String, entry: JsonObject?, today: LocalDate): ListedModel? {
        val cost = Cost.of(entry) ?: return null
        val request = Request(context = 1, today, specialHours = false)
        val normal = cost.price(request) { it is Span.Always } ?: return null
        val long =
            cost.contextLimits.firstNotNullOfOrNull { limit ->
                cost.price(request.copy(context = limit + 1)) { it is Span.Always }
                    ?.takeIf { it != normal }
                    ?.let { LongPromptPrice(limit, ratio(it.input, normal.input), ratio(it.output, normal.output)) }
            }
        if (long != null && (long.inputFactor !in FACTORS || long.outputFactor !in FACTORS)) return null
        val limits = entry?.get("limit") as? JsonObject
        return ListedModel(
            id = id,
            pricing = normal.copy(longPrompt = long),
            contextWindow = limit(limits?.get("context")),
            maxOutputTokens = limit(limits?.get("output")),
            notes = cost.notes(request, normal)
        )
    }

    /** A request as far as prices depend on it. */
    private data class Request(val context: Int, val date: LocalDate, val specialHours: Boolean)

    /** When a rule applies, seen from the day of the request. */
    private sealed interface Span {
        data object Never : Span

        data object Always : Span

        data class Until(val date: LocalDate) : Span

        data class From(val date: LocalDate) : Span
    }

    private class Rule(json: JsonObject) {
        private val condition = json["when"] as? JsonObject

        /** The changed prices of an override. */
        val prices = JsonObject(json - "when" - "factor")
        val factor: JsonElement? = json["factor"]
        val contextLimits: List<Int> = values(condition, "context").mapNotNull(::contextLimit)
        private val days: List<LocalDate> =
            values(condition, "date").flatMap { it.values }.mapNotNull(::date)
                // A rule can change with the day it names or, as in "until and including", with the next one.
                .flatMap { listOf(it, it.plusDays(1)) }.distinct().sorted()

        fun span(request: Request): Span {
            val rule = condition ?: return Span.Never
            val now = applies(rule, request) ?: return Span.Never
            val change = days.firstOrNull { it > request.date && applies(rule, request.copy(date = it)) != now }
            return when {
                change != null -> if (now) Span.Until(change) else Span.From(change)
                now -> Span.Always
                else -> Span.Never
            }
        }
    }

    private class Cost(
        private val input: JsonObject,
        private val output: JsonObject,
        private val multipliers: List<Rule>
    ) {
        private val inputOverrides: List<Rule> = readRules(input["overrides"])
        private val outputOverrides: List<Rule> = readRules(output["overrides"])
        private val rules: List<Rule> = inputOverrides + outputOverrides + multipliers

        /** The input tokens after which a price may change, lowest first. */
        val contextLimits: List<Int> = rules.flatMap { it.contextLimits }.distinct().sorted()

        /** The price with the rules whose span is [counted]; null when the app cannot use it. */
        fun price(request: Request, counted: (Span) -> Boolean): ModelPricing? {
            fun applied(rules: List<Rule>) = rules.filter { counted(it.span(request)) }
            fun merged(base: JsonObject, overrides: List<Rule>) =
                applied(overrides).fold(JsonObject(base - "overrides")) { all, rule -> merge(all, rule.prices) }

            val text =
                JsonObject(
                    mapOf("input" to merged(input, inputOverrides), "output" to merged(output, outputOverrides))
                )
            val all =
                applied(multipliers).fold<Rule, JsonElement>(JsonObject(mapOf("text" to text))) { prices, rule ->
                    rule.factor?.let { multiply(prices, it) } ?: prices
                }
            return pricing(all)
        }

        fun notes(request: Request, normal: ModelPricing): List<PriceNote> {
            val spans = rules.map { it.span(request) }
            val ends = spans.filterIsInstance<Span.Until>().maxOfOrNull { it.date }
            val starts = spans.filterIsInstance<Span.From>().minOfOrNull { it.date }
            // A dated rule for another kind of price changes nothing here.
            val now = ends?.let { price(request) { it is Span.Always || it is Span.Until } }
            val later = starts?.let { price(request) { it is Span.Always || it is Span.From } }
            val special = price(request.copy(specialHours = true)) { it is Span.Always }
            return listOfNotNull(
                ends?.takeIf { now != normal }?.let(PriceNote::Until),
                starts?.takeIf { later != normal }?.let(PriceNote::From),
                special?.takeIf { it.input != normal.input && normal.input > 0 }
                    ?.let { PriceNote.AtHours(ratio(it.input, normal.input)) }
            )
        }

        companion object {
            /** Null without a price per token for text in both directions. */
            fun of(entry: JsonObject?): Cost? {
                val cost = entry?.get("cost") as? JsonObject
                val text = cost?.get("text") as? JsonObject
                val input = text?.get("input") as? JsonObject ?: return null
                val output = text["output"] as? JsonObject ?: return null
                if (listOf(input, output).any { "unit" in it && string(it["unit"]) != "token" }) return null
                return Cost(input, output, readRules(cost["multipliers"]))
            }

            private fun readRules(json: JsonElement?): List<Rule> =
                (json as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::Rule) }
        }
    }

    // ---- Conditions ----

    /** The keys of a `when` must all hold. Null: one of them, at any depth, means nothing to this parser. */
    private fun applies(condition: JsonObject, request: Request): Boolean? {
        val parts =
            condition.map { (key, value) ->
                when (key) {
                    "all" -> each(value, request)?.all { it }
                    "any" -> each(value, request)?.any { it }
                    "not" -> (value as? JsonObject)?.let { applies(it, request) }?.not()
                    else -> holds(key, value as? JsonObject, request)
                } ?: return null
            }
        return parts.all { it }
    }

    private fun each(conditions: JsonElement, request: Request): List<Boolean>? =
        (conditions as? JsonArray)?.map { part -> (part as? JsonObject)?.let { applies(it, request) } ?: return null }

    private fun holds(key: String, test: JsonObject?, request: Request): Boolean? {
        val (operator, value) = test?.entries?.singleOrNull() ?: return null
        return when (key) {
            "context" -> compare(operator, request.context.toBigDecimal(), number(value))

            "date" -> compare(operator, request.date, date(value))

            "utc_days", "utc_hours" -> request.specialHours

            "region" -> isOneOf(operator, value, "global")

            "batch" -> isOneOf(operator, value, "false")

            // The standard tier has no name, and a holiday is a special time like the hours.
            "service_tier", "holiday" -> isOneOf(operator, value, null)

            else -> null
        }
    }

    private fun <T : Comparable<T>> compare(operator: String, ours: T, bound: T?): Boolean? {
        if (bound == null) return null
        return when (operator) {
            "gt" -> ours > bound
            "gte" -> ours >= bound
            "lt" -> ours < bound
            "lte" -> ours <= bound
            "equals" -> ours.compareTo(bound) == 0
            else -> null
        }
    }

    private fun isOneOf(operator: String, value: JsonElement, ours: String?): Boolean? = when (operator) {
        "equals" -> (value as? JsonPrimitive)?.let { it.content == ours }
        "in" -> (value as? JsonArray)?.any { (it as? JsonPrimitive)?.content == ours }
        else -> null
    }

    /** What [key] is compared with, at any depth of a condition. */
    private fun values(condition: JsonElement?, key: String): List<JsonObject> = when (condition) {
        is JsonArray -> condition.flatMap { values(it, key) }

        is JsonObject ->
            condition.flatMap { (name, value) ->
                if (name == key) listOfNotNull(value as? JsonObject) else values(value, key)
            }

        else -> emptyList()
    }

    /** The highest number of input tokens on the lower side of a bound. */
    private fun contextLimit(test: JsonObject): Int? {
        val (operator, value) = test.entries.singleOrNull() ?: return null
        val bound = (value as? JsonPrimitive)?.content?.toIntOrNull() ?: return null
        return when (operator) {
            "gt", "lte" -> bound
            "gte", "lt" -> bound - 1
            else -> null
        }?.takeIf { it in 1 until Int.MAX_VALUE }
    }

    // ---- Prices ----

    private fun merge(base: JsonObject, changes: JsonObject): JsonObject = JsonObject(
        base + changes.mapValues { (key, value) ->
            val old = base[key]
            if (old is JsonObject && value is JsonObject) merge(old, value) else value
        }
    )

    /** A number multiplies every price below [prices], an object only those it names. */
    private fun multiply(prices: JsonElement, factor: JsonElement): JsonElement {
        if (factor is JsonObject) {
            if (prices !is JsonObject) return prices
            return JsonObject(prices.mapValues { (key, value) -> factor[key]?.let { multiply(value, it) } ?: value })
        }
        val times = number(factor) ?: return prices
        return if (prices is JsonObject) {
            JsonObject(prices.mapValues { (_, value) -> multiply(value, factor) })
        } else {
            number(prices)?.let { JsonPrimitive(it.multiply(times, PRECISION)) } ?: prices
        }
    }

    private fun pricing(all: JsonElement): ModelPricing? {
        fun at(vararg path: String): JsonElement? =
            path.fold<String, JsonElement?>(all) { node, key -> (node as? JsonObject)?.get(key) }

        val input = number(at("text", "input", "price")) ?: return null
        val output = number(at("text", "output", "price")) ?: return null
        val read = number(at("text", "input", "cache", "read"))
        // By lifetime: the lowest is that of the shortest. The app derives the longer one (`CachePriceRule`).
        val write =
            when (val w = at("text", "input", "cache", "write")) {
                is JsonObject -> w.values.mapNotNull(::number).minOrNull()
                else -> number(w)
            }
        if (listOfNotNull(input, output, read, write).any { it < BigDecimal.ZERO || it > MAX_PRICE }) return null
        return ModelPricing(plain(input), plain(output), read?.let(::plain), write?.let(::plain))
    }

    private val ModelPricing.input: Double get() = inputPerMTok ?: 0.0
    private val ModelPricing.output: Double get() = outputPerMTok ?: 0.0

    /** How many times [normal] a price is. Free stays free; otherwise a multiple of 0 is infinite, so out of range. */
    private fun ratio(other: Double, normal: Double): Double = when {
        other == normal -> 1.0
        normal == 0.0 -> Double.POSITIVE_INFINITY
        else -> plain(BigDecimal.valueOf(other).divide(BigDecimal.valueOf(normal), MathContext(6)))
    }

    private fun plain(value: BigDecimal): Double = value.round(MathContext(10)).toDouble()

    // ---- Values ----

    private fun string(json: JsonElement?): String? = (json as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun number(json: JsonElement?): BigDecimal? =
        (json as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toBigDecimalOrNull()

    private fun date(json: JsonElement?): LocalDate? = try {
        string(json)?.let(LocalDate::parse)
    } catch (e: DateTimeParseException) {
        null
    }

    private fun limit(json: JsonElement?): Int? =
        (json as? JsonPrimitive)?.content?.toIntOrNull()?.takeIf { it in 1..MAX_LIMIT }

    private val PRECISION = MathContext.DECIMAL64
    private val MAX_PRICE = BigDecimal(10_000)
    private val FACTORS = 1.0..100.0
    private const val MAX_LIMIT = 100_000_000
}
