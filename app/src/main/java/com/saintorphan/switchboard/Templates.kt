package com.saintorphan.switchboard

import android.content.Context
import org.json.JSONObject

data class Template(
    val key: String,
    val displayName: String,
    val kind: ServiceKind,
    val internalPort: Int,
    val defaultExposurePort: Int,
    val statusUrlTemplate: String,
    val logTailCommand: String,
    val perOs: Map<HostOS, OsCmds>
) {
    data class OsCmds(val start: String, val stop: String)

    fun toService(id: String, host: String, sshUser: String, sshPort: Int, os: HostOS): Service {
        val cmds = perOs[os] ?: perOs[HostOS.LINUX] ?: OsCmds("", "")
        return Service(
            id = id,
            displayName = displayName,
            host = host,
            sshUser = sshUser,
            sshPort = sshPort,
            os = os,
            kind = kind,
            startCmd = cmds.start,
            stopCmd = cmds.stop,
            statusUrl = statusUrlTemplate,
            internalPort = internalPort,
            exposurePort = defaultExposurePort,
            logTailCommand = logTailCommand
        )
    }
}

object Templates {
    fun load(ctx: Context): List<Template> {
        return try {
            val text = ctx.assets.open("templates.json").bufferedReader().use { it.readText() }
            val root = JSONObject(text)
            val items = root.getJSONArray("templates")
            (0 until items.length()).map { parse(items.getJSONObject(it)) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parse(o: JSONObject): Template {
        val perOs = mutableMapOf<HostOS, Template.OsCmds>()
        val osObj = o.optJSONObject("perOs") ?: JSONObject()
        osObj.keys().forEach { osKey ->
            val osEnum = runCatching { HostOS.valueOf(osKey.uppercase()) }.getOrNull()
            if (osEnum != null) {
                val n = osObj.getJSONObject(osKey)
                perOs[osEnum] = Template.OsCmds(
                    start = n.optString("start", ""),
                    stop = n.optString("stop", "")
                )
            }
        }
        val kind = runCatching { ServiceKind.valueOf(o.optString("kind", "TRIPLET").uppercase()) }
            .getOrDefault(ServiceKind.TRIPLET)
        return Template(
            key = o.getString("key"),
            displayName = o.getString("displayName"),
            kind = kind,
            internalPort = o.optInt("internalPort", 0),
            defaultExposurePort = o.optInt("defaultExposurePort", 0),
            statusUrlTemplate = o.optString("statusUrlTemplate", ""),
            logTailCommand = o.optString("logTailCommand", ""),
            perOs = perOs
        )
    }
}
