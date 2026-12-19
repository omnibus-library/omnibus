package com.omnibus.omnibus.data.home

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** The layout as the JSON the device stores. */
fun encodeHomeLayout(layout: HomeLayout): String = buildJsonObject {
    put("version", HOME_LAYOUT_VERSION)
    putJsonArray("items") {
        layout.items.forEach { item ->
            add(
                buildJsonObject {
                    put("kind", item.kind.key)
                    put("size", item.size.key)
                    putJsonObject("options") { item.options.forEach { (key, value) -> put(key, value) } }
                },
            )
        }
    }
    putJsonArray("seen") { WidgetKind.entries.filter { it in layout.seen }.forEach { add(it.key) } }
    putJsonObject("last_sizes") { layout.lastSizes.forEach { (kind, size) -> put(kind.key, size.key) } }
}.toString()

/**
 * Reads a stored layout in three steps: parse the JSON, drop the entries this app can't use, and work out which
 * [offered] kinds the layout has never met. Items are read as raw strings, so one bad entry drops itself and nothing else.
 *
 * @param offered The kinds this app offers right now, which the caller has already narrowed to the available ones.
 */
fun decodeHomeLayout(json: String, offered: Set<WidgetKind>): DecodedLayout {
    val root = parse(json) ?: return DecodedLayout.Reset
    val layout = clean(root)
    return DecodedLayout.Loaded(layout, newKinds = offered - layout.seen - layout.items.map { it.kind }.toSet())
}

private fun parse(json: String): JsonObject? {
    val root = try {
        Json.parseToJsonElement(json) as? JsonObject
    } catch (_: SerializationException) {
        null
    } ?: return null
    val version = (root["version"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull
    return root.takeIf { version in 1..HOME_LAYOUT_VERSION && it["items"] is JsonArray }
}

private fun clean(root: JsonObject): HomeLayout {
    val items = (root.getValue("items") as JsonArray).mapNotNull(::itemOf).distinctBy { it.kind }
    return HomeLayout(
        items = items,
        seen = (root["seen"] as? JsonArray).orEmpty().mapNotNull { WidgetKind.fromKey(it.text()) }.toSet(),
        lastSizes = lastSizesOf(root["last_sizes"]),
    )
}

private fun itemOf(element: JsonElement): HomeItem? {
    val entry = element as? JsonObject ?: return null
    val kind = WidgetKind.fromKey(entry["kind"].text()) ?: return null
    val size = WidgetSize.fromKey(entry["size"].text())?.takeIf { it in kind.sizes } ?: return null
    val options = (entry["options"] as? JsonObject).orEmpty().mapNotNull { (key, value) -> value.text()?.let { key to it } }
    return HomeItem(kind, size, options.toMap())
}

private fun lastSizesOf(element: JsonElement?): Map<WidgetKind, WidgetSize> =
    (element as? JsonObject).orEmpty().entries.mapNotNull { (key, value) ->
        val kind = WidgetKind.fromKey(key) ?: return@mapNotNull null
        val size = WidgetSize.fromKey(value.text())?.takeIf { it in kind.sizes } ?: return@mapNotNull null
        kind to size
    }.toMap()

private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
