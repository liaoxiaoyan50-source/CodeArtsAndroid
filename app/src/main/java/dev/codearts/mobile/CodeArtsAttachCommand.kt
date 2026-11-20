package dev.codearts.mobile

/**
 * Builds the command executed inside Ubuntu's util-linux script(1) pseudo-terminal.
 * The server password is supplied through CODEARTS_SERVER_PASSWORD, never argv.
 */
internal object CodeArtsAttachCommand {
    const val SERVER_URL = "http://127.0.0.1:4096"
    const val WORKSPACE_PATH = "/workspace"
    const val DEFAULT_COLUMNS = 64
    const val DEFAULT_ROWS = 24

    fun build(cliPath: String): String {
        require(cliPath.isNotBlank()) { "CodeArts CLI path must not be blank" }
        return "stty rows $DEFAULT_ROWS cols $DEFAULT_COLUMNS; " +
            "exec ${shellQuote(cliPath)} attach $SERVER_URL --dir $WORKSPACE_PATH"
    }

    private fun shellQuote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"
}
