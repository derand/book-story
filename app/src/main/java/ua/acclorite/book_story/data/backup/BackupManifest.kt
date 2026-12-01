/*
 * Book's Story — free and open-source Material You eBook reader.
 * Copyright (C) 2026 derand
 * Copyright (C) 2024-2026 Acclorite
 * SPDX-License-Identifier: GPL-3.0-only
 */

package ua.acclorite.book_story.data.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import ua.acclorite.book_story.domain.model.backup.BackupManifest

/**
 * The version of the archive's own layout — which entries exist and what they
 * hold. Raised only when a reader of the old layout would misread the new one;
 * a new manifest field that an old reader can ignore does not count.
 */
const val BACKUP_FORMAT = 1

/** Where each part of a backup lives inside the zip. */
object BackupEntries {
    const val MANIFEST = "manifest.json"
    const val DATABASE = "database/book_db"
    const val SETTINGS = "datastore/data_store.preferences_pb"
    const val COVERS = "covers/"
    const val OWNED_BOOKS = "owned_books/"
}

/**
 * The names the live library goes by, which a backup reads and a restore
 * writes. Each must match its owner: `AppModule` (the database), `DataStoreImpl`
 * (the settings), `CoverImageHandlerImpl` and `OwnedBookFiles`.
 */
object LiveFiles {
    const val DATABASE = "book_db"
    const val DATA_STORE = "data_store"
    const val COVERS = "covers"
    const val OWNED_BOOKS = "owned_books"
}

private val prettyJson = Json { prettyPrint = true }

/** The manifest as `manifest.json` holds it. */
fun BackupManifest.toJson(): String = prettyJson.encodeToString(
    JsonObject.serializer(),
    buildJsonObject {
        put("format", format)
        put("schema", schema)
        put("versionCode", versionCode)
        put("versionName", versionName)
        put("applicationId", applicationId)
        put("filesDir", filesDir)
        put("createdAt", createdAt)
        put("counts", buildJsonObject {
            put("books", counts.books)
            put("sessions", counts.sessions)
            put("covers", counts.covers)
            put("ownedBooks", counts.ownedBooks)
        })
        put("sources", buildJsonArray {
            sources.forEach { add(it.toJson()) }
        })
    }
)

/**
 * Reads a manifest, or throws. Every field is required: a manifest
 * missing one is not a backup this app wrote, and guessing a default
 * for [schema] is exactly how a newer database would get past the check.
 */
fun backupManifestFromJson(text: String): BackupManifest {
    val root = Json.parseToJsonElement(text).jsonObject
    fun JsonObject.requireString(key: String): String =
        optionalString(key) ?: throw IllegalArgumentException("No \"$key\" in the manifest.")
    fun JsonObject.requireInt(key: String): Int =
        get(key)?.jsonPrimitive?.int
            ?: throw IllegalArgumentException("No \"$key\" in the manifest.")

    val counts = root["counts"]?.jsonObject
        ?: throw IllegalArgumentException("No \"counts\" in the manifest.")

    return BackupManifest(
        format = root.requireInt("format"),
        schema = root.requireInt("schema"),
        versionCode = root.requireInt("versionCode"),
        versionName = root.requireString("versionName"),
        applicationId = root.requireString("applicationId"),
        filesDir = root.requireString("filesDir"),
        createdAt = root["createdAt"]?.jsonPrimitive?.long
            ?: throw IllegalArgumentException("No \"createdAt\" in the manifest."),
        counts = BackupManifest.Counts(
            books = counts.requireInt("books"),
            sessions = counts.requireInt("sessions"),
            covers = counts.requireInt("covers"),
            ownedBooks = counts.requireInt("ownedBooks")
        ),
        sources = root["sources"]?.jsonArray.orEmpty().map { backupSourceFromJson(it.jsonObject) }
    )
}

internal fun BackupManifest.Source.toJson(): JsonObject = buildJsonObject {
    put("provider", provider)
    put("name", name)
    put("authority", authority)
}

internal fun backupSourceFromJson(json: JsonObject): BackupManifest.Source = BackupManifest.Source(
    provider = json.optionalString("provider"),
    name = json.optionalString("name"),
    authority = json.optionalString("authority")
)

internal fun JsonObject.optionalString(key: String): String? =
    get(key)?.jsonPrimitive?.takeIf { it.isString }?.content
