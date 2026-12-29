package org.piramalswasthya.sakhi.repositories

import com.google.gson.Gson
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.Reader
import java.io.StringReader

/** An incentive list reply: `{"data":[...],"statusCode":200,"errorMessage":"Success"}`. */
data class IncentiveReply<T>(
    val statusCode: Int,
    val errorMessage: String?,
    val data: List<T>
)

/**
 * Reads an incentive list reply straight from the network, one record at a time.
 *
 * FLW-1311: each record can now carry its proof files as Base64, so a reply can be tens of MB.
 * Going through a String + JSONObject keeps several copies of it in memory; here a field that
 * [itemType] does not declare (such as `documents`) is skipped without ever being loaded.
 *
 * @throws java.io.EOFException when the reply is empty
 * @throws IllegalStateException when it has no status, or is a success without a list
 */
internal fun <T> readIncentiveReply(
    source: Reader,
    itemType: Class<T>,
    gson: Gson = Gson()
): IncentiveReply<T> {
    var statusCode: Int? = null
    var errorMessage: String? = null
    var data: List<T>? = null

    val reader = JsonReader(source)
    reader.beginObject()
    while (reader.hasNext()) {
        val name = reader.nextName()
        when {
            reader.peek() == JsonToken.NULL -> reader.nextNull()
            name == "statusCode" -> statusCode = reader.nextInt()
            name == "errorMessage" -> errorMessage = reader.nextString()
            name == "data" -> when (reader.peek()) {
                JsonToken.BEGIN_ARRAY -> data = readItems(reader, itemType, gson)
                // Some replies send the list as a JSON string.
                JsonToken.STRING -> {
                    val text = reader.nextString()
                    if (text.trimStart().startsWith("[")) {
                        data = readItems(JsonReader(StringReader(text)), itemType, gson)
                    }
                }
                else -> reader.skipValue()
            }
            else -> reader.skipValue()
        }
    }
    reader.endObject()

    checkNotNull(statusCode) { "No statusCode in the reply" }
    // A success without a readable list must fail, or it would look like "no incentives".
    check(statusCode != 200 || data != null) { "No list in the reply" }
    return IncentiveReply(statusCode, errorMessage, data.orEmpty())
}

private fun <T> readItems(reader: JsonReader, itemType: Class<T>, gson: Gson): List<T> {
    val items = mutableListOf<T>()
    reader.beginArray()
    while (reader.hasNext()) {
        gson.fromJson<T>(reader, itemType)?.let { items.add(it) }
    }
    reader.endArray()
    return items
}
