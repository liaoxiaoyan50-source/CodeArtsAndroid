package dev.codearts.mobile

/**
 * Adds the user's stored CodeArts AK/SK to a child CLI process environment.
 *
 * Both `codearts serve` and `codearts attach` are independent CLI processes;
 * each process that performs CodeArts authentication must receive these variables.
 */
internal object CodeArtsAttachEnvironment {
    fun addCredentials(environment: MutableMap<String, String>, credentials: CodeArtsCredentials) {
        credentials.toEnvironment().forEach { (key, value) ->
            environment[key] = value
        }
    }
}
