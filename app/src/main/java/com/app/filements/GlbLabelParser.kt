package com.app.filements

import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Reads the JSON chunk of a GLB file and returns every node that has extras.prop.
 */
object GlbLabelParser {

    data class LabelDef(val nodeName: String, val text: String)

    private const val MAGIC_GLTF = 0x46546C67 // "glTF"
    private const val CHUNK_JSON = 0x4E4F534A // "JSON"

    fun parse(glb: ByteArray): List<LabelDef> {
        if (glb.size < 20) return emptyList()

        val header = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN)
        if (header.getInt(0) != MAGIC_GLTF) return emptyList()

        val jsonLength = header.getInt(12)
        val jsonType = header.getInt(16)
        if (jsonType != CHUNK_JSON || jsonLength <= 0 || 20 + jsonLength > glb.size) {
            return emptyList()
        }

        val json = JSONObject(String(glb, 20, jsonLength, Charsets.UTF_8))
        val nodes = json.optJSONArray("nodes") ?: return emptyList()

        val result = mutableListOf<LabelDef>()
        for (i in 0 until nodes.length()) {
            val node = nodes.optJSONObject(i) ?: continue
            val name = node.optString("name", "")
            val prop = node.optJSONObject("extras")?.optString("prop", "").orEmpty()
            if (name.isNotEmpty() && prop.isNotEmpty()) {
                result += LabelDef(name, prop)
            }
        }
        return result
    }
}