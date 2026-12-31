package com.nxmatrix.standby.ai

import org.json.JSONArray
import org.json.JSONObject

/** Carries out an action the AI asked for and returns a short result. Main thread only. */
fun interface ToolExecutor {
    fun run(name: String, args: JSONObject): String
}

/** The actions both AI providers may call. */
object Tools {
    private fun tool(name: String, description: String, vararg params: Pair<String, String>) =
        JSONObject()
            .put("name", name)
            .put("description", description)
            .put(
                "parameters",
                JSONObject()
                    .put("type", "object")
                    .put(
                        "properties",
                        JSONObject().also { properties ->
                            for ((key, hint) in params) {
                                properties.put(
                                    key,
                                    JSONObject().put("type", "string").put("description", hint),
                                )
                            }
                        },
                    )
                    .put("required", JSONArray(params.map { it.first })),
            )

    private fun all() = listOf(
        tool("show_page", "Switch the StandBy screen page", "page" to "home, widgets, web or messages"),
        tool("open_website", "Show an https web page on the web page panel", "url" to "Address"),
        tool("media_control", "Control music playback", "action" to "play_pause, next or previous"),
        tool("change_volume", "Change media volume", "direction" to "up or down"),
        tool("set_audio_output", "Choose where voice plays", "output" to "auto, bluetooth or phone"),
        tool("get_messages", "List recent WhatsApp messages with their ids"),
        tool(
            "draft_reply",
            "Prepare a reply for the user to check. It is sent only when the user taps Send.",
            "id" to "Message id from get_messages",
            "text" to "Reply text",
        ),
    )

    fun forGemini(): JSONArray =
        JSONArray().put(JSONObject().put("functionDeclarations", JSONArray(all())))

    fun forOpenAi(): JSONArray =
        JSONArray(all().map { JSONObject().put("type", "function").put("function", it) })
}
