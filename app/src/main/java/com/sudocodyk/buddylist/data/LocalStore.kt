package com.sudocodyk.buddylist.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.sudocodyk.buddylist.domain.AwayMessage
import com.sudocodyk.buddylist.domain.FontFace
import com.sudocodyk.buddylist.domain.LocalData
import com.sudocodyk.buddylist.domain.Profile
import com.sudocodyk.buddylist.domain.SendMethod
import com.sudocodyk.buddylist.domain.Settings
import com.sudocodyk.buddylist.domain.TextStyleSpec
import com.sudocodyk.buddylist.domain.ThemeId
import org.json.JSONArray
import org.json.JSONObject

data class Credentials(
    val serverUrl: String = "",
    val password: String = "",
    val savePassword: Boolean = true,
    val autoLogin: Boolean = false,
    val trustSelfSigned: Boolean = false,
)

/** Server URL + password live in EncryptedSharedPreferences (AES-256, keys in the Android Keystore). */
class SecureStore(context: Context) {
    private val prefs: SharedPreferences? = try {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, "buddylist_secure", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (e: Exception) {
        null // Keystore unavailable: we simply won't persist the password.
    }

    val available: Boolean get() = prefs != null

    fun load(): Credentials {
        val p = prefs ?: return Credentials()
        return Credentials(
            serverUrl = p.getString("url", "") ?: "",
            password = p.getString("password", "") ?: "",
            savePassword = p.getBoolean("savePassword", true),
            autoLogin = p.getBoolean("autoLogin", false),
            trustSelfSigned = p.getBoolean("trustSelfSigned", false),
        )
    }

    fun save(c: Credentials) {
        prefs?.edit()
            ?.putString("url", c.serverUrl)
            ?.putString("password", if (c.savePassword) c.password else "")
            ?.putBoolean("savePassword", c.savePassword)
            ?.putBoolean("autoLogin", c.autoLogin && c.savePassword)
            ?.putBoolean("trustSelfSigned", c.trustSelfSigned)
            ?.apply()
    }
}

/** Buddy groups, aliases, away messages and settings: local to this phone, never sent anywhere. */
class LocalStore(context: Context) {
    private val p = context.getSharedPreferences("buddylist_local", Context.MODE_PRIVATE)

    fun load(): LocalData = try {
        val j = JSONObject(p.getString("data", "{}") ?: "{}")
        fromJson(j)
    } catch (e: Exception) {
        LocalData()
    }

    fun save(d: LocalData) {
        p.edit().putString("data", toJson(d).toString()).apply()
    }

    companion object {
        private inline fun <reified T : Enum<T>> enumOr(name: String?, def: T): T =
            enumValues<T>().firstOrNull { it.name == name } ?: def

        fun toJson(d: LocalData): JSONObject = JSONObject().apply {
            val s = d.settings
            put("settings", JSONObject()
                .put("sounds", s.sounds).put("buddyAlerts", s.buddyAlerts).put("notifications", s.notifications)
                .put("onlineMinutes", s.onlineMinutes).put("awayHours", s.awayHours).put("theme", s.theme.name)
                .put("timestamps", s.timestamps).put("sendMethod", s.sendMethod.name))
            put("profile", JSONObject().put("screenName", d.profile.screenName).put("profileText", d.profile.profileText))
            put("groups", JSONArray(d.groups))
            put("assignments", JSONObject(d.assignments as Map<*, *>))
            put("aliases", JSONObject(d.aliases as Map<*, *>))
            put("collapsed", JSONArray(d.collapsed.toList()))
            put("away", JSONArray().apply { d.awayMessages.forEach { put(JSONObject().put("label", it.label).put("text", it.text)) } })
            d.activeAway?.let { put("activeAway", JSONObject().put("label", it.label).put("text", it.text)) }
            val t = d.textStyle
            put("textStyle", JSONObject().put("face", t.face.name).put("size", t.sizeStep).put("b", t.bold)
                .put("i", t.italic).put("u", t.underline).put("color", t.color).put("bg", t.background))
        }

        private fun JSONObject.strMap(key: String): Map<String, String> {
            val o = optJSONObject(key) ?: return emptyMap()
            return o.keys().asSequence().associateWith { o.optString(it) }.filterValues { it.isNotBlank() }
        }

        private fun JSONArray?.strings(): List<String> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }

        fun fromJson(j: JSONObject): LocalData {
            val def = LocalData()
            val s = j.optJSONObject("settings")
            val settings = if (s == null) def.settings else Settings(
                sounds = s.optBoolean("sounds", true),
                buddyAlerts = s.optBoolean("buddyAlerts", true),
                notifications = s.optBoolean("notifications", true),
                onlineMinutes = s.optInt("onlineMinutes", 30).coerceIn(5, 240),
                awayHours = s.optInt("awayHours", 6).coerceIn(1, 72),
                theme = enumOr(s.optString("theme"), ThemeId.CLASSIC),
                timestamps = s.optBoolean("timestamps", true),
                sendMethod = enumOr(s.optString("sendMethod"), SendMethod.AUTO),
            )
            val pr = j.optJSONObject("profile")
            val away = j.optJSONArray("away")?.let { a ->
                (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { AwayMessage(it.optString("label"), it.optString("text")) } }
            } ?: def.awayMessages
            val t = j.optJSONObject("textStyle")
            return LocalData(
                settings = settings,
                profile = Profile(pr?.optString("screenName").orEmpty(), pr?.optString("profileText").orEmpty()),
                groups = j.optJSONArray("groups").strings().ifEmpty { def.groups },
                assignments = j.strMap("assignments"),
                aliases = j.strMap("aliases"),
                collapsed = j.optJSONArray("collapsed").strings().toSet(),
                awayMessages = away,
                activeAway = j.optJSONObject("activeAway")?.let { AwayMessage(it.optString("label"), it.optString("text")) },
                textStyle = if (t == null) def.textStyle else TextStyleSpec(
                    face = enumOr(t.optString("face"), FontFace.ARIAL),
                    sizeStep = t.optInt("size", 2).coerceIn(0, 4),
                    bold = t.optBoolean("b"), italic = t.optBoolean("i"), underline = t.optBoolean("u"),
                    color = t.optLong("color", 0xFF000000), background = t.optLong("bg", 0xFFFFFFFF),
                ),
            )
        }
    }
}
