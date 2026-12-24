package com.scancade.scanner.desktop

import com.scancade.scanner.data.DocCategory
import com.scancade.scanner.desktop.receive.ReceivedFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.time.Instant

/**
 * The list of received files, kept in %USERPROFILE%\.scancade\history.json so it survives a
 * restart. Only names, places, sizes, times and kinds are kept here, never the files' contents.
 */
class HistoryStore(private val file: Path) {

    /** Newest first. A missing or damaged file gives an empty history. */
    fun load(): List<ReceivedFile> {
        val text = runCatching { String(Files.readAllBytes(file), Charsets.UTF_8) }.getOrNull() ?: return emptyList()
        val items = runCatching { JSONObject(text).getJSONArray("files") }.getOrNull() ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            runCatching {
                val item = items.getJSONObject(i)
                ReceivedFile(
                    name = item.getString("name"),
                    path = Paths.get(item.getString("path")),
                    size = item.getLong("size"),
                    mime = item.optString("mime", "application/octet-stream"),
                    device = item.optString("device", "Phone"),
                    receivedAt = Instant.ofEpochMilli(item.getLong("at")),
                    batch = item.optString("batch").ifEmpty { null },
                    type = item.optString("type").let { name -> DocCategory.entries.firstOrNull { it.name == name } },
                )
            }.getOrNull()
            // The list on screen tells its rows apart by these two, so none may stand there twice.
        }.distinctBy { it.path to it.receivedAt }.take(LIMIT)
    }

    /** The order the user gave the entries, by their ids. */
    fun loadOrder(): List<String> = runCatching {
        val ids = JSONObject(String(Files.readAllBytes(file), Charsets.UTF_8)).getJSONArray("order")
        List(ids.length()) { ids.getString(it) }
    }.getOrDefault(emptyList())

    fun save(files: List<ReceivedFile>, order: List<String> = emptyList()) {
        val items = JSONArray()
        files.take(LIMIT).forEach { f ->
            items.put(
                JSONObject()
                    .put("name", f.name)
                    .put("path", f.path.toString())
                    .put("size", f.size)
                    .put("mime", f.mime)
                    .put("device", f.device)
                    .put("at", f.receivedAt.toEpochMilli())
                    .put("batch", f.batch)
                    .put("type", f.type?.name),
            )
        }
        val text = JSONObject().put("v", 1).put("files", items).put("order", JSONArray(order)).toString(1)
        try {
            Files.createDirectories(file.parent)
            val temp = file.resolveSibling(file.fileName.toString() + ".new")
            Files.write(temp, text.toByteArray(Charsets.UTF_8))
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: IOException) {
            // The list on screen is still right; it just won't be there after a restart.
        }
    }

    companion object {
        /** The oldest entries drop off past this many. */
        const val LIMIT = 1000

        fun defaultFile(): Path = SettingsStore.homeFolder().resolve("history.json")
    }
}
