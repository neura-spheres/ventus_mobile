package com.ardia.android.account

import com.ardia.android.BuildConfig
import com.ardia.browser.SystemTrust
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource
import okio.ByteString

/**
 * Hears about changes to the synced records the moment they are saved.
 *
 * This is the Listen call of the Firestore API (google.firestore.v1): one gRPC stream that stays
 * open. An open stream costs nothing; a changed record counts as one read. Ventus for desktop does
 * the same in src/cloud/live.rs. Change both together.
 */
internal class VentusLive(private val project: String, private val host: String = "https://firestore.googleapis.com") {
    /** [status] is what the database ended the stream with, or null when the connection failed. */
    class Ended(val status: Int?) : Exception("live updates ended with status $status") {
        /** Not allowed, or today's quota is used up: asking again soon can't help. */
        val refused: Boolean get() = status == 7 || status == 8
    }

    interface Listener {
        suspend fun onRecord(name: String, record: CloudDocument)

        /** Everything saved so far has been heard. */
        suspend fun onUpToDate()

        /** Where the next stream can start from. */
        fun onProgress(resume: ByteString)
    }

    private val client: OkHttpClient by lazy {
        SystemTrust.client()
            .readTimeout(0, TimeUnit.SECONDS)
            .writeTimeout(0, TimeUnit.SECONDS)
            .pingInterval(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .apply { if (host.startsWith("http://")) protocols(listOf(Protocol.H2_PRIOR_KNOWLEDGE)) }
            .build()
    }

    /** Runs until the stream ends, which it always does by throwing [Ended]. */
    suspend fun listen(session: CloudSession, names: List<String>, resume: ByteString?, listener: Listener): Nothing = coroutineScope {
        val database = "projects/$project/databases/(default)"
        val message = request(database, names.map { "$database/documents/users/${session.uid}/sync/$it" }, resume)
        val call = client.newCall(
            Request.Builder().url("$host/google.firestore.v1.Firestore/Listen")
                .header("Authorization", "Bearer ${session.idToken}")
                .header("te", "trailers")
                .header("google-cloud-resource-prefix", database)
                .header("x-goog-request-params", "database=$database")
                .post(OpenBody(message))
                .build(),
        )
        val guard = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
        try {
            withContext(Dispatchers.IO) {
                val response = runInterruptible { call.execute() }
                response.use {
                    val status = it.header("grpc-status")
                    if (!it.isSuccessful || status != null) throw Ended(status?.toIntOrNull())
                    val source = it.body?.source() ?: throw Ended(null)
                    while (true) read(nextMessage(source), listener)
                }
            }
        } catch (error: IOException) {
            coroutineContext.ensureActive()
            throw Ended(null)
        } finally {
            guard.cancel()
        }
        throw Ended(null)
    }

    /** The request stays open for as long as the stream does. */
    private class OpenBody(private val message: Buffer) : RequestBody() {
        override fun contentType() = "application/grpc".toMediaType()

        override fun isDuplex() = true

        override fun writeTo(sink: BufferedSink) {
            sink.writeByte(0).writeInt(message.size.toInt()).write(message, message.size)
            sink.flush()
        }
    }

    internal companion object {
        /** A record holds 1 MiB at most. */
        private const val LONGEST_MESSAGE = 4 * 1024 * 1024
        private const val TARGET = 1L

        fun built(project: String): VentusLive = BuildConfig.VENTUS_STAND_IN.let { if (it.isEmpty()) VentusLive(project) else VentusLive(project, "http://$it:8380") }

        private fun nextMessage(source: BufferedSource): Buffer {
            val packed = source.readByte().toInt()
            val length = source.readInt()
            if (packed != 0 || length !in 0..LONGEST_MESSAGE) throw IOException("unreadable message")
            return Buffer().also { source.readFully(it, length.toLong()) }
        }

        fun request(database: String, paths: List<String>, resume: ByteString?): Buffer {
            val documents = Buffer()
            paths.forEach { documents.put(2, Buffer().writeUtf8(it)) }
            val target = Buffer().put(3, documents)
            if (resume != null && resume.size > 0) target.put(4, Buffer().write(resume))
            target.varint(5L shl 3).varint(TARGET)
            return Buffer().put(1, Buffer().writeUtf8(database)).put(2, target)
        }

        suspend fun read(message: Buffer, listener: Listener) {
            fields(message) { number, field ->
                when (number) {
                    2 -> {
                        var kind = 0L
                        var status = 0L
                        fields(field.bytes) { part, value ->
                            when (part) {
                                1 -> kind = value.number
                                3 -> fields(value.bytes) { at, code -> if (at == 1) status = code.number }
                                4 -> value.bytes.readByteString().takeIf { it.size > 0 }?.let(listener::onProgress)
                            }
                        }
                        if (kind == 2L) throw Ended(status.toInt())
                        if (kind == 3L) listener.onUpToDate()
                    }
                    3 -> fields(field.bytes) { part, document -> if (part == 1) record(document.bytes).let { (name, record) -> listener.onRecord(name, record) } }
                    // The record is gone or was never there.
                    4, 6 -> fields(field.bytes) { part, path -> if (part == 1) listener.onRecord(path.bytes.readUtf8().substringAfterLast('/'), CloudDocument(null, null)) }
                }
            }
        }

        private suspend fun record(document: Buffer): Pair<String, CloudDocument> {
            var name = ""
            var data: String? = null
            var version = 0L
            fields(document) { number, field ->
                when (number) {
                    1 -> name = field.bytes.readUtf8().substringAfterLast('/')
                    2 -> {
                        var key = ""
                        var text: String? = null
                        fields(field.bytes) { part, value ->
                            if (part == 1) key = value.bytes.readUtf8()
                            if (part == 2) fields(value.bytes) { type, content -> if (type == 17) text = content.bytes.readUtf8() }
                        }
                        if (key == "data") data = text
                    }
                    4 -> fields(field.bytes) { part, time -> if (part == 1) version += time.number * 1_000_000_000 else if (part == 2) version += time.number }
                }
            }
            return name to CloudDocument(data, version)
        }

        private class Field(val number: Long, val bytes: Buffer)

        private suspend fun fields(message: Buffer, onField: suspend (Int, Field) -> Unit) {
            while (!message.exhausted()) {
                val key = message.takeVarint()
                val length = when ((key and 7).toInt()) {
                    0 -> {
                        onField((key ushr 3).toInt(), Field(message.takeVarint(), Buffer()))
                        continue
                    }
                    1 -> 8L
                    2 -> message.takeVarint()
                    5 -> 4L
                    else -> throw IOException("unknown field")
                }
                if (length !in 0..message.size) throw IOException("cut off")
                onField((key ushr 3).toInt(), Field(0, Buffer().also { it.write(message, length) }))
            }
        }

        private fun Buffer.takeVarint(): Long {
            var value = 0L
            for (shift in 0 until 64 step 7) {
                val byte = readByte().toInt()
                value = value or ((byte and 0x7f).toLong() shl shift)
                if (byte and 0x80 == 0) return value
            }
            throw IOException("number too long")
        }

        private fun Buffer.varint(value: Long): Buffer {
            var rest = value
            while (rest and 0x7fL.inv() != 0L) {
                writeByte((rest.toInt() and 0x7f) or 0x80)
                rest = rest ushr 7
            }
            return writeByte(rest.toInt())
        }

        private fun Buffer.put(number: Int, content: Buffer): Buffer {
            varint((number.toLong() shl 3) or 2).varint(content.size)
            write(content, content.size)
            return this
        }
    }
}
