package com.example.engine

import com.example.util.NucleoLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class TermuxAgentClient(
    private val okHttpClient: OkHttpClient = defaultOkHttpClient()
) {
    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(28, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    suspend fun checkHealth(tunnelUrl: String, token: String): TermuxHealthResult =
        withContext(Dispatchers.IO) {
            val baseUrl = normalizeTermuxTunnelUrl(tunnelUrl)
            val cleanToken = token.trim()
            if (!isValidTermuxTunnelUrl(baseUrl)) {
                return@withContext TermuxHealthResult(
                    ok = false,
                    errorMessage = "URL do túnel inválida. Use uma URL HTTPS do Cloudflare (ex.: https://xxxx.trycloudflare.com)."
                )
            }
            if (cleanToken.isBlank()) {
                return@withContext TermuxHealthResult(
                    ok = false,
                    errorMessage = "Informe o Token de acesso exibido pelo termux-mcp-agent.mjs."
                )
            }

            val request = Request.Builder()
                .url("$baseUrl/health")
                .header("Authorization", "Bearer $cleanToken")
                .header("Accept", "application/json")
                .get()
                .build()

            try {
                okHttpClient.newCall(request).execute().use { response ->
                    val rawBody = response.body?.string().orEmpty()
                    val parsed = TermuxAgentJson.parseObject(rawBody)
                    if (!response.isSuccessful) {
                        val serverErr = parsed?.get("error")?.toString()
                        val msg = formatHttpError(response.code, serverErr)
                        NucleoLogger.w("TermuxAgent", "Health check falhou: HTTP ${response.code} ($msg)")
                        return@withContext TermuxHealthResult(ok = false, errorMessage = msg)
                    }
                    val ok = parsed?.get("ok") as? Boolean ?: false
                    if (!ok) {
                        return@withContext TermuxHealthResult(
                            ok = false,
                            errorMessage = parsed?.get("error")?.toString()
                                ?: "Resposta inesperada do servidor Termux."
                        )
                    }
                    val roots = (parsed["allowedRoots"] as? List<*>)
                        ?.mapNotNull { it?.toString() }
                        .orEmpty()
                    val tools = (parsed["tools"] as? List<*>)
                        ?.mapNotNull { it?.toString() }
                        .orEmpty()
                    TermuxHealthResult(
                        ok = true,
                        service = parsed["service"]?.toString().orEmpty(),
                        platform = parsed["platform"]?.toString().orEmpty(),
                        arch = parsed["arch"]?.toString().orEmpty(),
                        homedir = parsed["homedir"]?.toString().orEmpty(),
                        allowedRoots = roots,
                        toolsCount = tools.size
                    )
                }
            } catch (e: IOException) {
                NucleoLogger.w("TermuxAgent", "Erro de rede no health check: ${e.message}")
                TermuxHealthResult(
                    ok = false,
                    errorMessage = "Falha de conexão com o túnel: ${e.message ?: "verifique se o cloudflared e o script estão ativos."}"
                )
            } catch (t: Throwable) {
                NucleoLogger.e("TermuxAgent", "Erro inesperado no health check", t)
                TermuxHealthResult(
                    ok = false,
                    errorMessage = t.message ?: "Erro inesperado ao testar conexão."
                )
            }
        }

    suspend fun executeTool(
        tunnelUrl: String,
        token: String,
        toolName: String,
        arguments: Map<String, Any?>
    ): TermuxToolCallResult = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        val baseUrl = normalizeTermuxTunnelUrl(tunnelUrl)
        val cleanToken = token.trim()

        if (!isValidTermuxTunnelUrl(baseUrl) || cleanToken.isBlank()) {
            return@withContext TermuxToolCallResult(
                ok = false,
                rawJsonResult = """{"ok":false,"error":"URL ou token do agente Termux não configurados."}""",
                errorMessage = "URL ou token do agente Termux não configurados.",
                durationMs = System.currentTimeMillis() - startedAt
            )
        }

        val payload = TermuxAgentJson.encodeMap(
            mapOf(
                "name" to toolName,
                "args" to arguments
            )
        )
        val request = Request.Builder()
            .url("$baseUrl/call")
            .header("Authorization", "Bearer $cleanToken")
            .header("Accept", "application/json")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        try {
            okHttpClient.newCall(request).execute().use { response ->
                val elapsed = System.currentTimeMillis() - startedAt
                val rawBody = response.body?.string().orEmpty()
                val parsed = TermuxAgentJson.parseObject(rawBody)

                if (!response.isSuccessful) {
                    val serverErr = parsed?.get("error")?.toString()
                    val msg = formatHttpError(response.code, serverErr)
                    NucleoLogger.w("TermuxAgent", "POST /call '$toolName' HTTP ${response.code}: $msg")
                    return@withContext TermuxToolCallResult(
                        ok = false,
                        rawJsonResult = TermuxAgentJson.encodeMap(
                            mapOf("ok" to false, "error" to msg)
                        ),
                        errorMessage = msg,
                        durationMs = elapsed
                    )
                }

                val ok = parsed?.get("ok") as? Boolean ?: false
                if (!ok) {
                    val err = parsed?.get("error")?.toString() ?: "Falha ao executar $toolName."
                    return@withContext TermuxToolCallResult(
                        ok = false,
                        rawJsonResult = rawBody.ifBlank {
                            TermuxAgentJson.encodeMap(mapOf("ok" to false, "error" to err))
                        },
                        errorMessage = err,
                        durationMs = elapsed
                    )
                }

                @Suppress("UNCHECKED_CAST")
                val resultMap = (parsed["result"] as? Map<String, Any?>).orEmpty()
                val innerOk = resultMap["ok"] as? Boolean ?: true
                val innerErr = resultMap["error"]?.toString()
                val resultJson = if (resultMap.isNotEmpty()) {
                    TermuxAgentJson.encodeMap(resultMap)
                } else {
                    rawBody
                }

                NucleoLogger.i(
                    "TermuxAgent",
                    "Ferramenta '$toolName' concluída em ${elapsed}ms (innerOk=$innerOk)"
                )

                TermuxToolCallResult(
                    ok = innerOk,
                    rawJsonResult = resultJson,
                    resultMap = resultMap,
                    errorMessage = if (!innerOk) innerErr ?: "Erro de execução em $toolName" else null,
                    durationMs = elapsed
                )
            }
        } catch (e: IOException) {
            val elapsed = System.currentTimeMillis() - startedAt
            val msg = "Erro de rede ao chamar $toolName: ${e.message ?: "conexão perdida"}"
            NucleoLogger.w("TermuxAgent", msg)
            TermuxToolCallResult(
                ok = false,
                rawJsonResult = TermuxAgentJson.encodeMap(mapOf("ok" to false, "error" to msg)),
                errorMessage = msg,
                durationMs = elapsed
            )
        } catch (t: Throwable) {
            val elapsed = System.currentTimeMillis() - startedAt
            val msg = t.message ?: "Erro inesperado ao chamar $toolName"
            NucleoLogger.e("TermuxAgent", msg, t)
            TermuxToolCallResult(
                ok = false,
                rawJsonResult = TermuxAgentJson.encodeMap(mapOf("ok" to false, "error" to msg)),
                errorMessage = msg,
                durationMs = elapsed
            )
        }
    }

    private fun formatHttpError(code: Int, serverError: String?): String = when (code) {
        401 -> "Token inválido ou não autorizado (HTTP 401)."
        404 -> "Endpoint não encontrado na URL informada (HTTP 404)."
        413 -> "Conteúdo excedeu o limite de 2 MB do servidor Termux (HTTP 413)."
        502, 503, 521, 522, 530 -> "Túnel Cloudflare inacessível ou Termux offline (HTTP $code)."
        else -> serverError?.takeIf { it.isNotBlank() } ?: "Erro HTTP $code do servidor Termux."
    }
}
