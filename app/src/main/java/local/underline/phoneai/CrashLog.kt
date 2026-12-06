package local.underline.phoneai

import android.content.Context
import java.io.File
import java.time.Instant

/**
 * 3.6: if the app ever closes on an error nobody caught,
 * the kind of error and where it happened in our code are kept in the app's private files, and the next start offers
 * "지난번 꺼진 까닭". Only the error's class name and code places are kept — never its message (it could hold what the
 * person said), never the key or the conversation. Nothing is sent anywhere.
 * Thread.setDefaultUncaughtExceptionHandler: "Set the default handler invoked when a thread abruptly terminates due to an
 * uncaught exception" (Java SE Thread reference); the previous handler is still called so Android closes the app as before.
 */
object CrashLog {
    private const val FILE = "last_crash.txt"
    @Volatile private var installed = false

    fun install(c: Context) {
        if (installed) return
        installed = true
        val app = c.applicationContext
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { File(app.filesDir, FILE).writeText(describe(e, t.name, Instant.now().toString())) } catch (x: Throwable) {}
            before?.uncaughtException(t, e)
        }
    }

    /** Pure, JVM-tested: class names and our code places only, no messages. */
    fun describe(e: Throwable, thread: String, at: String): String {
        val lines = mutableListOf("때: $at", "실: $thread")
        var x: Throwable? = e; var depth = 0
        while (x != null && depth < 4) {
            lines += (if (depth == 0) "오류: " else "원인: ") + x.javaClass.name
            x.stackTrace.filter { it.className.startsWith("local.underline.phoneai") }.take(6).forEach { lines += "  ${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
            if (x.stackTrace.none { it.className.startsWith("local.underline.phoneai") }) x.stackTrace.take(3).forEach { lines += "  ${it.className}.${it.methodName}" }
            x = x.cause; depth++
        }
        return lines.joinToString("\n")
    }

    fun read(c: Context): String? = try { File(c.filesDir, FILE).takeIf { it.isFile }?.readText() } catch (e: Throwable) { null }
    fun clear(c: Context) { try { File(c.filesDir, FILE).delete() } catch (e: Throwable) {} }
}
