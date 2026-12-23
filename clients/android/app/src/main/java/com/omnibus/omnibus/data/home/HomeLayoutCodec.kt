package com.omnibus.omnibus.data.home

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.math.abs
import kotlin.math.floor

/** The layout as the JSON the device stores. */
fun encodeHomeLayout(layout: HomeLayout): String = buildJsonObject {
    put("version", HOME_LAYOUT_VERSION)
    putJsonArray("items") {
        layout.placements.forEach { (item, column, row) ->
            add(
                buildJsonObject {
                    put("kind", item.kind.key)
                    put("size", item.size.key)
                    putJsonObject("options") { item.options.forEach { (key, value) -> put(key, value) } }
                    put("column", column)
                    put("row", row)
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
 * A version 1 layout, an ordered list with no cells, is placed once in its order and flagged as upgraded.
 *
 * @param offered The kinds this app offers right now, which the caller has already narrowed to the available ones.
 */
fun decodeHomeLayout(json: String, offered: Set<WidgetKind>): DecodedLayout {
    val (root, version) = parse(json) ?: return DecodedLayout.Reset
    val layout = clean(root, version)
    val newKinds = offered - layout.seen - layout.items.map { it.kind }.toSet()
    return DecodedLayout.Loaded(layout, newKinds, upgraded = version < HOME_LAYOUT_VERSION)
}

private fun parse(json: String): Pair<JsonObject, Int>? {
    val root = try {
        Json.parseToJsonElement(json) as? JsonObject
    } catch (_: SerializationException) {
        null
    } ?: return null
    val version = root["version"].whole() ?: return null
    return if (version in 1..HOME_LAYOUT_VERSION && root["items"] is JsonArray) root to version else null
}

private fun clean(root: JsonObject, version: Int): HomeLayout {
    val entries = root.getValue("items") as JsonArray
    val placements = if (version < 2) {
        pack(entries.mapNotNull(::itemOf).distinctBy { it.kind })
    } else {
        entries.mapNotNull(::placementOf).distinctBy { it.item.kind }
    }
    return HomeLayout(
        placements = placements,
        seen = (root["seen"] as? JsonArray).orEmpty().mapNotNull { WidgetKind.fromKey(it.text()) }.toSet(),
        lastSizes = lastSizesOf(root["last_sizes"]),
    )
}

private fun placementOf(element: JsonElement): Placement? {
    val item = itemOf(element) ?: return null
    val entry = element as JsonObject
    val column = entry["column"].whole()?.takeIf { it in 0 until HOME_COLUMNS } ?: return null
    val row = entry["row"].whole()?.takeIf { it in 0..HOME_MAX_ROW } ?: return null
    return Placement(item, column, row)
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

/** The number when it is a JSON number holding a whole value, which `1.0` is and a string, a boolean or `1.5` is not. */
private fun JsonElement?.whole(): Int? {
    val number = (this as? JsonPrimitive)?.takeUnless { it.isString || it.booleanOrNull != null } ?: return null
    return number.doubleOrNull?.takeIf { it == floor(it) && abs(it) <= Int.MAX_VALUE }?.toInt()
}
