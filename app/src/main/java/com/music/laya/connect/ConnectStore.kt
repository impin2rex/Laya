package com.music.laya.connect

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import com.music.laya.auth.EncryptedPrefs
import kotlin.io.encoding.Base64
import kotlinx.serialization.builtins.ListSerializer

/**
 * Who this device is to other Laya devices, and whom it trusts.
 *
 * The keys live in the encrypted store and nowhere else: a pairing key lets
 * whoever holds it drive the player, so a Keystore that can't be used turns
 * Connect off rather than keep them in the clear.
 */
internal class ConnectStore private constructor(
    private val plain: SharedPreferences,
    private val secure: SharedPreferences,
    /** Listening is on by default only on a TV: it is the speaker, and a phone is found from it. */
    private val listenByDefault: Boolean,
) : ConnectKeys {
    val deviceId: String =
        plain.getString(KEY_ID, null) ?: ConnectCrypto.randomId().also { plain.edit().putString(KEY_ID, it).apply() }

    /** Whether this device listens and is advertised. Dialling out from the picker works either way. */
    var enabled: Boolean
        get() = plain.getBoolean(KEY_ENABLED, listenByDefault)
        set(value) = plain.edit().putBoolean(KEY_ENABLED, value).apply()

    /** The listener's own choice of name; null for the system's. */
    var customName: String?
        get() = plain.getString(KEY_NAME, null)?.takeIf { it.isNotBlank() }
        set(value) = plain.edit().putString(KEY_NAME, value?.trim()?.take(60)?.takeIf { it.isNotEmpty() }).apply()

    fun paired(): List<PairedDevice> =
        secure.getString(KEY_PAIRED, null)
            ?.let { runCatching { ConnectProtocol.json.decodeFromString(ListSerializer(PairedDevice.serializer()), it) }.getOrNull() }
            .orEmpty()

    fun find(id: String): PairedDevice? = paired().firstOrNull { it.id == id }

    override fun keyOf(id: String): ByteArray? = find(id)?.let { runCatching { Base64.decode(it.key) }.getOrNull() }

    @Synchronized
    override fun remember(device: PairedDevice) = save(paired().filterNot { it.id == device.id } + device)

    @Synchronized
    fun rename(id: String, name: String) = save(paired().map { if (it.id == id) it.copy(name = name) else it })

    @Synchronized
    fun forget(id: String) = save(paired().filterNot { it.id == id })

    private fun save(list: List<PairedDevice>) {
        secure.edit()
            .putString(KEY_PAIRED, ConnectProtocol.json.encodeToString(ListSerializer(PairedDevice.serializer()), list))
            .commit()
    }

    companion object {
        private const val PLAIN = "laya_connect"
        private const val SECURE = "laya_connect_secure"
        private const val KEY_ID = "device_id"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_NAME = "name"
        private const val KEY_PAIRED = "paired"

        /** Null when the encrypted store can't be opened: Connect stays off. */
        fun open(context: Context): ConnectStore? {
            val secure = EncryptedPrefs.openSecure(context, SECURE) ?: return null
            return ConnectStore(context.getSharedPreferences(PLAIN, Context.MODE_PRIVATE), secure, isTv(context))
        }

        fun isTv(context: Context): Boolean =
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

        /** "Pixel 9 Pro", or whatever the listener named the device in system settings. */
        fun systemName(context: Context): String {
            val named = runCatching { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) }
                .getOrNull()?.trim()
            if (!named.isNullOrEmpty()) return named
            val model = Build.MODEL.orEmpty()
            val maker = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.titlecase() }
            return if (maker.isBlank() || model.startsWith(maker, ignoreCase = true)) model else "$maker $model"
        }
    }
}
