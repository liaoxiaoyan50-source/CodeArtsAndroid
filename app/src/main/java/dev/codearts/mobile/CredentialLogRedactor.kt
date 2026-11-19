package dev.codearts.mobile

object CredentialLogRedactor {
    fun redact(line: String, secrets: Iterable<String>): String =
        secrets.filter { it.isNotEmpty() }.fold(line) { safe, secret -> safe.replace(secret, "<redacted>") }
}
