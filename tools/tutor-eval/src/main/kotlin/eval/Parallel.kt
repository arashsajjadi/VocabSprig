package eval

import com.arashsajjadi.vocabsprig.tutor.LoadedModel
import com.arashsajjadi.vocabsprig.tutor.ModelLoader
import com.arashsajjadi.vocabsprig.tutor.ModelSettings
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * Loads the model once and gives every parallel worker the same engine, so the weights are in memory once.
 * A worker closing its handle keeps the engine; [close] frees it. Only the evaluation does this: the app
 * uses one model for one request at a time.
 */
class SharedLoader(private val inner: ModelLoader) : ModelLoader, AutoCloseable {
    private val mutex = Mutex()
    private var shared: Pair<ModelSettings, LoadedModel>? = null

    override suspend fun load(file: File, settings: ModelSettings): LoadedModel = mutex.withLock {
        val (loaded, model) = shared ?: (settings to inner.load(file, settings)).also { shared = it }
        require(loaded == settings) { "Parallel workers must use one configuration" }
        object : LoadedModel by model {
            override fun close() = Unit
        }
    }

    override fun close() {
        shared?.second?.close()
        shared = null
    }
}

/** Every [of]-th item, starting at [index], so several processes can split one run between them. */
data class Shard(val index: Int, val of: Int) {
    init {
        require(of >= 1 && index in 0 until of) { "Not a shard: $index/$of" }
    }

    fun <T> take(items: List<T>): List<T> = items.filterIndexed { position, _ -> position % of == index }

    companion object {
        val ALL = Shard(0, 1)

        fun parse(text: String): Shard {
            val (index, of) = text.split("/").map { it.trim().toInt() }
            return Shard(index, of)
        }
    }
}
