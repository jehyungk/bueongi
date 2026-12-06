package local.underline.phoneai

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/**
 * 3.8 add-on: the 총괄 inside the app works with
 * the phone's shared storage like a file manager, through client tools, once the person turns on "모든 파일" (All files
 * access, MANAGE_EXTERNAL_STORAGE; the settings page ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION shows "Allow access to
 * manage all files", developer.android.com/training/data-storage/manage-all-files). Rules:
 *  - one root: the phone's shared storage ([root]); every path is resolved inside it and checked after resolving links
 *    ([resolve]); "..", absolute paths elsewhere and links that lead out are refused.
 *  - other apps' private storage and system partitions are not readable without root, and the app never tries root or
 *    any trick ([LIMITS], said in the app).
 *  - copy, move, rename, delete and new folder ask the person once each with the exact paths ([Ops.confirm]); delete never
 *    follows a link and removes only files and empty folders.
 *  - reading text is capped ([MAX_READ_BYTES], [MAX_TEXT]); a picture goes to the model only through look_at_image, which
 *    the model is told to use only when the person asks about that picture.
 *  - nothing of a file's name or content is logged; names and contents reach the model only as tool results.
 * Pure (java.io / java.nio) except what [Ops] does on the phone; JVM-tested with a temporary folder as root.
 */
class FileTools(val root: File, private val ops: Ops) {
    interface Ops {
        /** All files access is on (Environment.isExternalStorageManager on the phone). */
        fun allowed(): Boolean
        fun confirm(question: String): Boolean
        fun open(f: File): String?        // null = opened, else why not
        fun share(f: File): String?
        /** A picture as a tool_result image block (scaled on the phone), or null. */
        fun image(f: File): JSONObject?
    }

    companion object {
        const val MAX_LIST = 200
        const val MAX_FOUND = 50
        const val MAX_WALK = 20_000
        const val MAX_DEPTH = 8
        const val MAX_READ_BYTES = 2L * 1024 * 1024
        const val MAX_TEXT = 20_000
        const val LIMITS = "다른 앱만의 저장 공간(/data/data/…)과 시스템 영역은 루팅 없이는 열 수 없어요. 이 앱은 루팅이나 우회를 하지 않아요."

        private val TYPES = mapOf(
            "image" to setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "dng"),
            "video" to setOf("mp4", "mkv", "mov", "webm", "3gp", "avi"),
            "audio" to setOf("mp3", "m4a", "aac", "wav", "flac", "ogg", "opus", "amr"),
            "document" to setOf("pdf", "txt", "md", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "hwp", "hwpx", "csv", "json", "html", "ics"),
        )

        fun kind(f: File): String = if (f.isDirectory) "folder" else TYPES.entries.firstOrNull { f.extension.lowercase() in it.value }?.key ?: "other"

        val NAMES = setOf("list_dir", "search_files", "file_info", "read_text", "look_at_image", "open_with", "share_file",
            "copy_file", "move_file", "rename_file", "delete_files", "make_folder")

        private fun tool(name: String, desc: String, props: JSONObject, required: List<String>) = JSONObject().put("name", name)
            .put("description", desc).put("strict", true)
            .put("input_schema", JSONObject().put("type", "object").put("properties", props).put("required", JSONArray(required)).put("additionalProperties", false))
        private fun str(d: String) = JSONObject().put("type", "string").put("description", d)

        fun tools(): JSONArray = JSONArray()
            .put(tool("list_dir", "List one folder of the phone's shared storage. Path relative to the storage root, \"\" for the root.", JSONObject().put("path", str("folder path")), listOf("path")))
            .put(tool("search_files", "Find files by part of the name, type and age (up to 50).", JSONObject().put("query", str("part of the file name, \"\" for any"))
                .put("type", JSONObject().put("type", "string").put("enum", JSONArray(listOf("any", "image", "video", "audio", "document", "folder"))))
                .put("days", JSONObject().put("type", "integer").put("description", "changed within this many days, 0 for any")), listOf("query", "type", "days")))
            .put(tool("file_info", "Size, type and time of one file or folder.", JSONObject().put("path", str("path")), listOf("path")))
            .put(tool("read_text", "Read a text file the user asked about (first 20,000 characters, files up to 2 MB).", JSONObject().put("path", str("path")), listOf("path")))
            .put(tool("look_at_image", "Look at one picture, ONLY when the user asks about that picture.", JSONObject().put("path", str("path")), listOf("path")))
            .put(tool("open_with", "Open a file in the app the phone uses for it.", JSONObject().put("path", str("path")), listOf("path")))
            .put(tool("share_file", "Open the phone's share sheet for a file; the user picks where it goes.", JSONObject().put("path", str("path")), listOf("path")))
            .put(tool("copy_file", "Copy one file. Asks the user first.", JSONObject().put("from", str("path")).put("to", str("new path")), listOf("from", "to")))
            .put(tool("move_file", "Move one file or folder. Asks the user first.", JSONObject().put("from", str("path")).put("to", str("new path")), listOf("from", "to")))
            .put(tool("rename_file", "Rename one file or folder in place. Asks the user first.", JSONObject().put("path", str("path")).put("name", str("new name, no slashes")), listOf("path", "name")))
            .put(tool("delete_files", "Delete files or empty folders. Shows the user the exact paths and asks first.",
                JSONObject().put("paths", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string"))), listOf("paths")))
            .put(tool("make_folder", "Make a new folder. Asks the user first.", JSONObject().put("path", str("new folder path")), listOf("path")))

        const val PROMPT = "\n\n<phone_files>With the user's 모든 파일 access on, you can work with the phone's shared storage like a file manager: " +
            "list_dir, search_files, file_info, read_text, look_at_image (only when the user asks about that picture), open_with, share_file, " +
            "copy_file, move_file, rename_file, delete_files, make_folder (these ask the user to tap yes). Do not read or look at files the " +
            "user did not ask about. Other apps' private storage and system areas cannot be opened without root, and you never try root " +
            "or tricks; say so plainly.</phone_files>"
    }

    private val rootReal: java.nio.file.Path by lazy { root.toPath().toRealPath() }

    /** [p] inside the root, links resolved, or null when it leads out (or is absolute elsewhere). */
    fun resolve(p: String): File? {
        val t = p.trim().replace('\\', '/')
        if (t.contains('\u0000')) return null
        val rel = when {
            t.startsWith(root.path + "/") -> t.removePrefix(root.path + "/")
            t == root.path -> ""
            t.startsWith("/") -> return null
            else -> t
        }
        val f = try { File(root, rel).toPath().normalize() } catch (e: Exception) { return null }
        if (!f.startsWith(root.toPath().normalize())) return null
        // resolve links of the part that exists, then check again (a link inside the root may point outside)
        var probe = f; val rest = ArrayDeque<String>()
        while (!Files.exists(probe, LinkOption.NOFOLLOW_LINKS) && probe.parent != null) { rest.addFirst(probe.fileName.toString()); probe = probe.parent }
        val real = try { probe.toRealPath() } catch (e: Exception) { return null }
        if (!real.startsWith(rootReal)) return null
        return rest.fold(real) { acc, s -> acc.resolve(s) }.toFile()
    }

    private fun rel(f: File): String = rootReal.relativize(f.toPath().toAbsolutePath().normalize()).toString()

    private fun info(f: File) = JSONObject().put("path", rel(f)).put("kind", kind(f)).put("bytes", if (f.isFile) f.length() else 0).put("modified", f.lastModified())

    /** The tool_result for one file tool call. */
    fun result(use: JSONObject): JSONObject {
        val o = JSONObject().put("type", "tool_result").put("tool_use_id", use.optString("id"))
        fun err(s: String) = o.put("content", s).put("is_error", true)
        if (!ops.allowed()) return err("모든 파일 권한이 꺼져 있어요. 사용자가 설정 > 다른 일 > 권한 한눈에 > 모든 파일을 켜야 해요.")
        val i = use.optJSONObject("input") ?: JSONObject()
        val outside = "저장 공간 밖이라 열 수 없어요. $LIMITS"
        fun path(k: String = "path"): File? = resolve(i.optString(k))
        /** Outside the storage → null with the limits said; inside → the file (which may not exist). */
        var why: String? = null
        fun inside(k: String = "path"): File? = resolve(i.optString(k)).also { if (it == null) why = outside }
        return when (use.optString("name")) {
            "list_dir" -> {
                val d = path() ?: return err(outside)
                if (!d.isDirectory) return err("폴더가 아니에요")
                val kids = (d.listFiles() ?: emptyArray()).sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                val arr = JSONArray(); kids.take(MAX_LIST).forEach { arr.put(info(it)) }
                o.put("content", JSONObject().put("folder", rel(d)).put("items", arr).put("more", (kids.size - MAX_LIST).coerceAtLeast(0)).toString())
            }
            "search_files" -> {
                val q = i.optString("query").lowercase(); val type = i.optString("type", "any"); val days = i.optInt("days", 0)
                val since = if (days > 0) System.currentTimeMillis() - days * 86_400_000L else 0L
                val found = JSONArray(); var seen = 0
                val queue = ArrayDeque(listOf(rootReal.toFile() to 0))
                while (queue.isNotEmpty() && found.length() < MAX_FOUND && seen < MAX_WALK) {
                    val (dir, depth) = queue.removeFirst()
                    for (f in dir.listFiles() ?: emptyArray()) {
                        seen++
                        val link = Files.isSymbolicLink(f.toPath())
                        if (f.isDirectory && !link && depth < MAX_DEPTH && !f.name.startsWith(".")) queue.addLast(f to depth + 1)
                        if ((q.isEmpty() || f.name.lowercase().contains(q)) && (type == "any" || kind(f) == type) && f.lastModified() >= since) found.put(info(f))
                        if (found.length() >= MAX_FOUND) break
                    }
                }
                o.put("content", JSONObject().put("found", found).put("looked_at", seen).toString())
            }
            "file_info" -> inside()?.takeIf { it.exists() }?.let { o.put("content", info(it).toString()) } ?: err(why ?: "그런 파일이 없어요")
            "read_text" -> {
                val f = inside()?.takeIf { it.isFile } ?: return err(why ?: "그런 파일이 없어요")
                if (f.length() > MAX_READ_BYTES) return err("파일이 너무 커요(2MB까지 읽어요)")
                val bytes = f.readBytes()
                if (bytes.take(4096).any { it == 0.toByte() }) return err("글 파일이 아니에요")
                val text = String(bytes, Charsets.UTF_8)
                o.put("content", if (text.length > MAX_TEXT) text.take(MAX_TEXT) + "\n…(잘림)" else text)
            }
            "look_at_image" -> {
                val f = inside()?.takeIf { it.isFile && kind(it) == "image" } ?: return err(why ?: "사진 파일이 없어요")
                val img = ops.image(f) ?: return err("사진을 열지 못했어요")
                o.put("content", JSONArray().put(img))
            }
            "open_with" -> { val f = inside()?.takeIf { it.exists() } ?: return err(why ?: "그런 파일이 없어요"); ops.open(f)?.let { err(it) } ?: o.put("content", "열었어요: ${rel(f)}") }
            "share_file" -> { val f = inside()?.takeIf { it.isFile } ?: return err(why ?: "그런 파일이 없어요"); ops.share(f)?.let { err(it) } ?: o.put("content", "나누기 창을 열었어요: ${rel(f)}") }
            "copy_file", "move_file" -> {
                val from = inside("from")?.takeIf { it.exists() } ?: return err(why ?: "옮길 파일이 없어요")
                val to = path("to") ?: return err(outside)
                if (to.exists()) return err("그 자리에 이미 같은 이름이 있어요")
                val copy = use.optString("name") == "copy_file"
                if (copy && !from.isFile) return err("폴더는 복사하지 않아요(파일만)")
                if (Files.isSymbolicLink(from.toPath())) return err("바로 가기(링크)는 옮기지 않아요")
                if (!ops.confirm((if (copy) "복사할까요?" else "옮길까요?") + "\n${rel(from)}\n→ ${rel(to)}")) return o.put("content", "사용자가 하지 않기로 했어요.")
                to.parentFile?.mkdirs()
                val ok = if (copy) runCatching { from.copyTo(to); true }.getOrDefault(false)
                    else from.renameTo(to) || (from.isFile && runCatching { from.copyTo(to); from.delete() }.getOrDefault(false))
                if (ok) o.put("content", (if (copy) "복사했어요: " else "옮겼어요: ") + rel(to)) else err("하지 못했어요")
            }
            "rename_file" -> {
                val f = inside()?.takeIf { it.exists() } ?: return err(why ?: "그런 파일이 없어요")
                val name = i.optString("name").trim()
                if (name.isEmpty() || name.contains('/') || name.contains('\\') || name == "." || name == "..") return err("이름에 / 같은 글자는 못 써요")
                val to = File(f.parentFile, name)
                if (to.exists()) return err("같은 이름이 이미 있어요")
                if (!ops.confirm("이름을 바꿀까요?\n${rel(f)}\n→ $name")) return o.put("content", "사용자가 하지 않기로 했어요.")
                if (f.renameTo(to)) o.put("content", "이름을 바꿨어요: ${rel(to)}") else err("하지 못했어요")
            }
            "delete_files" -> {
                val raw = i.optJSONArray("paths") ?: return err("지울 파일이 없어요")
                if (raw.length() == 0 || raw.length() > 50) return err("한 번에 1개부터 50개까지 지워요")
                val files = (0 until raw.length()).map { resolve(raw.optString(it)) ?: return err(outside) }
                // never follow a link: check the path as written (the last part may itself be a link)
                for ((k, f) in files.withIndex()) {
                    val asWritten = File(root, raw.optString(k).trim().removePrefix(root.path + "/")).toPath().normalize()
                    if (Files.isSymbolicLink(asWritten)) return err("바로 가기(링크)는 지우지 않아요: ${raw.optString(k)}")
                    if (!Files.exists(f.toPath(), LinkOption.NOFOLLOW_LINKS)) return err("그런 파일이 없어요: ${raw.optString(k)}")
                    if (f.toPath() == rootReal) return err("저장 공간 전체는 지우지 않아요")
                    if (f.isDirectory && (f.list()?.isNotEmpty() == true)) return err("폴더 안을 먼저 비워 주세요: ${rel(f)}")
                }
                if (!ops.confirm("이 ${files.size}개를 지울까요? 되돌릴 수 없어요.\n" + files.joinToString("\n") { rel(it) })) return o.put("content", "사용자가 지우지 않기로 했어요.")
                val gone = files.filter { Files.deleteIfExists(it.toPath()) }
                o.put("content", "지웠어요 ${gone.size}개" + if (gone.size < files.size) ", 못 지움 ${files.size - gone.size}개" else "")
            }
            "make_folder" -> {
                val f = path() ?: return err(outside)
                if (f.exists()) return err("이미 있어요")
                if (!ops.confirm("새 폴더를 만들까요?\n${rel(f)}")) return o.put("content", "사용자가 하지 않기로 했어요.")
                if (f.mkdirs()) o.put("content", "만들었어요: ${rel(f)}") else err("하지 못했어요")
            }
            else -> err("모르는 도구예요")
        }
    }
}
