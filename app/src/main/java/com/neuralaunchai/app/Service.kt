package com.neuralaunchai.app

enum class HostOS { LINUX, MACOS, WINDOWS }

data class Service(
    val id: String,
    val displayName: String,
    val host: String,
    val sshUser: String,
    val sshPort: Int,
    val os: HostOS,
    val startCmd: String,
    val stopCmd: String,
    val statusUrl: String,
    val internalPort: Int,
    val exposurePort: Int
) {
    fun tailscaleServeSetupCmd(): String =
        "tailscale serve --bg --https=$exposurePort http://localhost:$internalPort"

    fun tailscaleServeTeardownCmd(): String =
        "tailscale serve --https=$exposurePort off"

    fun resolvedStatusUrl(): String = statusUrl.replace("{host}", host)
}
