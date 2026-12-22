package io.github.mirageyep.personalagent.data.llm

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.mirageyep.personalagent.domain.llm.LlmError
import io.github.mirageyep.personalagent.domain.llm.NetKind
import io.github.mirageyep.personalagent.domain.llm.Redactor
import io.github.mirageyep.personalagent.domain.llm.RetryPolicy
import io.ktor.client.network.sockets.ConnectTimeoutException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertThrows
import org.junit.Test

class ErrorMapperTest {
    private val anthropic = { type: String, msg: String ->
        """{"type":"error","error":{"type":"$type","message":"$msg"}}"""
    }
    private val openai = { code: String, msg: String ->
        """{"error":{"message":"$msg","type":"invalid_request_error","code":"$code"}}"""
    }

    @Test
    fun `http status matrix`() {
        assertThat(
            ErrorMapper.fromHttp(401, anthropic("authentication_error", "invalid x-api-key"))
        ).isInstanceOf(LlmError.Unauthorized::class.java)
        assertThat(
            ErrorMapper.fromHttp(403, anthropic("permission_error", "no access"))
        ).isInstanceOf(LlmError.Unauthorized::class.java)
        assertThat(
            ErrorMapper.fromHttp(404, anthropic("not_found_error", "model: nope"))
        ).isInstanceOf(LlmError.NotFound::class.java)
        assertThat(
            ErrorMapper.fromHttp(413, anthropic("request_too_large", "too big"))
        ).isInstanceOf(LlmError.RequestTooLarge::class.java)
        assertThat(
            ErrorMapper.fromHttp(402, """{"error":{"code":402,"message":"Insufficient credits"}}""")
        ).isInstanceOf(LlmError.InsufficientQuota::class.java)
        assertThat(
            ErrorMapper.fromHttp(429, openai("insufficient_quota", "You exceeded your current quota"))
        ).isInstanceOf(LlmError.InsufficientQuota::class.java)
        assertThat(
            ErrorMapper.fromHttp(500, anthropic("api_error", "boom"))
        ).isInstanceOf(LlmError.ServerError::class.java)
        assertThat(ErrorMapper.fromHttp(502, null)).isInstanceOf(LlmError.ServerError::class.java)
        assertThat(
            ErrorMapper.fromHttp(504, anthropic("timeout_error", "slow"))
        ).isInstanceOf(LlmError.ServerError::class.java)
        assertThat(
            ErrorMapper.fromHttp(503, openai("server_is_overloaded", "busy"))
        ).isInstanceOf(LlmError.Overloaded::class.java)
        assertThat(
            ErrorMapper.fromHttp(529, anthropic("overloaded_error", "Overloaded"))
        ).isInstanceOf(LlmError.Overloaded::class.java)
        assertThat(
            ErrorMapper.fromHttp(400, anthropic("invalid_request_error", "temperature: Extra inputs are not permitted"))
        )
            .isInstanceOf(LlmError.InvalidRequest::class.java)
        assertThat(ErrorMapper.fromHttp(418, "teapot")).isInstanceOf(LlmError.Unknown::class.java)
    }

    @Test
    fun `context length errors are recognized for both api families`() {
        assertThat(
            ErrorMapper.fromHttp(
                400,
                anthropic("invalid_request_error", "prompt is too long: 1200000 tokens > 1000000 maximum")
            )
        )
            .isInstanceOf(LlmError.ContextTooLong::class.java)
        assertThat(
            ErrorMapper.fromHttp(
                400,
                openai("context_length_exceeded", "This model's maximum context length is 128000 tokens")
            )
        )
            .isInstanceOf(LlmError.ContextTooLong::class.java)
    }

    @Test
    fun `rate limits carry retry-after in seconds, millis or http-date`() {
        val now = 1_700_000_000_000L
        assertThat(
            (
                ErrorMapper.fromHttp(
                    429,
                    anthropic("rate_limit_error", "slow down"),
                    retryAfter = "7"
                ) as LlmError.RateLimited
                ).retryAfterMs
        )
            .isEqualTo(7_000)
        assertThat(
            (ErrorMapper.fromHttp(429, null, retryAfterMs = "1500") as LlmError.RateLimited).retryAfterMs
        ).isEqualTo(1_500)
        val date = java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.format(
            java.time.Instant.ofEpochMilli(now + 12_000).atZone(java.time.ZoneOffset.UTC)
        )
        assertThat(ErrorMapper.parseRetryAfter(date, now)).isEqualTo(12_000)
        assertThat(ErrorMapper.parseRetryAfter("garbage", now)).isNull()
        assertThat(
            (ErrorMapper.fromHttp(529, null, retryAfter = "3") as LlmError.Overloaded).retryAfterMs
        ).isEqualTo(3_000)
    }

    @Test
    fun `details keep provider code and message, and redact keys from the raw snippet`() {
        val e = ErrorMapper.fromHttp(
            401,
            """{"error":{"message":"Incorrect API key provided: sk-proj-abcdefghijklmnop","code":"invalid_api_key"}}"""
        )
        assertThat(e.details.httpStatus).isEqualTo(401)
        assertThat(e.details.providerCode).isEqualTo("invalid_api_key")
        assertThat(e.details.rawBodySnippet).doesNotContain("abcdefghijklmnop")
        assertThat(e.details.rawBodySnippet!!.length).isAtMost(2048)
        for (key in listOf("AIzaFake0123456789", "AQ.Fake0123456789")) {
            assertThat(Redactor.redact("Key $key was refused")).isEqualTo("Key *** was refused")
        }
    }

    @Test
    fun `error bodies in array form (gemini) and plain text are parsed`() {
        assertThat(
            ErrorMapper.parseErrorBody(
                """[{"error":{"code":400,"message":"API key not valid","status":"INVALID_ARGUMENT"}}]"""
            )
        )
            .isEqualTo("INVALID_ARGUMENT" to "API key not valid")
        assertThat(ErrorMapper.parseErrorBody("Bad Gateway")).isEqualTo(null to "Bad Gateway")
    }

    @Test
    fun `in-band stream errors`() {
        fun obj(s: String) = Json.parseToJsonElement(s) as JsonObject
        assertThat(
            ErrorMapper.fromStreamError(obj("""{"type":"overloaded_error","message":"Overloaded"}"""))
        ).isInstanceOf(LlmError.Overloaded::class.java)
        assertThat(
            ErrorMapper.fromStreamError(obj("""{"type":"api_error","message":"Internal"}"""))
        ).isInstanceOf(LlmError.ServerError::class.java)
        assertThat(
            ErrorMapper.fromStreamError(obj("""{"code":502,"message":"Upstream provider error"}"""))
        ).isInstanceOf(LlmError.ServerError::class.java)
        assertThat(
            ErrorMapper.fromStreamError(obj("""{"code":429,"message":"rate_limit hit"}"""))
        ).isInstanceOf(LlmError.RateLimited::class.java)
    }

    @Test
    fun `OpenAI Responses error codes`() {
        fun obj(s: String) = Json.parseToJsonElement(s) as JsonObject
        fun map(code: String) = ErrorMapper.fromStreamError(obj("""{"code":"$code","message":"Something."}"""))
        assertThat(map("server_error")).isInstanceOf(LlmError.ServerError::class.java)
        assertThat(map("rate_limit_exceeded")).isInstanceOf(LlmError.RateLimited::class.java)
        assertThat(map("invalid_prompt")).isInstanceOf(LlmError.InvalidRequest::class.java)
        assertThat(map("image_too_large")).isInstanceOf(LlmError.InvalidRequest::class.java)
        assertThat(map("bio_policy")).isInstanceOf(LlmError.ContentFiltered::class.java)
        assertThat(map("misalignment_policy_violation")).isInstanceOf(LlmError.ContentFiltered::class.java)
    }

    @Test
    fun `Gemini Interactions error codes`() {
        fun map(code: String, message: String = "Something.") = ErrorMapper.fromStreamError(
            Json.parseToJsonElement("""{"code":"$code","message":"$message"}""") as JsonObject
        )
        val expected =
            mapOf(
                LlmError.RateLimited::class.java to listOf("rate_limit_exceeded", "too_many_requests"),
                LlmError.InsufficientQuota::class.java to listOf("quota_exceeded", "payment_required"),
                LlmError.Overloaded::class.java to listOf("service_unavailable"),
                LlmError.ServerError::class.java to
                    listOf(
                        "api_error",
                        "deadline_exceeded",
                        "gateway_timeout",
                        "aborted",
                        "malformed_function_call",
                        "malformed_tool_call",
                        "unexpected_tool_call",
                        "too_many_tool_calls"
                    ),
                LlmError.Unauthorized::class.java to listOf("authentication", "permission_denied"),
                LlmError.NotFound::class.java to listOf("not_found", "model_not_found"),
                LlmError.InvalidRequest::class.java to
                    listOf(
                        "invalid_request",
                        "failed_precondition",
                        "parameter_unknown",
                        "out_of_range",
                        "missing_thought_signature"
                    ),
                LlmError.ContentFiltered::class.java to
                    listOf(
                        "safety",
                        "recitation",
                        "language",
                        "prohibited_content",
                        "spii",
                        "blocklist",
                        "content_blocked"
                    )
            )
        for ((type, codes) in expected) for (code in codes) assertWithMessage(code).that(map(code)).isInstanceOf(type)
        val overflow = "The input token count (1200000) exceeds the maximum number of tokens allowed (1048576)."
        for (code in listOf("invalid_request", "out_of_range")) {
            assertWithMessage(code).that(map(code, overflow)).isInstanceOf(LlmError.ContextTooLong::class.java)
        }
    }

    @Test
    fun `Gemini Interactions http errors`() {
        fun google(status: Int, code: String, message: String = "Something.") =
            ErrorMapper.fromHttp(status, """{"error":{"code":"$code","message":"$message"}}""")
        assertThat(google(429, "quota_exceeded")).isInstanceOf(LlmError.InsufficientQuota::class.java)
        assertThat(google(429, "rate_limit_exceeded")).isInstanceOf(LlmError.RateLimited::class.java)
        assertThat(google(416, "out_of_range")).isInstanceOf(LlmError.InvalidRequest::class.java)
        assertThat(google(400, "parameter_unknown")).isInstanceOf(LlmError.InvalidRequest::class.java)
        assertThat(google(401, "authentication")).isInstanceOf(LlmError.Unauthorized::class.java)
        // The model list belongs to Google's older API, which answers a wrong key with 400.
        val wrongKey =
            """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.",""" +
                """"status":"INVALID_ARGUMENT","details":[{"reason":"API_KEY_INVALID"}]}}"""
        assertThat(ErrorMapper.fromHttp(400, wrongKey)).isInstanceOf(LlmError.Unauthorized::class.java)
    }

    @Test
    fun `exception matrix`() {
        assertThat(
            (ErrorMapper.fromThrowable(UnknownHostException("x"), false) as LlmError.Network).kind
        ).isEqualTo(NetKind.DNS)
        assertThat(
            (ErrorMapper.fromThrowable(ConnectException("refused"), false) as LlmError.Network).kind
        ).isEqualTo(NetKind.REFUSED)
        assertThat(
            (ErrorMapper.fromThrowable(SocketException("Connection reset"), false) as LlmError.Network).kind
        ).isEqualTo(NetKind.RESET)
        assertThat(
            (ErrorMapper.fromThrowable(IOException("eof"), false) as LlmError.Network).kind
        ).isEqualTo(NetKind.OTHER)
        assertThat((ErrorMapper.fromThrowable(SocketTimeoutException(), true) as LlmError.Timeout).lanHost).isTrue()
        assertThat(
            ErrorMapper.fromThrowable(ConnectTimeoutException("t", null), false)
        ).isInstanceOf(LlmError.Timeout::class.java)
        assertThat(
            ErrorMapper.fromThrowable(SSLHandshakeException("bad cert"), false)
        ).isInstanceOf(LlmError.Tls::class.java)
        assertThat(
            ErrorMapper.fromThrowable(SerializationException("bad"), false)
        ).isInstanceOf(LlmError.Parse::class.java)
        val already = LlmError.ServerError(io.github.mirageyep.personalagent.domain.llm.ErrorDetails())
        assertThat(ErrorMapper.fromThrowable(already, false)).isSameInstanceAs(already)
        assertThrows(CancellationException::class.java) {
            ErrorMapper.fromThrowable(CancellationException("stop"), false)
        }
    }

    @Test
    fun `a dropped connection is told apart from one that never opened`() {
        fun code(kind: NetKind) = LlmError.Network(kind).code
        assertThat(
            listOf(NetKind.INTERRUPTED, NetKind.RESET).map(::code)
        ).containsExactly("connection_lost", "connection_lost")
        assertThat(listOf(NetKind.DNS, NetKind.REFUSED).map(::code)).containsExactly("network", "network")
        assertThat(code(NetKind.LAN_BLOCKED)).isEqualTo("lan_blocked")
        // The enum name is internal and must not reach the error card.
        assertThat(LlmError.Network(NetKind.INTERRUPTED).details.providerMessage).isNull()
    }

    @Test
    fun `refusals of the output limit are told apart from other errors`() {
        fun lessMayDo(status: Int, body: String) = ErrorMapper.fromHttp(status, body).mayAcceptLessOutput
        // OpenRouter, OpenAI, vLLM, Anthropic (twice) and a relay, which puts its code after the type.
        assertThat(lessMayDo(402, """{"error":{"code":402,"message":"Insufficient credits"}}""")).isTrue()
        assertThat(
            lessMayDo(429, openai("rate_limit_exceeded", "Rate limit reached on tokens per min (TPM): Limit 30000"))
        ).isTrue()
        assertThat(
            lessMayDo(
                400,
                openai("x", "maximum context length is 32768 tokens (900 in the messages, 32000 in the completion)")
            )
        ).isTrue()
        assertThat(lessMayDo(400, anthropic("invalid_request_error", "max_tokens: 300000 > 128000"))).isTrue()
        assertThat(
            lessMayDo(400, anthropic("invalid_request_error", "input length and `max_tokens` exceed context limit"))
        ).isTrue()
        assertThat(
            lessMayDo(403, """{"error":{"message":"用户额度不足","type":"new_api_error","code":"insufficient_user_quota"}}""")
        ).isTrue()

        assertThat(lessMayDo(401, anthropic("authentication_error", "invalid x-api-key"))).isFalse()
        assertThat(
            lessMayDo(429, anthropic("rate_limit_error", "Number of requests has exceeded your limit"))
        ).isFalse()
        assertThat(lessMayDo(400, anthropic("invalid_request_error", "prompt is too long: 210000 tokens"))).isFalse()
        assertThat(lessMayDo(529, anthropic("overloaded_error", "Overloaded"))).isFalse()
    }

    @Test
    fun `retry policy`() {
        val d = io.github.mirageyep.personalagent.domain.llm.ErrorDetails()
        assertThat(RetryPolicy.delayBeforeRetry(LlmError.ServerError(d), 1)).isEqualTo(1_000)
        assertThat(RetryPolicy.delayBeforeRetry(LlmError.ServerError(d), 2)).isEqualTo(3_000)
        assertThat(RetryPolicy.delayBeforeRetry(LlmError.ServerError(d), 3)).isNull()
        assertThat(RetryPolicy.delayBeforeRetry(LlmError.RateLimited(d, 5_000), 1)).isEqualTo(5_000)
        assertThat(RetryPolicy.delayBeforeRetry(LlmError.Overloaded(d, 90_000), 1)).isEqualTo(20_000)
        assertThat(RetryPolicy.delayBeforeRetry(LlmError.Network(NetKind.RESET), 1)).isEqualTo(1_000)
        assertThat(RetryPolicy.delayBeforeRetry(LlmError.Network(NetKind.LAN_BLOCKED), 1)).isNull()
        assertThat(RetryPolicy.delayBeforeRetry(LlmError.Timeout(lanHost = true), 1)).isNull()
        assertThat(RetryPolicy.delayBeforeRetry(LlmError.Timeout(lanHost = false), 1)).isEqualTo(1_000)
        assertThat(RetryPolicy.delayBeforeRetry(LlmError.Unauthorized(d), 1)).isNull()
        assertThat(RetryPolicy.delayBeforeRetry(LlmError.InvalidRequest(d), 1)).isNull()
    }
}
