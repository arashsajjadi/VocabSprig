package eval

import com.arashsajjadi.vocabsprig.tutor.ContextBuilder
import com.arashsajjadi.vocabsprig.tutor.LoadedModel
import com.arashsajjadi.vocabsprig.tutor.ModelLoader
import com.arashsajjadi.vocabsprig.tutor.ModelSettings
import com.arashsajjadi.vocabsprig.tutor.Prompt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/*
 * A candidate that has no LiteRT-LM file, served by a local Ollama instead. It answers the app's own prompts with
 * the same sampling, seed, output limit, window and JSON schema as LiteRtModel, with thinking off. It screens
 * accuracy only: its speed and memory say nothing about the app's runtime.
 */
class Ollama(private val url: String, private val tag: String) {
    private val client = HttpClient.newHttpClient()

    /** The server version, and the digest of the model's weights as the server stores them. */
    fun identity(): Pair<String, String> {
        val version = get("/api/version").getValue("version").jsonPrimitive.content
        val digest = get("/api/tags").getValue("models").jsonArray.map { it.jsonObject }
            .firstOrNull { it.getValue("name").jsonPrimitive.content == tag }
            ?.getValue("digest")?.jsonPrimitive?.content
        return version to requireNotNull(digest) { "$tag is not in this Ollama" }
    }

    fun unload() {
        post("/api/generate", buildJsonObject { put("model", tag); put("keep_alive", 0) })
    }

    val loader = ModelLoader { _: File, _: ModelSettings ->
        // An empty request loads the weights, so the recorder times the load.
        post("/api/generate", buildJsonObject { put("model", tag); put("keep_alive", KEEP); putOptions(1.0, 1) })
        object : LoadedModel {
            override fun generate(prompt: Prompt, jsonSchema: String?, temperature: Double): Flow<String> = flow {
                val body = buildJsonObject {
                    put("model", tag)
                    put("think", false)
                    put("keep_alive", KEEP)
                    jsonSchema?.let { put("format", Json.parseToJsonElement(it)) }
                    putJsonArray("messages") {
                        addJsonObject { put("role", "system"); put("content", prompt.system) }
                        prompt.history.forEach {
                            addJsonObject { put("role", if (it.fromLearner) "user" else "assistant"); put("content", it.text) }
                        }
                        addJsonObject { put("role", "user"); put("content", prompt.message) }
                    }
                    putOptions(temperature, prompt.maxOutputTokens)
                }
                val response = client.send(request("/api/chat", body), HttpResponse.BodyHandlers.ofLines())
                response.body().use { lines ->
                    check(response.statusCode() == 200) { "Ollama answered ${response.statusCode()}" }
                    for (line in lines.iterator()) {
                        val reply = Json.parseToJsonElement(line).jsonObject
                        reply["error"]?.let { error(it.jsonPrimitive.content) }
                        val text = reply["message"]?.jsonObject?.get("content")?.jsonPrimitive?.content.orEmpty()
                        if (text.isNotEmpty()) emit(text)
                        if (reply["done"]?.jsonPrimitive?.boolean == true) break
                    }
                }
            }.flowOn(Dispatchers.IO)

            override fun close() = Unit
        }
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putOptions(temperature: Double, maxTokens: Int) {
        putJsonObject("options") {
            put("temperature", temperature)
            put("top_k", if (temperature == 0.0) 1 else 40)
            put("top_p", 0.95)
            put("seed", 7)
            put("num_predict", maxTokens)
            put("num_ctx", ContextBuilder.WINDOW_TOKENS)
        }
    }

    private fun request(path: String, body: JsonObject): HttpRequest = HttpRequest.newBuilder(URI.create(url + path))
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
        .build()

    private fun post(path: String, body: JsonObject): JsonObject = parse(client.send(request(path, body), HttpResponse.BodyHandlers.ofString()))

    private fun get(path: String): JsonObject =
        parse(client.send(HttpRequest.newBuilder(URI.create(url + path)).build(), HttpResponse.BodyHandlers.ofString()))

    private fun parse(response: HttpResponse<String>): JsonObject {
        check(response.statusCode() == 200) { "Ollama answered ${response.statusCode()}: ${response.body().take(300)}" }
        return Json.parseToJsonElement(response.body()).jsonObject
    }

    private companion object {
        const val KEEP = "15m"
    }
}
