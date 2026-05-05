package com.saintorphan.switchboard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class AuthMode { TAILSCALE, KEY }

data class Settings(
    val defaultUser: String,
    val defaultHost: String,
    val defaultPort: Int,
    val authMode: AuthMode,
    val privateKey: String,
    val passphrase: String
)

object Prefs {
    private const val FILE = "switchboard"
    private const val KEY_USER = "default_user"
    private const val KEY_HOST = "default_host"
    private const val KEY_PORT = "default_port"
    private const val KEY_AUTH = "auth_mode"
    private const val KEY_PRIVKEY = "private_key"
    private const val KEY_PASS = "passphrase"
    private const val KEY_SERVICES = "services"

    fun loadSettings(ctx: Context): Settings {
        val p = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val mode = runCatching { AuthMode.valueOf(p.getString(KEY_AUTH, "TAILSCALE") ?: "TAILSCALE") }
            .getOrDefault(AuthMode.TAILSCALE)
        return Settings(
            defaultUser = p.getString(KEY_USER, "") ?: "",
            defaultHost = p.getString(KEY_HOST, "") ?: "",
            defaultPort = p.getInt(KEY_PORT, 22),
            authMode = mode,
            privateKey = p.getString(KEY_PRIVKEY, "") ?: "",
            passphrase = p.getString(KEY_PASS, "") ?: ""
        )
    }

    fun saveSettings(ctx: Context, s: Settings) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().apply {
            putString(KEY_USER, s.defaultUser.trim())
            putString(KEY_HOST, s.defaultHost.trim())
            putInt(KEY_PORT, s.defaultPort)
            putString(KEY_AUTH, s.authMode.name)
            putString(KEY_PRIVKEY, s.privateKey)
            putString(KEY_PASS, s.passphrase)
            apply()
        }
    }

    fun loadServices(ctx: Context): MutableList<Service> {
        val p = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val raw = p.getString(KEY_SERVICES, null) ?: return mutableListOf()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { jsonToService(arr.getJSONObject(it)) }.toMutableList()
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    fun saveServices(ctx: Context, services: List<Service>) {
        val arr = JSONArray()
        services.forEach { arr.put(serviceToJson(it)) }
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(KEY_SERVICES, arr.toString()).apply()
    }

    fun newId(): String = UUID.randomUUID().toString()

    private fun serviceToJson(s: Service): JSONObject = JSONObject().apply {
        put("id", s.id)
        put("displayName", s.displayName)
        put("host", s.host)
        put("sshUser", s.sshUser)
        put("sshPort", s.sshPort)
        put("os", s.os.name)
        put("kind", s.kind.name)
        put("startCmd", s.startCmd)
        put("stopCmd", s.stopCmd)
        put("statusUrl", s.statusUrl)
        put("internalPort", s.internalPort)
        put("exposurePort", s.exposurePort)
        put("logTailCommand", s.logTailCommand)
    }

    private fun jsonToService(o: JSONObject): Service = Service(
        id = o.optString("id", UUID.randomUUID().toString()),
        displayName = o.optString("displayName", "Unnamed"),
        host = o.optString("host", ""),
        sshUser = o.optString("sshUser", ""),
        sshPort = o.optInt("sshPort", 22),
        os = runCatching { HostOS.valueOf(o.optString("os", "LINUX")) }.getOrDefault(HostOS.LINUX),
        kind = runCatching { ServiceKind.valueOf(o.optString("kind", "TRIPLET")) }.getOrDefault(ServiceKind.TRIPLET),
        startCmd = o.optString("startCmd", ""),
        stopCmd = o.optString("stopCmd", ""),
        statusUrl = o.optString("statusUrl", ""),
        internalPort = o.optInt("internalPort", 0),
        exposurePort = o.optInt("exposurePort", 0),
        logTailCommand = o.optString("logTailCommand", "")
    )
}
