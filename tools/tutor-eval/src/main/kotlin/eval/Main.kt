package eval

import com.arashsajjadi.vocabsprig.tutor.Compute
import com.arashsajjadi.vocabsprig.tutor.ContextBuilder
import com.arashsajjadi.vocabsprig.tutor.DeviceConditions
import com.arashsajjadi.vocabsprig.tutor.ModelCatalog
import com.arashsajjadi.vocabsprig.tutor.ModelLoader
import com.arashsajjadi.vocabsprig.tutor.ModelStore
import com.arashsajjadi.vocabsprig.tutor.OptimiseOutcome
import com.arashsajjadi.vocabsprig.tutor.Optimiser
import com.arashsajjadi.vocabsprig.tutor.PromptRegistry
import com.arashsajjadi.vocabsprig.tutor.ResourceCoordinator
import com.arashsajjadi.vocabsprig.tutor.Tuning
import com.arashsajjadi.vocabsprig.tutor.TutorService
import com.arashsajjadi.vocabsprig.tutor.TutorStateStore
import com.arashsajjadi.vocabsprig.tutor.TutorStatus
import com.arashsajjadi.vocabsprig.tutor.WordFacts
import com.arashsajjadi.vocabsprig.tutor.openLiteRtModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.time.Instant
import java.time.temporal.ChronoUnit

private const val USAGE = """tutor-eval --model FILE --out DIR [options]
  --root DIR        repository root (default: current directory)
  --split NAME      full (default), smoke, screen, dev, v2 or holdout
  --catalog FILE    model files to accept, for candidates the app does not list
  --bucket A,B      only these tasks
  --limit N         at most N cases per task
  --backend NAME    auto (default: the app's optimiser), gpu or cpu
  --threads N       main-processor threads (default: the app's rule)
  --parallel N      cases judged at once on one shared engine (default 1); times are then not latency
  --shard I/N       only every N-th item from I, so N processes can split one run
  --shared-gpu      record that other work used the GPU, so times are not latency measurements
  --prompts FILE    instructions to try instead of the app's (for tuning on the dev split)
  --second-look     check each proposed correction again, as TutorService can
  --report-only     rebuild the report from DIR/results.jsonl"""

private fun parse(args: Array<String>): Map<String, String> {
    val options = mutableMapOf<String, String>()
    var i = 0
    while (i < args.size) {
        val name = args[i]
        require(name.startsWith("--")) { USAGE }
        if (name == "--report-only" || name == "--shared-gpu" || name == "--second-look") {
            options[name] = "true"
            i++
        } else {
            options[name] = requireNotNull(args.getOrNull(i + 1)) { USAGE }
            i += 2
        }
    }
    return options
}

private val json = Json { prettyPrint = false }

fun main(args: Array<String>) {
    val options = parse(args)
    val root = File(options["--root"] ?: ".").absoluteFile
    val eval = File(root, "tools/tutor-eval")
    val out = File(requireNotNull(options["--out"]) { USAGE }).apply { mkdirs() }
    val split = options["--split"] ?: "full"
    val set = load(eval, split)
    val results = File(out, "results.jsonl")
    val runFile = File(out, "run.json")

    if (options["--report-only"] == null) {
        runBlocking { evaluate(options, root, set, results, runFile) }
    }
    // Parallel workers finish in any order; the report lists cases in the set's order.
    val order = (set.scripts.map { it.id } + set.cases.map { it.id }).withIndex().associate { it.value to it.index }
    val rows = results.readLines().filter { it.isNotBlank() }.map { json.decodeFromString(Result.serializer(), it) }
        .sortedWith(compareBy({ order[it.case] ?: Int.MAX_VALUE }, { it.step }))
    val run = Json.parseToJsonElement(runFile.readText()).jsonObject
    val reviews = File(out, "reviews.jsonl").takeIf(File::isFile)?.readLines().orEmpty()
        .filter { it.isNotBlank() }.map { json.decodeFromString(Review.serializer(), it) }.associateBy { it.case }
    val report = File(out, "report.md")
    report.writeText(Report.build(set, rows, header(run, split), reviews))
    println("Report: $report")
}

fun load(eval: File, split: String): CaseSet = when (split) {
    "full" -> CaseSet(File(eval, "cases"))
    "smoke" -> CaseSet(File(eval, "cases"), limit = SMOKE_PER_BUCKET)
    "screen" -> CaseSet(File(eval, "cases"), sample = SCREEN_SAMPLE)
    "dev" -> CaseSet(File(eval, "cases/dev"), prefix = "dev-")
    "v2" -> CaseSet(File(eval, "cases/v2"), prefix = "v2-")
    "holdout" -> CaseSet(File(eval, "cases/holdout"), prefix = "holdout-")
    else -> error(USAGE)
}

private suspend fun evaluate(options: Map<String, String>, root: File, set: CaseSet, results: File, runFile: File) {
    val assets = File(root, "android/app/src/main/assets/tutor")
    val prompts = PromptRegistry((options["--prompts"]?.let(::File) ?: File(assets, "prompts.json")).readText())
    val catalog = ModelCatalog((options["--catalog"]?.let(::File) ?: File(assets, "models.json")).readText())
    val model = File(requireNotNull(options["--model"]) { USAGE }).absoluteFile
    val spec = requireNotNull(catalog.models.firstOrNull { it.bytes == model.length() }) { "Not a catalogued model file" }
    println("Checking the model file…")
    require(sha256(model) == spec.sha256) { "The file does not match ${spec.id}" }

    // The app loads models only from its own store; link the file there instead of copying gigabytes.
    val work = File(results.parentFile, "work").apply { mkdirs() }
    val store = File(work, "models").apply { mkdirs() }
    val linked = File(store, "${spec.sha256}.litertlm")
    Files.deleteIfExists(linked.toPath())
    Files.createSymbolicLink(linked.toPath(), model.toPath())

    val parallel = options["--parallel"]?.toInt() ?: 1
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val coordinator = ResourceCoordinator(scope, idleMillis = 15 * 60_000L)
    val cache = File(work, "cache").apply { mkdirs() }
    val opening = ModelLoader { file, settings -> openLiteRtModel(file.path, settings, cache.path) }
    // Parallel workers share one engine; a single worker loads and frees it as the app does.
    val engine = SharedLoader(opening)
    val recorder = Recorder(if (parallel > 1) engine else opening)
    val state = TutorStateStore(File(work, "state.json"))
    val context = ContextBuilder(prompts)
    val models = ModelStore(store, catalog)
    val secondLook = "--second-look" in options
    val service = TutorService(
        models, recorder, coordinator, prompts, context, state, OS_BUILD, supported = { true }, secondLook = secondLook,
    )
    val installed = models.installed().single()

    val threads = options["--threads"]?.toInt() ?: (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 6)
    require(parallel >= 1) { USAGE }
    require(parallel == 1 || options["--backend"] in setOf("gpu", "cpu")) { "--parallel needs --backend gpu or cpu" }
    val shard = options["--shard"]?.let(Shard::parse) ?: Shard.ALL
    val sharedGpu = "--shared-gpu" in options || shard.of > 1
    var measured: List<JsonElement> = emptyList()
    var greeting: String? = null
    when (val backend = options["--backend"] ?: "auto") {
        "auto" -> {
            val conditions = object : DeviceConditions {
                override fun deferReason(): String? = null
                override fun severeHeat() = false
                override fun cpuThreads() = threads
            }
            val optimiser = Optimiser(
                recorder, coordinator, context, state, conditions, catalog.runtime, OS_BUILD,
                elapsed = { System.nanoTime() / 1_000_000 }, now = System::currentTimeMillis, budgetMs = 10 * 60_000L,
            )
            val outcome = optimiser.run(installed) { println(it) }
            val tried = when (outcome) {
                is OptimiseOutcome.Done -> outcome.tuning.measurements.also { greeting = outcome.tuning.greeting }
                is OptimiseOutcome.NothingWorked -> error("No setup answered every test: ${outcome.measurements}")
                is OptimiseOutcome.Deferred -> error(outcome.reason)
            }
            measured = tried.map { Json.encodeToJsonElement(it) }
        }
        "gpu", "cpu" -> {
            val compute = Compute.valueOf(backend.uppercase())
            state.update {
                it.copy(
                    tuning = Tuning(
                        spec.sha256, catalog.runtime, OS_BUILD, compute, threads.takeIf { compute == Compute.CPU },
                        medianMs = 0, coldMs = 0, measuredAt = System.currentTimeMillis(), complete = false,
                        measurements = emptyList(),
                    ),
                )
            }
        }
        else -> error(USAGE)
    }
    val ready = service.status() as TutorStatus.Ready
    println("Using ${ready.settings}")

    val runner = Runner(service, coordinator, recorder, facts(File(root, "tools/tutor-eval/cases/facts.json")))
    val cancellation = runner.cancellation()
    println("Cancellation: $cancellation")

    val started = Instant.now().truncatedTo(ChronoUnit.SECONDS)
    val previous = runFile.takeIf(File::isFile)?.let { Json.parseToJsonElement(it.readText()).jsonObject }
    val run = mutableMapOf<String, JsonElement>(
        "model" to JsonPrimitive(spec.id),
        "sha256" to JsonPrimitive(spec.sha256),
        "revision" to JsonPrimitive(spec.revision),
        "runtime" to JsonPrimitive("${catalog.runtime} (desktop, litertlm-jvm)"),
        "prompts" to JsonPrimitive(prompts.version),
        "compute" to JsonPrimitive(ready.settings.compute.name),
        "threads" to (ready.settings.threads?.let(::JsonPrimitive) ?: JsonNull),
        "optimiser" to JsonArray(measured),
        "greeting" to (greeting?.let(::JsonPrimitive) ?: JsonNull),
        "cancellation" to JsonPrimitive(cancellation),
        "commit" to JsonPrimitive(git(root, "rev-parse", "HEAD")),
        "uncommitted" to JsonPrimitive(git(root, "status", "--porcelain", "android/app/src", "tools/tutor-eval/src", "tools/tutor-eval/cases").isNotBlank()),
        "cases" to JsonObject(caseHashes(File(root, "tools/tutor-eval/cases")).mapValues { JsonPrimitive(it.value) }),
        "machine" to JsonPrimitive(machine()),
        "parallel" to JsonPrimitive(parallel),
        "sharedGpu" to JsonPrimitive(sharedGpu),
        "secondLook" to JsonPrimitive(secondLook),
        "started" to (previous?.get("started") ?: JsonPrimitive(started.toString())),
    )
    runFile.writeText(Json { prettyPrint = true }.encodeToString(JsonObject(run)))

    val done = results.takeIf(File::isFile)?.readLines().orEmpty()
        .filter { it.isNotBlank() }.map { json.decodeFromString(Result.serializer(), it).case }.toSet()
    val limit = options["--limit"]?.toInt() ?: Int.MAX_VALUE
    val buckets = options["--bucket"]?.split(",")?.toSet() ?: BUCKETS.toSet()
    val items = BUCKETS.filter { it in buckets }.flatMap { bucket ->
        val scripts = set.scripts.filter { it.bucket == bucket }
            .map { script -> Item(script.id, isScript = true) { it.run(script) } }
        val cases = set.cases.filter { it.bucket == bucket }.map { case -> Item(case.id, isScript = false) { it.run(case) } }
        (scripts + cases).take(limit)
    }
    val pending = shard.take(items).filterNot { it.id in done }

    println("${pending.size} cases to run (${done.size} already done)")
    val began = System.nanoTime()
    var finished = 0
    val writing = Any()
    fun record(id: String, rows: List<Result>) = synchronized(writing) {
        results.appendText(rows.joinToString("") { json.encodeToString(Result.serializer(), it) + "\n" })
        finished++
        if (finished % 25 == 0 || finished == pending.size) {
            val seconds = (System.nanoTime() - began) / 1_000_000_000
            println("$finished/${pending.size} after ${seconds}s (last: $id ${rows.joinToString { it.outcome }})")
        }
    }
    // Multi-turn scripts run one at a time, before any parallel work.
    val alone = if (parallel > 1) pending.filter { it.isScript } else pending
    alone.forEach { record(it.id, it.run(runner)) }

    if (parallel > 1) {
        val queue = Channel<Item>(Channel.UNLIMITED)
        pending.filterNot { it.isScript }.forEach { queue.trySend(it) }
        queue.close()
        val saved = File(work, "state.json")
        coroutineScope {
            repeat(parallel) { index ->
                launch(Dispatchers.Default) {
                    // Each worker has its own copy of the tuning, so one loading cannot mark another unsafe.
                    val copy = File(work, "state-$index.json").also { saved.copyTo(it, overwrite = true) }
                    val own = Recorder(engine)
                    val held = ResourceCoordinator(scope, idleMillis = 15 * 60_000L)
                    val worker = TutorService(
                        models, own, held, prompts, context, TutorStateStore(copy), OS_BUILD, supported = { true },
                        secondLook = secondLook,
                    )
                    val runs = Runner(worker, held, own, facts(File(root, "tools/tutor-eval/cases/facts.json")))
                    for (item in queue) record(item.id, item.run(runs))
                    held.release()
                }
            }
        }
    }
    run["finished"] = JsonPrimitive(Instant.now().truncatedTo(ChronoUnit.SECONDS).toString())
    runFile.writeText(Json { prettyPrint = true }.encodeToString(JsonObject(run)))
    coordinator.release()
    engine.close()
    scope.cancel()
}

/** One case or script, run by whichever worker takes it. */
private class Item(val id: String, val isScript: Boolean, val run: suspend (Runner) -> List<Result>)

fun facts(file: File): Map<String, WordFacts> =
    Json.parseToJsonElement(file.readText()).jsonObject.mapValues { (_, value) ->
        val o = value.jsonObject
        fun text(key: String) = o[key]?.jsonPrimitive?.contentOrNull
        fun list(key: String) = (o[key] as? JsonArray).orEmpty().map { it.jsonPrimitive.content }
        WordFacts(
            senseId = requireNotNull(text("senseId")), lemma = requireNotNull(text("lemma")), pos = text("pos"),
            meaning = text("meaning"), example = text("example"), collocations = list("collocations"),
            usageNote = text("usageNote"), forms = list("forms"),
        )
    }

private fun header(run: JsonObject, split: String): List<Pair<String, String>> {
    fun text(key: String) = run[key]?.jsonPrimitive?.contentOrNull ?: "—"
    val optimiser = (run["optimiser"] as? JsonArray).orEmpty().joinToString("; ") { m ->
        val o = m.jsonObject
        fun value(key: String) = o[key]?.jsonPrimitive?.contentOrNull
        val failure = value("failure")
        if (failure != null) "${value("compute")} failed: ${failure.take(80)}"
        else "${value("compute")} median ${value("medianMs")} ms, cold load ${value("coldMs")} ms, ${o["correct"]?.jsonPrimitive?.int}/${o["total"]?.jsonPrimitive?.int} probes"
    }
    return listOfNotNull(
        "Split" to split,
        "Model" to "${text("model")} (sha256 ${text("sha256").take(12)}…, revision ${text("revision").take(8)})",
        "Runtime" to text("runtime"),
        "Prompts" to text("prompts"),
        ("Second look" to "each proposed correction checked again")
            .takeIf { run["secondLook"]?.jsonPrimitive?.contentOrNull == "true" },
        "Processor" to text("compute") + (run["threads"]?.takeIf { it != JsonNull }?.let { ", $it threads" } ?: ""),
        optimiser.takeIf { it.isNotEmpty() }?.let { "Optimiser" to it },
        "Machine" to text("machine"),
        run["parallel"]?.jsonPrimitive?.int?.takeIf { it > 1 }?.let {
            "Parallel" to "$it cases at once on one engine; times are not latency measurements"
        },
        ("GPU" to "shared with other evaluations; times are not latency measurements")
            .takeIf { run["sharedGpu"]?.jsonPrimitive?.contentOrNull == "true" },
        "Cancellation midway" to text("cancellation"),
        "Commit" to text("commit").take(10) + if (text("uncommitted") == "true") " (with uncommitted changes)" else "",
        "Run" to "${text("started")} to ${text("finished")}",
    )
}

private fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(1 shl 20)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private fun caseHashes(directory: File): Map<String, String> =
    directory.listFiles().orEmpty().filter { it.isFile }.sortedBy { it.name }.associate { it.name to sha256(it).take(16) }

private fun git(root: File, vararg args: String): String = runCatching {
    val process = ProcessBuilder(listOf("git") + args).directory(root).redirectErrorStream(true).start()
    process.inputStream.bufferedReader().readText().trim().also { process.waitFor() }
}.getOrDefault("unknown")

/** Hardware only, no host or user names. */
private fun machine(): String {
    val cpu = runCatching {
        File("/proc/cpuinfo").readLines().first { it.startsWith("model name") }.substringAfter(":").trim()
    }.getOrDefault("unknown processor")
    val gpu = runCatching {
        val process = ProcessBuilder("nvidia-smi", "--query-gpu=name", "--format=csv,noheader").start()
        process.inputStream.bufferedReader().readText().trim().also { process.waitFor() }
    }.getOrDefault("")
    val ram = runCatching {
        File("/proc/meminfo").readLines().first { it.startsWith("MemTotal") }.filter(Char::isDigit).toLong() / 1_048_576
    }.getOrDefault(0)
    return listOf(
        cpu, "${Runtime.getRuntime().availableProcessors()} threads", "$ram GB RAM", gpu,
        "${System.getProperty("os.name")} ${System.getProperty("os.version")}",
    ).filter { it.isNotBlank() }.joinToString(", ")
}

private const val OS_BUILD = "desktop"
const val SMOKE_PER_BUCKET = 5

/** Screening compares many models, so it weights the judged sentences, where the gates are measured. */
val SCREEN_SAMPLE = BUCKETS.associateWith { if (it in setOf("errors", "valid", "usage", "ambiguous")) 60 else 20 }
