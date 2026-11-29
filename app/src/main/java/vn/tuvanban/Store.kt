package vn.tuvanban

import android.content.Context
import android.net.Uri
import android.util.Base64
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class Attachment(val bytes: ByteArray, val name: String, val mime: String)

enum class ImportMode { Merge, Overwrite }

class ImportResult(val data: Data, val added: Int, val skipped: Int, val trash: Int)

/**
 * File đính kèm + sao lưu / khôi phục (định dạng tvb-json v2 / tvb-zip v1).
 *
 * Từ bản Room, dữ liệu chính sống trong [TvbDatabase], không còn đọc/ghi
 * toàn bộ qua [load]/[save] mỗi lần sửa. Hai hàm đó chỉ còn dùng 1 lần
 * trong [DocRepository.migrateIfNeeded] để chuyển dữ liệu cũ sang Room;
 * file data.json / data.json.bak được giữ lại làm bản dự phòng.
 */
class Store(private val ctx: Context) {
    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    private val root: File = ctx.filesDir
    private val filesDir = File(root, "files").apply { mkdirs() }
    private val dataFile get() = File(root, "data.json")

    // ---------------------------------------------------------------- dữ liệu chính

    fun load(): Data {
        fun parse(f: File): Data? = try {
            if (f.exists()) json.decodeFromString(Data.serializer(), f.readText()) else null
        } catch (e: Exception) {
            null
        }
        return (parse(dataFile) ?: parse(File(root, "data.json.bak")) ?: Data()).syncCategories()
    }

    @Synchronized
    fun save(d: Data) {
        val tmp = File(root, "data.json.tmp")
        tmp.writeText(json.encodeToString(Data.serializer(), d))
        if (dataFile.exists()) dataFile.copyTo(File(root, "data.json.bak"), overwrite = true)
        if (!tmp.renameTo(dataFile)) {
            tmp.copyTo(dataFile, overwrite = true)
            tmp.delete()
        }
    }

    // ---------------------------------------------------------------- bản quyền & sao lưu

    private val licenseFile get() = File(root, "license.key")
    private val lastBackupFile get() = File(root, "last_backup.txt")
    fun readLicense(): String? = if (licenseFile.exists()) licenseFile.readText() else null
    fun writeLicense(key: String) = licenseFile.writeText(key.trim())
    fun readLastBackupEpochMs(): Long? = if (lastBackupFile.exists()) lastBackupFile.readText().trim().toLongOrNull() else null
    fun writeLastBackupEpochMs(ms: Long) = lastBackupFile.writeText(ms.toString())

    // ---------------------------------------------------------------- file đính kèm

    private fun safe(s: String) = s.map { if (it.isLetterOrDigit() && it.code < 128 || it == '_' || it == '-') it else '_' }.joinToString("")

    private fun extOf(name: String): String =
        name.substringAfterLast('.', "").lowercase().takeIf { it.isNotEmpty() && it.length <= 10 && it.all { c -> c.isLetterOrDigit() } } ?: "bin"

    fun attachFile(id: String, fileName: String) = File(filesDir, "${safe(id)}.${extOf(fileName)}")

    fun saveAttachmentFromUri(id: String, uri: Uri): Pair<String, String> {
        val name = displayName(uri) ?: "tep_dinh_kem"
        deleteAttachment(id)
        val out = attachFile(id, name)
        ctx.contentResolver.openInputStream(uri)!!.use { input -> out.outputStream().use { input.copyTo(it) } }
        return name to guessMime(name)
    }

    fun displayName(uri: Uri): String? {
        ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    fun saveAttachmentBytes(id: String, name: String, bytes: ByteArray) {
        deleteAttachment(id)
        attachFile(id, name).writeBytes(bytes)
    }

    fun readAttachment(doc: Doc): Attachment? {
        if (!doc.hasFile) return null
        val name = doc.fileName ?: "tep_dinh_kem"
        val f = attachFile(doc.id, name)
        if (!f.exists()) return null
        val mime = doc.fileType?.takeIf { it.isNotEmpty() } ?: guessMime(name)
        return Attachment(f.readBytes(), name, mime)
    }

    fun deleteAttachment(id: String) {
        val prefix = safe(id) + "."
        filesDir.listFiles()?.filter { it.name.startsWith(prefix) }?.forEach { it.delete() }
    }

    fun clearAttachments() {
        filesDir.listFiles()?.forEach { it.delete() }
    }

    /** Sao chép file đính kèm ra thư mục cache với tên chuẩn hóa để mở/chia sẻ. */
    fun exportToCache(doc: Doc): File? {
        val a = readAttachment(doc) ?: return null
        val dir = File(ctx.cacheDir, "open").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, makeDownloadName(doc))
        f.writeBytes(a.bytes)
        return f
    }

    // ---------------------------------------------------------------- sao lưu

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private fun encodeDocWithAttachment(doc: Doc): JsonObject {
        val base = json.encodeToJsonElement(Doc.serializer(), doc).jsonObject
        val a = readAttachment(doc) ?: return base
        return buildJsonObject {
            base.forEach { (k, v) -> put(k, v) }
            put("fileData", "data:${a.mime};base64,${Base64.encodeToString(a.bytes, Base64.NO_WRAP)}")
            put("fileName", a.name)
            put("fileType", a.mime)
        }
    }

    fun exportJson(d: Data, out: OutputStream) {
        val docs = d.docs.map { encodeDocWithAttachment(it) }
        val trash = d.trash.map { encodeDocWithAttachment(it) }
        val root = buildJsonObject {
            put("app", "TuVanBan")
            put("format", "tvb-json")
            put("version", 2)
            put("exportedAt", nowIso())
            put("documents", JsonArray(docs))
            put("trash", JsonArray(trash))
            put("types", json.encodeToJsonElement(ListSerializer(String.serializer()), d.types))
            put("fields", json.encodeToJsonElement(ListSerializer(String.serializer()), d.fields))
            put("relations", json.encodeToJsonElement(ListSerializer(Relation.serializer()), d.relations))
        }
        out.write(root.toString().toByteArray(Charsets.UTF_8))
        out.flush()
    }

    fun exportZip(d: Data, out: OutputStream) {
        ZipOutputStream(out).use { zip ->
            val meta = mutableListOf<JsonElement>()
            for (doc in d.docs + d.trash) {
                val a = readAttachment(doc) ?: continue
                val path = "files/${safe(doc.id)}.${extOf(a.name)}"
                zip.putNextEntry(ZipEntry(path))
                zip.write(a.bytes)
                zip.closeEntry()
                meta.add(buildJsonObject {
                    put("docId", doc.id)
                    put("path", path)
                    put("fileName", a.name)
                    put("fileType", a.mime)
                    put("size", a.bytes.size)
                    put("sha256", sha256(a.bytes))
                })
            }
            fun putEntry(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            putEntry("documents.json", json.encodeToString(ListSerializer(Doc.serializer()), d.docs))
            putEntry("trash.json", json.encodeToString(ListSerializer(Doc.serializer()), d.trash))
            putEntry("categories.json", buildJsonObject {
                put("types", json.encodeToJsonElement(ListSerializer(String.serializer()), d.types))
                put("fields", json.encodeToJsonElement(ListSerializer(String.serializer()), d.fields))
            }.toString())
            putEntry("relations.json", json.encodeToString(ListSerializer(Relation.serializer()), d.relations))
            putEntry("manifest.json", buildJsonObject {
                put("app", "TuVanBan")
                put("format", "tvb-zip")
                put("version", 1)
                put("exportedAt", nowIso())
                put("counts", buildJsonObject {
                    put("documents", d.docs.size)
                    put("trash", d.trash.size)
                    put("files", meta.size)
                    put("relations", d.relations.size)
                })
                put("files", JsonArray(meta))
            }.toString())
        }
    }

    private class Imp(val doc: Doc, val att: Attachment?)

    private fun JsonObject.str(k: String): String = (this[k] as? JsonPrimitive)?.contentOrNull ?: ""

    private fun normalize(v: JsonElement, index: Int): Doc? {
        val o = v as? JsonObject ?: return null
        val title = o.str("title").trim()
        if (title.isEmpty()) return null
        val id = o.str("id").trim().ifEmpty { "${newId("doc")}_$index" }
        return Doc(
            id = id,
            code = o.str("code"),
            title = title,
            type = o.str("type"),
            field = o.str("field"),
            issuer = o.str("issuer"),
            signer = o.str("signer"),
            position = o.str("position"),
            date = o.str("date"),
            note = o.str("note"),
            starred = (o["starred"] as? JsonPrimitive)?.booleanOrNull ?: false,
            frequent = (o["frequent"] as? JsonPrimitive)?.booleanOrNull ?: false,
            hasFile = false,
            updatedAt = o.str("updatedAt").ifEmpty { nowIso() },
            deletedAt = o.str("deletedAt").ifEmpty { null },
        )
    }

    private fun strings(v: JsonElement?): List<String> =
        (v as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

    private fun dataUrlAttachment(o: JsonObject): Attachment? {
        val url = o.str("fileData")
        if (!url.startsWith("data:")) return null
        val rest = url.removePrefix("data:")
        val comma = rest.indexOf(',')
        if (comma < 0) return null
        val head = rest.substring(0, comma)
        val bytes = try {
            Base64.decode(rest.substring(comma + 1).trim(), Base64.DEFAULT)
        } catch (e: Exception) {
            return null
        }
        val name = o.str("fileName").ifEmpty { "tep_dinh_kem" }
        val mime = head.substringBefore(';').ifEmpty { o.str("fileType").ifEmpty { guessMime(name) } }
        return Attachment(bytes, name, mime)
    }

    private fun applyAttachment(doc: Doc, att: Attachment?): Doc {
        if (att == null) return doc.copy(hasFile = false, fileName = null, fileType = null)
        saveAttachmentBytes(doc.id, att.name, att.bytes)
        return doc.copy(hasFile = true, fileName = att.name, fileType = att.mime)
    }

    /** Đọc file sao lưu (.zip hoặc .json của bản HTML / máy tính / Android) rồi gộp vào [cur]. */
    fun import(cur: Data, uri: Uri, mode: ImportMode): ImportResult {
        val tmp = File(ctx.cacheDir, "import.tmp")
        ctx.contentResolver.openInputStream(uri)!!.use { i -> tmp.outputStream().use { i.copyTo(it) } }
        try {
            val isZip = tmp.inputStream().use { s ->
                val b = ByteArray(2)
                s.read(b) == 2 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()
            }
            val docsIn = mutableListOf<Imp>()
            val trashIn = mutableListOf<Imp>()
            var relsIn: List<Relation> = emptyList()
            var typesIn: List<String> = emptyList()
            var fieldsIn: List<String> = emptyList()

            if (isZip) {
                ZipFile(tmp).use { zf ->
                    fun entry(name: String): ByteArray? = zf.getEntry(name)?.let { e -> zf.getInputStream(e).use { it.readBytes() } }
                    val manifest = json.parseToJsonElement(String(entry("manifest.json") ?: error("Không thấy manifest.json"))).jsonObject
                    if (manifest.str("app") != "TuVanBan") error("Không đúng định dạng Tủ văn bản.")
                    val docs = json.parseToJsonElement(String(entry("documents.json") ?: error("Không thấy documents.json"))) as JsonArray
                    val trash = entry("trash.json")?.let { json.parseToJsonElement(String(it)) as? JsonArray } ?: JsonArray(emptyList())
                    val cats = entry("categories.json")?.let { json.parseToJsonElement(String(it)).jsonObject }
                    val rels = entry("relations.json")?.let { json.parseToJsonElement(String(it)) as? JsonArray } ?: JsonArray(emptyList())
                    val files = (manifest["files"] as? JsonArray) ?: JsonArray(emptyList())
                    fun load(doc: Doc): Attachment? {
                        val m = files.firstOrNull { (it as? JsonObject)?.str("docId") == doc.id } as? JsonObject ?: return null
                        val bytes = entry(m.str("path")) ?: return null
                        // Kiểm tra toàn vẹn: manifest ghi sha256 lúc xuất; file nào
                        // không khớp (sao lưu hỏng) thì bỏ file đó, giữ lại văn bản.
                        val expected = m.str("sha256")
                        if (expected.isNotEmpty() && sha256(bytes) != expected.lowercase()) return null
                        val name = m.str("fileName").ifEmpty { "tep_dinh_kem" }
                        return Attachment(bytes, name, m.str("fileType").ifEmpty { guessMime(name) })
                    }
                    docs.forEachIndexed { i, v -> normalize(v, i)?.let { docsIn.add(Imp(it, load(it))) } }
                    trash.forEachIndexed { i, v -> normalize(v, i)?.let { trashIn.add(Imp(it, load(it))) } }
                    relsIn = rels.mapNotNull { runCatching { json.decodeFromJsonElement(Relation.serializer(), it) }.getOrNull() }
                    typesIn = strings(cats?.get("types"))
                    fieldsIn = strings(cats?.get("fields"))
                }
            } else {
                val parsed = json.parseToJsonElement(tmp.readText())
                val list = (if (parsed is JsonArray) parsed else (parsed as? JsonObject)?.get("documents") as? JsonArray)
                    ?: error("Không tìm thấy danh sách văn bản hợp lệ.")
                list.forEachIndexed { i, v -> normalize(v, i)?.let { docsIn.add(Imp(it, dataUrlAttachment(v as JsonObject))) } }
                if (docsIn.isEmpty()) error("File sao lưu không có văn bản hợp lệ.")
                val obj = parsed as? JsonObject
                (obj?.get("trash") as? JsonArray)?.forEachIndexed { i, v -> normalize(v, i)?.let { trashIn.add(Imp(it, dataUrlAttachment(v as JsonObject))) } }
                relsIn = (obj?.get("relations") as? JsonArray)
                    ?.mapNotNull { runCatching { json.decodeFromJsonElement(Relation.serializer(), it) }.getOrNull() }
                    ?.filter { it.from.isNotEmpty() && it.to.isNotEmpty() } ?: emptyList()
                typesIn = strings(obj?.get("types"))
                fieldsIn = strings(obj?.get("fields"))
            }

            // ---- áp dụng ----
            var docs = cur.docs
            var trash = cur.trash
            var rels = cur.relations
            if (mode == ImportMode.Overwrite) {
                clearAttachments()
                docs = emptyList(); trash = emptyList(); rels = emptyList()
            }
            val keys = docs.map { it.code.trim().lowercase() }.filter { it.isNotEmpty() }.toMutableSet()
            val ids = docs.map { it.id }.toMutableSet()
            val added = mutableListOf<Doc>()
            var skipped = 0
            for (imp in docsIn) {
                val k = imp.doc.code.trim().lowercase()
                if (mode == ImportMode.Merge && ((k.isNotEmpty() && k in keys) || imp.doc.id in ids)) {
                    skipped++
                    continue
                }
                keys.add(k)
                ids.add(imp.doc.id)
                added.add(applyAttachment(imp.doc, imp.att))
            }
            docs = added + docs
            var nTrash = 0
            if (mode == ImportMode.Overwrite) {
                trash = trashIn.map { applyAttachment(it.doc, it.att) }
                nTrash = trash.size
            } else if (trashIn.isNotEmpty()) {
                val trashIds = trash.map { it.id }.toMutableSet()
                val addedTrash = mutableListOf<Doc>()
                for (imp in trashIn) {
                    if (imp.doc.id in ids || imp.doc.id in trashIds) continue
                    trashIds.add(imp.doc.id)
                    addedTrash.add(applyAttachment(imp.doc, imp.att))
                }
                trash = addedTrash + trash
                nTrash = addedTrash.size
            }
            val valid = docs.map { it.id }.toSet()
            val have = rels.map { it.id }.toMutableSet()
            val newRels = rels.toMutableList()
            for (r in relsIn) {
                if (r.from in valid && r.to in valid && r.id !in have) {
                    have.add(r.id)
                    newRels.add(r)
                }
            }
            val types = (cur.types + typesIn).distinct()
            val fields = (cur.fields + fieldsIn).distinct()
            val result = Data(docs, trash, types, fields, newRels).syncCategories()
            return ImportResult(result, added.size, skipped, nTrash)
        } finally {
            tmp.delete()
        }
    }
}
