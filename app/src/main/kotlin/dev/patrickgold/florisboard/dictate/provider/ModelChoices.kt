/*
 * Copyright (C) 2026 The Trilingual Keyboard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 */
package dev.patrickgold.florisboard.dictate.provider

/** The two models dictation uses: one turns the voice into text, the other rewords it. */
enum class ModelJob { VOICE, REWORDING }

/** One line of the model lists in the tool bar. */
data class ModelChoice(
    val providerId: String,
    val providerName: String,
    val model: String,
    val selected: Boolean,
)

/**
 * The short model lists behind the wave and the pen: the known-good models of every provider that is set up,
 * plus whatever model each one is set to now. The full catalogs stay in the settings.
 *
 * A list always changes the model that is really used. With real-time dictation on, a provider that streams uses
 * its streaming model, and one set to do both jobs in a single call uses a chat model that hears audio
 * (DictateController.openRealtimeSession and transcribe), so [slot] picks the matching field.
 */
object ModelChoices {

    private enum class Slot { TRANSCRIPTION, REALTIME, AUDIO_CHAT, CHAT }

    private fun slot(kind: ModelJob, account: ProviderAccount, preset: ProviderPreset, realtime: Boolean): Slot = when {
        kind == ModelJob.REWORDING -> Slot.CHAT
        realtime && preset.supportsRealtime && account.hasKey -> Slot.REALTIME
        account.transcriptionViaChat -> Slot.AUDIO_CHAT
        else -> Slot.TRANSCRIPTION
    }

    /** @param downloaded the on-device models that are on the phone; others cannot be chosen here. */
    fun list(
        kind: ModelJob,
        accounts: ProviderAccounts,
        activeProviderId: String,
        realtime: Boolean = false,
        downloaded: List<String> = emptyList(),
    ): List<ModelChoice> {
        val builtIn = ProviderRegistry.presets.map { it.id }
        val custom = accounts.accounts.values.filter { it.isCustom }.sortedBy { it.displayName.lowercase() }.map { it.providerId }
        return (builtIn + custom).flatMap { id ->
            val account = accounts.getOrEmpty(id)
            val preset = presetFor(account) ?: return@flatMap emptyList()
            val active = id == activeProviderId
            val capable = if (kind == ModelJob.VOICE) preset.capabilities.transcription else preset.capabilities.chat
            if (!capable || !(active || isSetUp(kind, account, preset, downloaded))) return@flatMap emptyList()
            val slot = slot(kind, account, preset, realtime)
            val current = currentModel(slot, account, preset)
            val known = when (slot) {
                Slot.TRANSCRIPTION -> preset.curatedTranscriptionModels
                Slot.REALTIME -> preset.curatedRealtimeModels
                Slot.AUDIO_CHAT -> preset.curatedAudioChatModels
                Slot.CHAT -> preset.curatedChatModels
            }.let { models ->
                if (preset.id == ProviderRegistry.LOCAL.id) (models + downloaded).filter { it in downloaded } else models
            }
            // In its own order, so choosing one never moves the lines under the finger.
            (if (current in known) known else listOf(current) + known)
                .filter { it.isNotBlank() }
                .distinct()
                .map { model ->
                    ModelChoice(
                        providerId = id,
                        providerName = account.displayName.ifBlank { if (account.isCustom) "Custom server" else preset.displayName },
                        model = model,
                        selected = active && model == current,
                    )
                }
        }
    }

    /** The keyring with [choice] stored as its provider's model; making that provider active is the caller's part. */
    fun choose(kind: ModelJob, accounts: ProviderAccounts, choice: ModelChoice, realtime: Boolean = false): ProviderAccounts =
        accounts.edit(choice.providerId) { account ->
            val preset = presetFor(account) ?: return@edit account
            when (slot(kind, account, preset, realtime)) {
                Slot.CHAT -> account.copy(chatModel = choice.model)
                Slot.REALTIME -> account.copy(realtimeModel = choice.model)
                Slot.TRANSCRIPTION, Slot.AUDIO_CHAT -> account.copy(transcriptionModel = choice.model)
            }
        }

    /** What to call [model] in a narrow list: the on-device models by name, others without their vendor prefix. */
    fun shortName(model: String): String =
        LocalModelCatalog.byId(model)?.displayName ?: model.substringAfterLast('/').ifBlank { model }

    private fun currentModel(slot: Slot, account: ProviderAccount, preset: ProviderPreset): String {
        val (own, default) = when (slot) {
            Slot.CHAT -> account.chatModel to preset.defaultChatModel
            Slot.REALTIME -> account.realtimeModel to preset.defaultRealtimeModel
            Slot.TRANSCRIPTION, Slot.AUDIO_CHAT -> account.transcriptionModel to preset.defaultTranscriptionModel
        }
        // A model OpenAI is switching off already goes out as its replacement, so that is the one to light up.
        return OpenAiModelRetirements.resolve(preset.baseUrl, own.trim().ifBlank { default.orEmpty() })
    }

    private fun isSetUp(kind: ModelJob, account: ProviderAccount, preset: ProviderPreset, downloaded: List<String>): Boolean = when {
        preset.id == ProviderRegistry.LOCAL.id -> downloaded.isNotEmpty()
        preset.apiKeyUrl != null -> account.hasKey
        else -> (if (kind == ModelJob.VOICE) account.transcriptionModel else account.chatModel).isNotBlank()
    }

    private fun presetFor(account: ProviderAccount): ProviderPreset? =
        if (account.isCustom) ProviderRegistry.custom(account.customBaseUrl) else ProviderRegistry.byId(account.providerId)
}
