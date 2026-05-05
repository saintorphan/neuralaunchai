package com.saintorphan.switchboard

enum class HostOS { LINUX, MACOS, WINDOWS }
enum class ServiceKind { TRIPLET, ONE_SHOT }

data class Service(
    val id: String,
    val displayName: String,
    val host: String,
    val sshUser: String,
    val sshPort: Int,
    val os: HostOS,
    val kind: ServiceKind,
    val startCmd: String,
    val stopCmd: String,
    val statusUrl: String,
    val internalPort: Int,
    val exposurePort: Int,
    val logTailCommand: String
) {
    fun tailscaleServeSetupCmd(): String =
        "tailscale serve --bg --https=$exposurePort http://localhost:$internalPort"

    fun tailscaleServeTeardownCmd(): String =
        "tailscale serve --https=$exposurePort off"

    fun resolvedStatusUrl(): String = statusUrl.replace("{host}", host)
}
