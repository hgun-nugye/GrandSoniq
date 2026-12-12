package ntu.ntth.grandsoniq.feature.discover.data

import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Source
import ntu.ntth.grandsoniq.core.network.NetworkMonitor
import java.text.Normalizer
import java.util.regex.Pattern
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class SearchRepository @Inject constructor(
    private val firestore: FirebaseFirestore,
    private val networkMonitor: NetworkMonitor
) {
    fun search(rawQuery: String): Task<List<QuerySnapshot>> {
        val preferredSource = if (networkMonitor.currentStatus().isOnline) {
            Source.SERVER
        } else {
            Source.CACHE
        }
        val songsTask = queryCollectionWithFallback("songs", 100L, preferredSource)
        val artistsTask = queryCollectionWithFallback("artists", 50L, preferredSource)
        val albumsTask = queryCollectionWithFallback("albums", 50L, preferredSource)
        val playlistsTask = queryCollectionWithFallback("playlists", 50L, preferredSource)

        return Tasks.whenAllSuccess(songsTask, artistsTask, albumsTask, playlistsTask)
    }

    private fun queryCollectionWithFallback(
        collection: String,
        limit: Long,
        preferredSource: Source
    ): Task<QuerySnapshot> {
        val query = firestore.collection(collection).limit(limit)
        if (preferredSource != Source.SERVER) {
            return query.get(Source.CACHE)
        }
        return query.get(Source.SERVER).continueWithTask { task ->
            if (task.isSuccessful) {
                task
            } else {
                query.get(Source.CACHE)
            }
        }
    }

    fun normalizeKeyword(input: String): String {
        val temp = Normalizer.normalize(input.trim().lowercase(), Normalizer.Form.NFD)
        val pattern = Pattern.compile("\\p{InCombiningDiacriticalMarks}+")
        return pattern.matcher(temp).replaceAll("").replace("đ", "d")
    }
}
