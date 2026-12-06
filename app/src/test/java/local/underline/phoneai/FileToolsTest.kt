package local.underline.phoneai

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 3.8 phone files (access to all files on the phone, like a file manager): path safety, confirms, size caps. Pure JVM, a temp folder is the "phone". */
class FileToolsTest {
    private lateinit var top: File
    private lateinit var root: File
    private lateinit var secret: File
    private class Ops(var ok: Boolean = true, var yes: Boolean = true) : FileTools.Ops {
        val asked = mutableListOf<String>()
        override fun allowed() = ok
        override fun confirm(question: String): Boolean { asked += question; return yes }
        override fun open(f: File): String? = null
        override fun share(f: File): String? = null
        override fun image(f: File): JSONObject? = JSONObject().put("type", "image")
    }
    private lateinit var ops: Ops
    private lateinit var ft: FileTools

    @Before fun setUp() {
        top = Files.createTempDirectory("ft").toFile()
        root = File(top, "storage").apply { mkdirs() }
        secret = File(top, "private.txt").apply { writeText("남의 앱 비밀") }
        File(root, "Download").mkdirs(); File(root, "DCIM/Camera").mkdirs()
        File(root, "Download/memo.txt").writeText("장보기: 우유")
        File(root, "DCIM/Camera/cat.jpg").writeBytes(byteArrayOf(1, 2, 3))
        ops = Ops(); ft = FileTools(root, ops)
    }
    @After fun tearDown() { top.deleteRecursively() }

    private fun call(name: String, vararg kv: Pair<String, Any>): JSONObject {
        val input = JSONObject(); kv.forEach { (k, v) -> input.put(k, v) }
        return ft.result(JSONObject().put("type", "tool_use").put("id", "t").put("name", name).put("input", input))
    }
    private fun JSONObject.bad() = optBoolean("is_error")

    @Test fun pathsCannotLeaveTheStorage() {
        for (p in listOf("../private.txt", "Download/../../private.txt", "/etc/passwd", "/data/data/com.other/files", secret.path, "a\u0000b"))
            assertNull(p, ft.resolve(p))
        assertEquals(File(root, "Download/memo.txt").canonicalFile, ft.resolve("Download/memo.txt")?.canonicalFile)
        assertEquals(File(root, "Download/memo.txt").canonicalFile, ft.resolve(root.path + "/Download/memo.txt")?.canonicalFile)
        // a link inside the storage that points outside is refused
        Files.createSymbolicLink(File(root, "escape").toPath(), top.toPath())
        assertNull(ft.resolve("escape/private.txt"))
        assertTrue(call("read_text", "path" to "escape/private.txt").bad())
        val why = call("read_text", "path" to "../private.txt").getString("content"); assertTrue(why, why.contains("루팅"))
    }

    @Test fun nothingWithoutAllFilesAccess() {
        ops.ok = false
        val r = call("list_dir", "path" to "")
        assertTrue(r.bad()); assertTrue(r.getString("content").contains("모든 파일"))
    }

    @Test fun listSearchInfoRead() {
        val l = JSONObject(call("list_dir", "path" to "").getString("content")).getJSONArray("items")
        assertEquals(listOf("DCIM", "Download"), (0 until l.length()).map { l.getJSONObject(it).getString("path") })
        val s = JSONObject(call("search_files", "query" to "cat", "type" to "image", "days" to 0).getString("content")).getJSONArray("found")
        assertEquals("DCIM/Camera/cat.jpg", s.getJSONObject(0).getString("path"))
        assertEquals(0, JSONObject(call("search_files", "query" to "cat", "type" to "video", "days" to 0).getString("content")).getJSONArray("found").length())
        assertEquals("document", JSONObject(call("file_info", "path" to "Download/memo.txt").getString("content")).getString("kind"))
        assertEquals("장보기: 우유", call("read_text", "path" to "Download/memo.txt").getString("content"))
        assertFalse(call("look_at_image", "path" to "DCIM/Camera/cat.jpg").bad())
        assertTrue(call("look_at_image", "path" to "Download/memo.txt").bad())
    }

    @Test fun readingIsCapped() {
        File(root, "Download/long.txt").writeText("가".repeat(30_000))
        val t = call("read_text", "path" to "Download/long.txt").getString("content")
        assertTrue(t.length <= FileTools.MAX_TEXT + 10); assertTrue(t.endsWith("(잘림)"))
        File(root, "Download/big.txt").outputStream().use { o -> o.write(ByteArray((FileTools.MAX_READ_BYTES + 1).toInt()) { 'a'.code.toByte() }) }
        assertTrue(call("read_text", "path" to "Download/big.txt").bad())
        File(root, "Download/bin.dat").writeBytes(byteArrayOf(65, 0, 66))
        assertTrue(call("read_text", "path" to "Download/bin.dat").bad())
    }

    @Test fun changesAskFirstWithExactPaths() {
        ops.yes = false
        call("delete_files", "paths" to JSONArray().put("Download/memo.txt"))
        assertTrue(File(root, "Download/memo.txt").exists())
        assertTrue(ops.asked.last().contains("Download/memo.txt") && ops.asked.last().contains("되돌릴 수 없어요"))
        call("copy_file", "from" to "Download/memo.txt", "to" to "Download/memo2.txt"); assertFalse(File(root, "Download/memo2.txt").exists())
        call("move_file", "from" to "Download/memo.txt", "to" to "memo.txt"); assertFalse(File(root, "memo.txt").exists())
        call("rename_file", "path" to "Download/memo.txt", "name" to "newname.txt"); assertFalse(File(root, "Download/newname.txt").exists())
        call("make_folder", "path" to "newfolder"); assertFalse(File(root, "newfolder").exists())
        assertEquals(5, ops.asked.size)
        ops.yes = true
        call("copy_file", "from" to "Download/memo.txt", "to" to "Backup/memo.txt"); assertEquals("장보기: 우유", File(root, "Backup/memo.txt").readText())
        call("rename_file", "path" to "Backup/memo.txt", "name" to "old.txt"); assertTrue(File(root, "Backup/old.txt").exists())
        call("move_file", "from" to "Backup/old.txt", "to" to "Download/old.txt"); assertTrue(File(root, "Download/old.txt").exists())
        call("delete_files", "paths" to JSONArray().put("Download/old.txt")); assertFalse(File(root, "Download/old.txt").exists())
        call("make_folder", "path" to "newfolder"); assertTrue(File(root, "newfolder").isDirectory)
    }

    @Test fun deleteIsCareful() {
        // a link is never deleted (nor what it points to)
        Files.createSymbolicLink(File(root, "Download/link.txt").toPath(), File(root, "Download/memo.txt").toPath())
        assertTrue(call("delete_files", "paths" to JSONArray().put("Download/link.txt")).bad())
        assertTrue(File(root, "Download/memo.txt").exists())
        // a folder with things in it, the whole storage, outside paths, too many at once: refused before asking
        val before = ops.asked.size
        assertTrue(call("delete_files", "paths" to JSONArray().put("DCIM")).bad())
        assertTrue(call("delete_files", "paths" to JSONArray().put("")).bad())
        assertTrue(call("delete_files", "paths" to JSONArray().put("../private.txt")).bad())
        assertTrue(call("delete_files", "paths" to JSONArray((1..51).map { "f$it" })).bad())
        assertEquals(before, ops.asked.size)
        assertTrue(secret.exists())
        // bad names and taken places
        assertTrue(call("rename_file", "path" to "Download/memo.txt", "name" to "../x").bad())
        assertTrue(call("copy_file", "from" to "Download/memo.txt", "to" to "Download/memo.txt").bad())
        assertTrue(call("copy_file", "from" to "DCIM", "to" to "DCIM2").bad())
    }

    @Test fun toolsMatchNamesAndPromptSaysTheLimits() {
        val t = FileTools.tools()
        assertEquals(FileTools.NAMES, (0 until t.length()).map { t.getJSONObject(it).getString("name") }.toSet())
        assertTrue(FileTools.PROMPT.contains("only when the user asks about that picture"))
        assertTrue(FileTools.PROMPT.contains("never try root"))
        assertTrue(FileTools.LIMITS.contains("루팅"))
        assertTrue(Perms.ALL.first { it.key == "files" }.used)
    }
}
