package dev.pystudio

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

/** Persist connection configuration only after the user chooses Save. */
class CloudProfiles(context: Context) {
    private val records = context.getSharedPreferences("cloud-profiles",Context.MODE_PRIVATE)
    private val alias = "pystudio.cloud.profiles.v1"

    fun names(provider: Provider): List<String> {
        val prefix = provider.name + "/"
        return records.all.keys.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }.sorted()
    }

    @Synchronized private fun encryptionKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias,null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return generator.generateKey()
    }

    fun save(name: String, remote: Remote, path: String) {
        require(name.trim().isNotEmpty()) { "Enter a profile name" }
        endpoint(remote.provider,remote.config)
        require(if(remote.provider == Provider.Supabase) publicKey(remote.key)
            else remote.key.matches(Regex("AIza[\\w-]+"))) { "Enter a public client key" }
        val id = remote.provider.name + "/" + name.trim()
        require(!records.contains(id)) { "Choose a new profile name" }
        val json = JSONObject().put("config",remote.config).put("key",remote.key).put("path",path)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,encryptionKey())
        cipher.updateAAD(id.toByteArray())
        val blob = cipher.iv + cipher.doFinal(json.toString().toByteArray())
        check(records.edit().putString(id,Base64.encodeToString(blob,Base64.NO_WRAP)).commit())
    }

    fun load(provider: Provider, name: String): JSONObject {
        val id = provider.name + "/" + name
        val blob = Base64.decode(requireNotNull(records.getString(id,null)),Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,encryptionKey(),GCMParameterSpec(128,blob.copyOfRange(0,12)))
        cipher.updateAAD(id.toByteArray())
        return JSONObject(String(cipher.doFinal(blob,12,blob.size-12),Charsets.UTF_8))
    }

    fun delete(provider: Provider, name: String) {
        check(records.edit().remove(provider.name + "/" + name).commit())
    }
}
