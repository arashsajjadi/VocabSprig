package eval

import com.arashsajjadi.vocabsprig.tutor.LoadedModel
import com.arashsajjadi.vocabsprig.tutor.ModelLoader
import com.arashsajjadi.vocabsprig.tutor.Prompt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** One generation as the runtime produced it, before any validation. */
data class Call(
    val constrained: Boolean,
    val output: String,
    val firstTokenMs: Long?,
    val totalMs: Long,
    val failure: String?,
    /** Streamed pieces: one per token in LiteRT-LM and Ollama, so a close count of generated tokens. */
    val pieces: Int = 0,
)

/** Records what each generation returned, without changing it. */
class Recorder(private val inner: ModelLoader) : ModelLoader {
    val calls = mutableListOf<Call>()
    var loads = mutableListOf<Long>()

    override suspend fun load(file: java.io.File, settings: com.arashsajjadi.vocabsprig.tutor.ModelSettings): LoadedModel {
        val started = System.nanoTime()
        val model = inner.load(file, settings)
        loads += since(started)
        return object : LoadedModel {
            override fun generate(prompt: Prompt, jsonSchema: String?, temperature: Double): Flow<String> = flow {
                val began = System.nanoTime()
                val text = StringBuilder()
                var first: Long? = null
                var failure: String? = null
                var pieces = 0
                try {
                    model.generate(prompt, jsonSchema, temperature).collect { piece ->
                        if (first == null) first = since(began)
                        text.append(piece)
                        pieces++
                        emit(piece)
                    }
                } catch (thrown: Throwable) {
                    failure = thrown.message ?: thrown.javaClass.simpleName
                    throw thrown
                } finally {
                    calls += Call(jsonSchema != null, text.toString(), first, since(began), failure, pieces)
                }
            }

            override fun close() = model.close()
        }
    }

    private fun since(nanos: Long) = (System.nanoTime() - nanos) / 1_000_000
}
