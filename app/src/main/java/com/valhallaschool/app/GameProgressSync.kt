package com.valhallaschool.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Progreso y ranking general de Valhalla School en Cloudflare D1.
 * Antes Supabase PostgREST; desde v1.4.2 endpoints propios:
 * /api/school-progress y /api/school-score con Bearer de [CloudAuth].
 */
object GameProgressSync {

    data class Progress(
        val module: Int, val lesson: Int, val xp: Int, val streak: Int,
        val hearts: Int, val gems: Int, val completed: Boolean
    )

    data class ScoreEntry(val userId: String, val username: String?, val totalXp: Int, val level: Int)

    private const val API = "https://valhallatypology.com/api"

    fun upsertProgress(module: Int, lesson: Int, xp: Int, streak: Int, hearts: Int, gems: Int,
                       completed: Boolean, callback: Callback<Progress>) {
        val session = CloudAuth.currentSession()
        if (session == null) { callback.onResult(null, IllegalStateException("Sin sesión.")); return }
        val body = JSONObject().put("module", module).put("lesson", lesson).put("xp", xp)
            .put("streak", streak).put("hearts", hearts).put("gems", gems)
            .put("completed", completed).toString()
        runRequest("POST", "/school-progress", body, session.accessToken) { result ->
            val mapped = result.map { json -> parseProgress(JSONObject(json).getJSONObject("progress")) }
            callback.onResult(mapped.getOrNull(), mapped.exceptionOrNull())
        }
    }

    fun fetchProgress(callback: Callback<List<Progress>>) {
        val session = CloudAuth.currentSession()
        if (session == null) { callback.onResult(null, IllegalStateException("Sin sesión.")); return }
        runRequest("GET", "/school-progress", null, session.accessToken) { result ->
            val mapped = result.map { json ->
                val arr = JSONObject(json).optJSONArray("progress") ?: JSONArray()
                (0 until arr.length()).map { parseProgress(arr.getJSONObject(it)) }
            }
            callback.onResult(mapped.getOrNull(), mapped.exceptionOrNull())
        }
    }

    fun submitScore(totalXp: Int, level: Int, username: String?, callback: Callback<ScoreEntry>) {
        val session = CloudAuth.currentSession()
        if (session == null) { callback.onResult(null, IllegalStateException("Sin sesión.")); return }
        val body = JSONObject().put("total_xp", totalXp).put("level", level)
            .put("username", username ?: JSONObject.NULL).toString()
        runRequest("POST", "/school-score", body, session.accessToken) { result ->
            val mapped = result.map { json -> parseScore(JSONObject(json).getJSONObject("score")) }
            callback.onResult(mapped.getOrNull(), mapped.exceptionOrNull())
        }
    }

    fun fetchLeaderboard(limit: Int = 20, callback: Callback<List<ScoreEntry>>) {
        val session = CloudAuth.currentSession()
        if (session == null) { callback.onResult(null, IllegalStateException("Sin sesión.")); return }
        val safeLimit = limit.coerceIn(1, 100)
        runRequest("GET", "/school-score?limit=$safeLimit", null, session.accessToken) { result ->
            val mapped = result.map { json ->
                val arr = JSONObject(json).optJSONArray("ranking") ?: JSONArray()
                (0 until arr.length()).map { parseScore(arr.getJSONObject(it)) }
            }
            callback.onResult(mapped.getOrNull(), mapped.exceptionOrNull())
        }
    }

    private fun parseProgress(row: JSONObject) = Progress(
        module = row.optInt("module", 0), lesson = row.optInt("lesson", 0),
        xp = row.optInt("xp", 0), streak = row.optInt("streak", 0),
        hearts = row.optInt("hearts", 3), gems = row.optInt("gems", 0),
        completed = row.optBoolean("completed", false)
    )

    private fun parseScore(row: JSONObject) = ScoreEntry(
        userId = row.optString("user_id", ""),
        username = if (row.isNull("username")) null else row.optString("username"),
        totalXp = row.optInt("total_xp", 0), level = row.optInt("level", 1)
    )

    private fun runRequest(method: String, path: String, body: String?, token: String,
                           callback: (Result<String>) -> Unit) {
        Thread {
            try {
                val conn = (URL(API + path).openConnection() as HttpURLConnection).apply {
                    requestMethod = method
                    connectTimeout = 15_000
                    readTimeout = 15_000
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("Content-Type", "application/json")
                    if (body != null) {
                        doOutput = true
                        outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    }
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                conn.disconnect()
                if (code in 200..299) callback(Result.success(response))
                else {
                    val msg = try { JSONObject(response).optString("message", "") } catch (_: Exception) { "" }
                    callback(Result.failure(IllegalStateException(
                        if (msg.isNotEmpty()) msg else "Error del servidor (HTTP $code)")))
                }
            } catch (e: IOException) {
                callback(Result.failure(IOException("Sin conexión. Revisa tu internet.", e)))
            } catch (e: Exception) {
                callback(Result.failure(e))
            }
        }.start()
    }
}
