/*
 * Copyright (C) 2026 The FlorisBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License").
 */

package dev.patrickgold.florisboard.app

import dev.patrickgold.florisboard.diagnostics.FlightLog
import dev.patrickgold.jetpref.datastore.model.PreferenceData
import dev.patrickgold.jetpref.datastore.model.PreferenceModel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/*
 * JetPref 0.3.0 saves every setting through one coroutine, which reports back to whoever asked. When the asker is
 * cancelled while its write is running (a tap on stop, a panel that closes), that report throws inside the writer
 * and the writer ends without a sound: from then on every `set()` in this process throws a CancellationException
 * and nothing is saved any more. Dictation took that exception for a tap on stop and left "rewording" on the
 * screen, after every dictation, until the phone was restarted. In a test with the real
 * library, cancelling 0.2 ms into a write killed it 59 times out of 60.
 *
 * The library hands each preference its save handler through [PreferenceData.init], so that is where all of the
 * almost 200 places that save something can be protected at once, JetPref's own switches included.
 */

/** A preference whose saves always run to their end, even when whoever asked for them has gone. */
private class ShieldedPreference<V : Any>(private val inner: PreferenceData<V>) : PreferenceData<V> by inner {
    override suspend fun init(value: V?, persistHandler: PreferenceData.ValuePersistHandler<V>) {
        inner.init(value, ShieldedHandler(inner.key, persistHandler))
    }
}

private class ShieldedHandler<V : Any>(
    private val key: String,
    private val inner: PreferenceData.ValuePersistHandler<V>,
) : PreferenceData.ValuePersistHandler<V> {
    override suspend fun onValueChanged(newValue: V?): Result<Unit> = withContext(NonCancellable) {
        // A save that fails must not look like a cancelled caller: the setting stays in memory, the log says so.
        val result = try {
            inner.onValueChanged(newValue)
        } catch (t: Throwable) {
            Result.failure(IllegalStateException("Setting not saved: $key", t))
        }
        result.onFailure { FlightLog.problem("setting-not-saved", it, "key" to key) }
        result
    }
}

/**
 * Puts the shield around every preference of this model. The generated model keeps them in a private field that its
 * data store reads for each load and import. Returns false when that field is not what it was (a newer JetPref).
 */
internal fun PreferenceModel.shieldSaves(): Boolean = runCatching {
    val field = javaClass.getDeclaredField("declaredPreferenceEntries").apply { isAccessible = true }
    field.set(this, declaredPreferenceEntries.mapValues { (_, preference) -> ShieldedPreference(preference) })
    declaredPreferenceEntries.values.all { it is ShieldedPreference<*> }
}.getOrDefault(false)
