package app.otolune

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** 값을 휴대폰 보안 저장소(Android Keystore)의 키로 암호화해 둔다. 키는 휴대폰 밖으로 나가지 않는다. */
class EncryptedSettings(private val stored: Settings) : Settings {
    private val key: SecretKey by lazy(::loadKey)

    override fun get(key: String): String? {
        val value = stored[key] ?: return null
        // 암호화를 넣기 전에 저장한 값
        if (!value.startsWith(PREFIX)) return value
        return try {
            decrypt(value.removePrefix(PREFIX))
        } catch (e: GeneralSecurityException) {
            unreadable(e)
        } catch (e: IllegalArgumentException) {
            unreadable(e)
        } catch (e: ProviderException) {
            unreadable(e)
        }
    }

    private fun unreadable(e: Exception): String? {
        Log.w(TAG, "저장된 값을 풀지 못해 없는 것으로 봅니다: ${e.javaClass.simpleName}")
        return null
    }

    override fun put(values: Map<String, String?>) =
        stored.put(values.mapValues { (_, value) -> value?.let { PREFIX + encrypt(it) } })

    private fun encrypt(text: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key) }
        return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()))
    }

    private fun decrypt(encoded: String): String {
        val bytes = Base64.getDecoder().decode(encoded)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
        return String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES))
    }

    private fun loadKey(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply { init(spec) }.generateKey()
    }

    private companion object {
        const val TAG = "Settings"
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "otolune_settings"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val PREFIX = "enc:"
        const val TAG_BITS = 128
        const val IV_BYTES = 12
    }
}
