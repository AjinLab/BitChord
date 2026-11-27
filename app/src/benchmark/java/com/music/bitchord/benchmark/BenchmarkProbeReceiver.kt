package com.music.bitchord.benchmark

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.music.bitchord.download.Downloads
import com.music.bitchord.download.SavedCollection
import com.music.bitchord.download.SavedSongMetadata
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * Benchmark-only seed/snapshot probe. Present only in the `benchmark` source
 * set, so ordinary dev and prod APKs do not carry an exported receiver.
 */
class BenchmarkProbeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        thread(name = "benchmark-probe") {
            try {
                when (intent.action) {
                    ACTION_SEED -> seed(
                        context,
                        intent.getStringExtra("scenario") ?: "empty",
                        intent.getIntExtra("tracks", 0),
                    )
                    ACTION_SNAPSHOT -> snapshot(context, intent.getStringExtra("scenario") ?: "" )
                }
            } catch (t: Throwable) {
                report(context, "error", "probe failed: ${t.stackTraceToString()}")
            } finally {
                pending.finish()
            }
        }
    }

    private fun seed(context: Context, scenario: String, tracks: Int) {
        val dir = File(context.filesDir, "benchmark-downloads")
        dir.deleteRecursively()
        dir.mkdirs()

        val saved = LinkedHashMap<String, String>()
        val metadata = LinkedHashMap<String, SavedSongMetadata>()
        val ids = ArrayList<String>(tracks)
        for (i in 0 until tracks) {
            val id = "bench%05d".format(i)
            val file = File(dir, "$id.wav")
            writeSilentWav(file)
            val uri = Uri.fromFile(file).toString()
            saved[id] = uri
            ids += id
            metadata[id] = SavedSongMetadata(
                videoId = id,
                title = "Benchmark Track $i",
                artist = "Benchmark Artist",
                thumbnailUrl = null,
                durationText = "0:01",
                albumName = "Benchmark Album",
                uri = uri,
                downloadFormat = "wav",
                dateAddedSeconds = 1_700_000_000L + i,
            )
        }
        val collections = if (ids.isEmpty()) emptyMap() else mapOf(
            "bench-collection" to SavedCollection(
                id = "bench-collection",
                title = "Benchmark Collection",
                subtitle = "Benchmark Artist",
                thumbnailUrl = null,
                playlist = true,
                videoIds = ids,
            ),
        )

        val json = Json { encodeDefaults = true }
        context.getSharedPreferences("bitchord_settings", Context.MODE_PRIVATE)
            .edit()
            .putString("downloaded_tracks", json.encodeToString(
                MapSerializer(String.serializer(), String.serializer()), saved,
            ))
            .putString("downloaded_tracks_metadata", json.encodeToString(
                MapSerializer(String.serializer(), SavedSongMetadata.serializer()), metadata,
            ))
            .putString("downloaded_collections", json.encodeToString(
                MapSerializer(String.serializer(), SavedCollection.serializer()), collections,
            ))
            .putBoolean("onboarding_complete", true)
            .putBoolean("sync_downloaded_playlists", false)
            .putBoolean("download_liked_songs", false)
            .putBoolean("wifi_only_downloads", false)
            .commit()
        context.getSharedPreferences("benchmark_probe", Context.MODE_PRIVATE)
            .edit()
            .putInt("expectedSaved", saved.size)
            .putInt("expectedMetadata", metadata.size)
            .putInt("expectedCollections", collections.size)
            .commit()
        report(context, "seed", "SEED scenario=$scenario saved=${saved.size} metadata=${metadata.size} collections=${collections.size}")
    }

    private fun snapshot(context: Context, scenario: String) {
        val saved = Downloads.saved.value.toSortedMap()
        val metadata = Downloads.savedMetadata.value.toSortedMap()
        val collections = Downloads.collections.value.toSortedMap()
        val json = Json { encodeDefaults = true }
        val savedSha = sha256(json.encodeToString(
            MapSerializer(String.serializer(), String.serializer()), saved,
        ))
        val metadataSha = sha256(json.encodeToString(
            MapSerializer(String.serializer(), SavedSongMetadata.serializer()), metadata,
        ))
        val collectionsSha = sha256(json.encodeToString(
            MapSerializer(String.serializer(), SavedCollection.serializer()), collections,
        ))
        val firstCollection = collections.values.firstOrNull()
        val firstId = firstCollection?.videoIds?.firstOrNull()
        report(context, "snapshot", "SNAPSHOT scenario=$scenario saved=${saved.size} metadata=${metadata.size} " +
            "collections=${collections.size} savedSha=$savedSha metadataSha=$metadataSha " +
            "collectionsSha=$collectionsSha firstCollection=${firstCollection?.id} " +
            "firstTrack=$firstId firstUri=${firstId?.let(saved::get)}")
    }

    private fun report(context: Context, name: String, text: String) {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "probe")
        dir.mkdirs()
        File(dir, "$name.txt").writeText(text)
    }

    private fun writeSilentWav(file: File) {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1)
        header.putShort(1)
        header.putInt(8_000)
        header.putInt(8_000)
        header.putShort(1)
        header.putShort(8)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(0)
        file.writeBytes(header.array())
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    companion object {
        const val ACTION_SEED = "com.music.bitchord.benchmark.SEED"
        const val ACTION_SNAPSHOT = "com.music.bitchord.benchmark.SNAPSHOT"
    }
}