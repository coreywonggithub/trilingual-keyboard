package dev.patrickgold.florisboard.app

import dev.patrickgold.florisboard.diagnostics.flightLine
import dev.patrickgold.jetpref.datastore.model.PreferenceData
import dev.patrickgold.jetpref.datastore.model.PreferenceModel
import dev.patrickgold.jetpref.datastore.runtime.DataStore
import dev.patrickgold.jetpref.datastore.runtime.DataStoreWriter
import dev.patrickgold.jetpref.datastore.runtime.LoadStrategy
import dev.patrickgold.jetpref.datastore.runtime.PersistStrategy
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

private class TwoSettings : PreferenceModel() {
    val first = string(key = "first", default = "0")
    val second = string(key = "second", default = "0")
    override val declaredPreferenceEntries: Map<TypedKey, PreferenceData<*>> =
        listOf(first, second).associateBy { it.typedKey }
}

/** A slow disk that remembers what was last written to it. */
private class SlowDisk : DataStoreWriter {
    @Volatile var content = ""
    override suspend fun write(rawDatastoreContent: String) {
        delay(60)
        content = rawDatastoreContent
    }
}

/** The library makes its stores for generated models only; the constructor behind that is all this test needs. */
@Suppress("UNCHECKED_CAST")
private fun storeOf(model: TwoSettings): DataStore<TwoSettings> =
    DataStore::class.java.declaredConstructors.first { it.parameterCount == 1 }
        .apply { isAccessible = true }.newInstance(model) as DataStore<TwoSettings>

class ShieldedPreferencesTest : FunSpec({
    suspend fun open(shielded: Boolean): Pair<TwoSettings, SlowDisk> {
        val model = TwoSettings()
        if (shielded) model.shieldSaves() shouldBe true
        val disk = SlowDisk()
        storeOf(model).init(LoadStrategy.Disabled, PersistStrategy.UseWriter(disk)).getOrThrow()
        return model to disk
    }

    /** Someone saves a setting and is cancelled while the disk is still busy, like a tap on stop. */
    suspend fun saveAndBeCancelled(model: TwoSettings) {
        val job = CoroutineScope(Dispatchers.Default).launch { model.first.set("1") }
        delay(20)
        job.cancel()
        delay(150)
    }

    test("why the shield exists: without it one cancelled save ends all later ones") {
        // Should this ever fail, JetPref has fixed it and ShieldedPreferences.kt can go.
        val (model, _) = open(shielded = false)
        saveAndBeCancelled(model)
        runCatching { withTimeout(2_000) { model.second.set("9").getOrThrow() } }.isFailure shouldBe true
    }

    test("with the shield the cancelled save arrives and the next one works") {
        val (model, disk) = open(shielded = true)
        saveAndBeCancelled(model)
        disk.content shouldContain "first"
        withTimeout(2_000) { model.second.set("9").getOrThrow() }
        disk.content shouldContain "second"
        model.second.get() shouldBe "9"
    }

    test("a save asked for by someone already cancelled does no harm either") {
        val (model, _) = open(shielded = true)
        repeat(20) { round ->
            CoroutineScope(Dispatchers.Default).launch(start = CoroutineStart.UNDISPATCHED) {
                cancel()
                model.first.set("$round")
            }
        }
        withTimeout(5_000) { model.second.set("9").getOrThrow() }
        model.second.get() shouldBe "9"
    }

    test("every setting of the real keyboard is shielded") {
        FlorisPreferenceModelImpl().shieldSaves() shouldBe true
    }

    test("a line of the log stays one valid line whatever is in it") {
        flightLine(5, "state", listOf("from" to "a\"b\\c\nd", "tookMs" to 12L, "ok" to true, "none" to null)) shouldBe
            "{\"t\":5,\"ev\":\"state\",\"from\":\"a\\\"b\\\\c d\",\"tookMs\":12,\"ok\":true}"
    }
})
