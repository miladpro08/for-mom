package com.formom.app.mt

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class AzureCredentials(
    val translatorKey: String,
    val speechKey: String,
    val region: String
)

/** Stores Azure service credentials encrypted with an Android Keystore AES key. */
object TranslationKeyStore {
    private const val PREFS = "formom_translation_settings"
    private const val KEY_ALIAS = "formom_translation_key_v1"
    private const val IV = "key_iv"
    private const val DATA = "key_data"

    fun save(context: Context, translatorKey: String, speechKey: String, region: String) {
        val translator = translatorKey.trim()
        val speech = speechKey.trim()
        val cleanRegion = region.trim().lowercase()
        if (translator.isEmpty() && speech.isEmpty() && cleanRegion.isEmpty()) {
            clear(context)
            return
        }
        require(cleanRegion.matches(Regex("[a-z0-9-]{2,32}"))) { "Enter a valid Azure region, for example westeurope." }
        require(translator.isNotEmpty()) { "Azure Translator key is required." }
        val payload = JSONObject()
            .put("translatorKey", translator)
            .put("speechKey", speech)
            .put("region", cleanRegion)
            .toString()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(payload.toByteArray(Charsets.UTF_8))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(DATA, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .apply()
    }

    fun load(context: Context): AzureCredentials? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val iv = prefs.getString(IV, null) ?: return null
        val data = prefs.getString(DATA, null) ?: return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateKey(),
                GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP))
            )
            val clear = String(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)), Charsets.UTF_8)
            val json = JSONObject(clear)
            val credentials = AzureCredentials(
                translatorKey = json.optString("translatorKey"),
                speechKey = json.optString("speechKey"),
                region = json.optString("region")
            )
            credentials.takeIf {
                it.translatorKey.isNotBlank() && it.region.matches(Regex("[a-z0-9-]{2,32}"))
            }
        }.getOrNull()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
