package com.timeleaf.data.network

import com.google.gson.TypeAdapter
import com.google.gson.annotations.JsonAdapter
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonWriter

@JsonAdapter(ExplicitJsonNullAdapter::class)
internal object ExplicitJsonNull

internal class ExplicitJsonNullAdapter : TypeAdapter<ExplicitJsonNull>() {
    override fun write(out: JsonWriter, value: ExplicitJsonNull?) {
        // Unlike nullValue(), jsonValue keeps this field when Gson omits ordinary nulls.
        out.jsonValue("null")
    }

    override fun read(input: JsonReader): ExplicitJsonNull =
        throw UnsupportedOperationException("ExplicitJsonNull is only used in requests")
}
