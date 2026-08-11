package com.majorpresage.stressassessment

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Minimal Gemini REST client -- HttpURLConnection + org.json only (both built into
 * Android), no new Gradle dependency, matching every other screen's "no new deps" pattern.
 * Sends only the prompt text the caller builds (see AiReportSettings.buildReportPrompt),
 * never raw video/images/landmarks.
 *
 * Endpoint/model verified against ai.google.dev's current docs as of this writing (Aug
 * 2026). If MODEL starts returning 404s, Google has likely retired it -- check
 * https://ai.google.dev/gemini-api/docs/models for the current fast/cheap model name and
 * update the constant below; nothing else about this client should need to change.
 *
 * This function performs blocking network I/O itself -- callers MUST invoke it from
 * withContext(Dispatchers.IO), it does not switch dispatchers on its own.
 */
object GeminiReportClient {
    private const val MODEL = "gemini-3.6-flash"
    private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent"

    fun generateReport(apiKey: String, prompt: String): Result<String> {
        return try {
            val connection = URL("$ENDPOINT?key=$apiKey").openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.setRequestProperty("Content-Type", "application/json")
            connection.doOutput = true
            connection.connectTimeout = 15000
            connection.readTimeout = 20000

            val body = JSONObject().put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", prompt)),
                    ),
                ),
            )
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (status !in 200..299) {
                return Result.failure(Exception("Gemini API error $status: $responseText"))
            }

            val text = JSONObject(responseText)
                .getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
            Result.success(text.trim())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
