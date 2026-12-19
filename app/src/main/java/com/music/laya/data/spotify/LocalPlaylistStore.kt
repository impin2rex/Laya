package com.music.laya.data.spotify

import android.content.Context
import android.content.SharedPreferences
import com.music.laya.data.model.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class LocalPlaylist(
    val id: String,
    val title: String,
    val songs: List<Song>,
) {
    val browseId: String get() = "local:playlist:$id"
}

object LocalPlaylistStore {
    private const val PREF_NAME = "laya_local_playlists"
    private const val KEY_PLAYLISTS = "playlists_json"
    private val YOUTUBE_ID = Regex("[A-Za-z0-9_-]{11}")

    private lateinit var prefs: SharedPreferences

    private val _playlists = MutableStateFlow<List<LocalPlaylist>>(emptyList())
    val playlists = _playlists.asStateFlow()

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        load()
    }

    private fun load() {
        if (!this::prefs.isInitialized) return
        val raw = prefs.getString(KEY_PLAYLISTS, null) ?: return
        runCatching {
            val list = mutableListOf<LocalPlaylist>()
            val jsonArray = JSONArray(raw)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val id = obj.getString("id")
                val title = obj.getString("title")
                val songsArray = obj.getJSONArray("songs")
                val songs = mutableListOf<Song>()
                for (j in 0 until songsArray.length()) {
                    val sObj = songsArray.getJSONObject(j)
                    val song = Song(
                        videoId = sObj.optString("videoId", ""),
                        title = sObj.optString("title", ""),
                        artist = sObj.optString("artist", ""),
                        thumbnailUrl = sObj.optString("thumbnailUrl").takeIf { it.isNotBlank() && it != "null" },
                        durationText = sObj.optString("durationText").takeIf { it.isNotBlank() && it != "null" },
                        artistId = sObj.optString("artistId").takeIf { it.isNotBlank() && it != "null" },
                        albumId = sObj.optString("albumId").takeIf { it.isNotBlank() && it != "null" },
                        albumName = sObj.optString("albumName").takeIf { it.isNotBlank() && it != "null" },
                        isVideo = sObj.optBoolean("isVideo", false),
                        // A track off this device's own storage plays from here and nowhere else.
                        localUri = sObj.optString("localUri").takeIf { it.isNotBlank() && it != "null" },
                        localPath = sObj.optString("localPath").takeIf { it.isNotBlank() && it != "null" },
                        downloadFormat = sObj.optString("downloadFormat").takeIf { it.isNotBlank() && it != "null" },
                        trackNumber = sObj.optInt("trackNumber", 0).takeIf { it > 0 },
                    )
                    songs.add(song)
                }
                list.add(LocalPlaylist(id, title, songs))
            }
            _playlists.value = list
        }
    }

    fun savePlaylist(title: String, songs: List<Song>): LocalPlaylist {
        val id = "sp_local_" + System.currentTimeMillis()
        val playlist = LocalPlaylist(id = id, title = title, songs = songs)
        val updated = listOf(playlist) + _playlists.value.filterNot { it.id == id }
        _playlists.value = updated
        persist(updated)
        return playlist
    }

    /** Appends [songs] not already in playlist [id]; returns how many went in, or null for no such playlist. */
    fun addSongs(id: String, songs: List<Song>): Int? {
        val playlist = getPlaylist(id) ?: return null
        val known = playlist.songs.mapTo(HashSet()) { it.videoId }
        val missing = songs.distinctBy { it.videoId }.filterNot { it.videoId in known }
        if (missing.isEmpty()) return 0
        val updated = _playlists.value.map { if (it.id == playlist.id) it.copy(songs = it.songs + missing) else it }
        _playlists.value = updated
        persist(updated)
        return missing.size
    }

    fun removeSong(id: String, videoId: String) {
        val playlist = getPlaylist(id) ?: return
        val updated = _playlists.value.map { p ->
            if (p.id == playlist.id) p.copy(songs = p.songs.filterNot { it.videoId == videoId }) else p
        }
        _playlists.value = updated
        persist(updated)
    }

    fun deletePlaylist(id: String) {
        val updated = _playlists.value.filterNot { it.id == id || it.browseId == id || it.id == id.removePrefix("local:playlist:") }
        _playlists.value = updated
        persist(updated)
    }

    fun renamePlaylist(id: String, newTitle: String) {
        val cleanId = id.removePrefix("local:playlist:").removePrefix("VL")
        val updated = _playlists.value.map {
            if (it.id == cleanId || it.id == id || it.browseId == id) {
                it.copy(title = newTitle)
            } else it
        }
        _playlists.value = updated
        persist(updated)
    }

    fun getPlaylist(id: String): LocalPlaylist? {
        val cleanId = id.removePrefix("local:playlist:").removePrefix("VL")
        return _playlists.value.firstOrNull { it.id == cleanId || it.id == id || it.browseId == id }
    }

    private fun persist(list: List<LocalPlaylist>) {
        if (!this::prefs.isInitialized) return
        runCatching {
            val jsonArray = JSONArray()
            for (playlist in list) {
                val pObj = JSONObject()
                pObj.put("id", playlist.id)
                pObj.put("title", playlist.title)
                val songsArray = JSONArray()
                for (song in playlist.songs) {
                    val sObj = JSONObject()
                    sObj.put("videoId", song.videoId)
                    sObj.put("title", song.title)
                    sObj.put("artist", song.artist)
                    sObj.put("thumbnailUrl", song.thumbnailUrl)
                    sObj.put("durationText", song.durationText)
                    sObj.put("artistId", song.artistId)
                    sObj.put("albumId", song.albumId)
                    sObj.put("albumName", song.albumName)
                    sObj.put("isVideo", song.isVideo)
                    // Only a device file's own location: a YouTube track (downloaded or not) is found by
                    // its id at play time, so a deleted download leaves no dead path behind here.
                    if (!YOUTUBE_ID.matches(song.videoId)) {
                        sObj.put("localUri", song.localUri)
                        sObj.put("localPath", song.localPath)
                        sObj.put("downloadFormat", song.downloadFormat)
                        song.trackNumber?.let { sObj.put("trackNumber", it) }
                    }
                    songsArray.put(sObj)
                }
                pObj.put("songs", songsArray)
                jsonArray.put(pObj)
            }
            prefs.edit().putString(KEY_PLAYLISTS, jsonArray.toString()).apply()
        }
    }
}
