package com.valhallaschool.app

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Cuenta de Valhalla School en Cloudflare D1 (valhallatypology.com).
 * Antes era Supabase, que se pausa en el plan gratis; desde v1.4.2
 * ningún login depende de Supabase. Endpoint: POST /api/school-auth
 * con {action: signup|login, email, password}. La contraseña se
 * guarda en servidor con hash PBKDF2, nunca en claro.
 */
object CloudAuth {

    data class Session(val accessToken: String, val userId: String, val email: String?)

    private const val API = "https://valhallatypology.com/api/school-auth"
    private const val PREFS_NAME = "valhalla_school_auth"
    private const val KEY_ACCESS_TOKEN = "access_token"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_EMAIL = "email"

    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun currentSession(): Session? {
        if (!::prefs.isInitialized) return null
        val token = prefs.getString(KEY_ACCESS_TOKEN, null) ?: return null
        val userId = prefs.getString(KEY_USER_ID, null) ?: return null
        // Sesiones viejas de Supabase (JWT con puntos) ya no sirven:
        // se descartan para pedir entrar de nuevo sin error rojo.
        if (token.contains('.')) return null
        return Session(token, userId, prefs.getString(KEY_EMAIL, null))
    }

    fun isSignedIn(): Boolean = currentSession() != null

    fun signUp(email: String, password: String, callback: Callback<Session>) =
        auth("signup", email, password, callback)

    fun signIn(email: String, password: String, callback: Callback<Session>) =
        auth("login", email, password, callback)

    fun signOut() {
        if (!::prefs.isInitialized) return
        prefs.edit().clear().apply()
    }

    private fun auth(action: String, email: String, password: String, callback: Callback<Session>) {
        val body = JSONObject().put("action", action).put("email", email).put("password", password).toString()
        Thread {
            try {
                val conn = (URL(API).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15_000
                    readTimeout = 15_000
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                    outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                conn.disconnect()
                val obj = try { JSONObject(response) } catch (_: Exception) { JSONObject() }
                if (code in 200..299 && obj.optBoolean("ok")) {
                    val token = obj.getString("access_token")
                    val user = obj.getJSONObject("user")
                    val session = Session(token, user.getString("id"), user.optString("email", email))
                    prefs.edit().putString(KEY_ACCESS_TOKEN, token)
                        .putString(KEY_USER_ID, session.userId)
                        .putString(KEY_EMAIL, session.email).apply()
                    callback.onResult(session, null)
                } else {
                    val msg = obj.optString("message", "No se pudo entrar. Inténtalo otra vez.")
                    callback.onResult(null, IllegalStateException(msg))
                }
            } catch (e: IOException) {
                callback.onResult(null, IOException("Sin conexión. Revisa tu internet e inténtalo otra vez.", e))
            } catch (e: Exception) {
                callback.onResult(null, e)
            }
        }.start()
    }
}
