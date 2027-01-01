package com.arashsajjadi.vocabsprig.tutor

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.SystemClock
import com.arashsajjadi.vocabsprig.AppGraph
import com.arashsajjadi.vocabsprig.download.Download
import com.arashsajjadi.vocabsprig.download.Downloads
import com.arashsajjadi.vocabsprig.download.RemoteFile
import java.io.File

/**
 * The optional on-device tutor, created on first use like the rest of the graph. Tests pass their own
 * loader and catalogue, since no test can hold a real model.
 */
class TutorModule(
    private val graph: AppGraph,
    modelLoader: ModelLoader? = null,
    modelCatalog: ModelCatalog? = null,
    private val supported: () -> Boolean = LiteRtLoader::supported,
) {
    private val app = graph.app
    private val directory = File(app.noBackupFilesDir, DIRECTORY)

    /** Whether the phone's processor can run the runtime at all. */
    val deviceSupported: Boolean get() = supported()

    val catalog by lazy { modelCatalog ?: ModelCatalog(asset(ModelCatalog.ASSET)) }
    private val prompts by lazy { PromptRegistry(asset(PromptRegistry.ASSET)) }
    val promptVersion: String get() = prompts.version
    /** What the runtime builds from a model; Android may delete it when storage runs short. */
    private val runtimeCache by lazy { File(app.cacheDir, "litert") }
    val models by lazy {
        ModelStore(File(directory, "models"), catalog, runtimeCache, totalMemoryMb = { conditions.totalMemoryMb() })
    }
    val coordinator: ResourceCoordinator get() = graph.coordinator
    private val stateFile = File(directory, "state.json")
    val state by lazy { TutorStateStore(stateFile) }
    /** False until a model has been asked for or loaded, so that opening the app need not build the checker. */
    val used: Boolean get() = stateFile.exists()
    private val loader by lazy { modelLoader ?: LiteRtLoader(runtimeCache) }
    private val context by lazy { ContextBuilder(prompts) }
    val threads by lazy { ThreadStore(graph.store, graph.clock) }

    /** Results measured before a system update may no longer hold. */
    private val osBuild = Build.FINGERPRINT

    val service by lazy {
        TutorService(
            models, loader, coordinator, prompts, context, state, osBuild, supported,
            deferReason = { conditions.checkDeferReason(it) },
            offered = {
                val phone = PhoneFacts(deviceSupported, conditions.totalMemoryMb(), conditions.lowMemoryDevice())
                offersAny(catalog.models, phone)
            },
        )
    }
    val conditions: DeviceConditions by lazy { AndroidConditions(app) }
    val optimiser by lazy {
        Optimiser(
            loader, coordinator, context, state, conditions, catalog.runtime, osBuild,
            elapsed = SystemClock::elapsedRealtime, now = graph.clock::nowMs,
        )
    }

    /** The download of a model, as the background work sees it. */
    fun download(modelId: String): Download? {
        val spec = catalog.models.firstOrNull { it.id == modelId } ?: return null
        val tier = Tier.of(spec) ?: return null
        return Download(
            id = Downloads.MODEL_PREFIX + spec.id,
            name = "${tier.label} sentence checker",
            files = listOf(RemoteFile(spec.downloadUrl, spec.bytes, spec.sha256)),
            // What the runtime builds from the model when it first loads it.
            extraBytes = spec.bytes / 4,
            present = { models.installed(spec) != null },
            adopt = { _, file -> models.adopt(file, spec, spec.sha256) },
        )
    }

    private fun asset(path: String): String = app.assets.open(path).bufferedReader().use { it.readText() }

    companion object {
        const val DIRECTORY = "tutor"
    }
}

class AndroidConditions(private val context: Context) : DeviceConditions {
    private val power get() = context.getSystemService(PowerManager::class.java)

    override fun deferReason(): String? = when {
        power.isPowerSaveMode -> "Battery saver is on. Turn it off or try later."
        severeHeat() -> "The phone is warm. Let it cool down and try again."
        memory().lowMemory -> LOW_MEMORY
        lowBattery() -> "The battery is low. Charge the phone, then test."
        else -> null
    }

    private fun lowBattery(): Boolean {
        val battery = context.getSystemService(BatteryManager::class.java)
        return !battery.isCharging && battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) in 1 until LOW_BATTERY
    }

    override fun checkDeferReason(loadingBytes: Long?): String? = when {
        severeHeat() -> "The phone is too warm to check sentences now. Let it cool down, then try again."
        loadingBytes != null && shortOfMemory(loadingBytes) -> LOW_MEMORY
        else -> null
    }

    /** Already low, or without room for half the model's weights above the system's own threshold. */
    private fun shortOfMemory(modelBytes: Long): Boolean = memory().let {
        it.lowMemory || it.availMem > 0 && it.availMem - it.threshold < modelBytes / 2
    }

    override fun severeHeat(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE

    /** Half the cores, within bounds, so the phone stays responsive. */
    override fun cpuThreads(): Int = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 6)

    override fun totalMemoryMb(): Long = memory().totalMem / (1024 * 1024)

    override fun lowMemoryDevice(): Boolean =
        context.getSystemService(ActivityManager::class.java).isLowRamDevice

    override fun availableMemoryMb(): Long = memory().availMem / (1024 * 1024)

    override fun warm(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE

    override fun appMemoryMb(): Int? {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        return info.totalPss.takeIf { it > 0 }?.let { it / 1024 }
    }

    private fun memory() = ActivityManager.MemoryInfo().also {
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(it)
    }

    private companion object {
        const val LOW_BATTERY = 15
        const val LOW_MEMORY = "Not enough memory is free right now. Close other apps and try again."
    }
}
