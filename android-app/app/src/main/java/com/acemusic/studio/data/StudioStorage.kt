package com.acemusic.studio.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore by preferencesDataStore(name = "acemusic_studio_prefs")

class StudioStorage(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val settingsKey = stringPreferencesKey("settings_json")
    private val jobsKey = stringPreferencesKey("jobs_json")

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        prefs[settingsKey]?.let { raw ->
            runCatching { json.decodeFromString<AppSettings>(raw) }.getOrNull()
        } ?: AppSettings()
    }

    val jobsFlow: Flow<List<MusicJob>> = context.dataStore.data.map { prefs ->
        prefs[jobsKey]?.let { raw ->
            runCatching { json.decodeFromString<List<MusicJob>>(raw) }.getOrNull()
        } ?: emptyList()
    }

    suspend fun getSettings(): AppSettings = settingsFlow.first()

    suspend fun saveSettings(settings: AppSettings) {
        context.dataStore.edit { prefs ->
            prefs[settingsKey] = json.encodeToString(settings)
        }
    }

    suspend fun getJobs(): List<MusicJob> = jobsFlow.first()

    suspend fun saveJobs(jobs: List<MusicJob>) {
        context.dataStore.edit { prefs ->
            prefs[jobsKey] = json.encodeToString(jobs)
        }
    }

    suspend fun upsertJob(job: MusicJob) {
        val current = getJobs().toMutableList()
        val idx = current.indexOfFirst { it.id == job.id }
        if (idx >= 0) {
            current[idx] = job
        } else {
            current.add(0, job)
        }
        saveJobs(current)
    }

    suspend fun deleteJob(jobId: String) {
        val updated = getJobs().filterNot { it.id == jobId }
        saveJobs(updated)
    }
}
