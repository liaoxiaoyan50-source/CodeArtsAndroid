package dev.codearts.mobile

object CredentialLogRedactor {
    /**
     * Replace longer secrets first, otherwise a short credential (for example "local")
     * can partially consume a longer one ("local-pass") before it is redacted.
     */
    fun redact(line: String, secrets: Iterable<String>): String =
        secrets.asSequence()
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedByDescending { it.length }
            .fold(line) { safe, secret -> safe.replace(secret, "<redacted>") }
}
