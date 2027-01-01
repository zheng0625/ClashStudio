package studio.clash.android

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// Store only the authenticated envelope in the existing settings document.
internal object SharingSecret {
    private const val alias="studio.lan.v1"
    private const val prefix="keystore:v1:"
    private fun key(create:Boolean):SecretKey{
        val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (store.getKey(alias,null) as? SecretKey)?.let{return it}
        check(create){"共享凭据已失效，请重新设置"}
        return KeyGenerator.getInstance("AES","AndroidKeyStore").run{
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    fun seal(settings:JSONObject):JSONObject{
        val plain=settings.optString("lan_password")
        if(plain.isEmpty())return settings
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key(true))
        val encoded=Base64.encodeToString(cipher.iv+cipher.doFinal(plain.toByteArray()),Base64.NO_WRAP)
        return JSONObject(settings.toString()).put("lan_password",prefix+encoded)
    }
    fun open(settings:JSONObject):JSONObject{
        val stored=settings.optString("lan_password")
        if(!stored.startsWith(prefix))return settings
        val bytes=Base64.decode(stored.removePrefix(prefix),Base64.NO_WRAP)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,bytes,0,12))
        return JSONObject(settings.toString()).put("lan_password",String(cipher.doFinal(bytes,12,bytes.size-12),Charsets.UTF_8))
    }
}
