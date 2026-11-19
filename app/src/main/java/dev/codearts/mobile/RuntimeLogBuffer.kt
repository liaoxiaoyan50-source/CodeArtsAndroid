package dev.codearts.mobile

/**
 * Small in-memory tail buffer for the initialization console.
 * The complete unbounded diagnostic log remains in the app-private log file.
 */
internal class RuntimeLogBuffer(private val maxLines: Int = 240) {
    private val lines = ArrayDeque<String>()

    init {
        require(maxLines > 0) { "maxLines must be positive" }
    }

    @Synchronized
    fun append(line: String) {
        line.lineSequence().forEach { value ->
            lines.addLast(value)
            while (lines.size > maxLines) lines.removeFirst()
        }
    }

    @Synchronized
    fun replace(text: String) {
        lines.clear()
        append(text)
    }

    @Synchronized
    fun snapshot(): String = lines.joinToString("\n")
}
