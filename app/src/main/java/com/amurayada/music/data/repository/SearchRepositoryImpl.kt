package com.amurayada.music.data.repository

import android.net.Uri
import com.amurayada.music.data.model.Album
import com.amurayada.music.data.model.Artist
import com.amurayada.music.data.model.Song
import com.amurayada.music.data.newpipe.NewPipeDownloader
import com.amurayada.music.data.youtube.YouTubeMusicClient
import com.amurayada.music.data.youtube.SearchFilter
import com.amurayada.music.data.youtube.SearchSuggestions
import com.amurayada.music.data.youtube.parsers.SongResultParser
import com.amurayada.music.data.youtube.parsers.ArtistResultParser
import com.amurayada.music.data.youtube.parsers.AlbumResultParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.ListExtractor
import org.schabi.newpipe.extractor.channel.ChannelExtractor
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistExtractor
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem

import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeMusicSearchExtractor
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope

class SearchRepositoryImpl(private val context: android.content.Context) : SearchRepository {

    init {
        if (NewPipe.getDownloader() == null) {
            NewPipe.init(NewPipeDownloader())
        }
    }
    
    // Simple cache to reduce redundant API calls
    private data class CacheEntry<T>(
        val data: T,
        val timestamp: Long
    )
    
    private val songCache = java.util.Collections.synchronizedMap(mutableMapOf<String, CacheEntry<List<Song>>>())    // LRU Cache for search results
    private val artistCache = java.util.Collections.synchronizedMap(mutableMapOf<String, CacheEntry<List<Artist>>>())
    private val albumCache = java.util.Collections.synchronizedMap(mutableMapOf<String, CacheEntry<List<Album>>>())
    private val playlistCache = java.util.Collections.synchronizedMap(mutableMapOf<String, CacheEntry<List<com.amurayada.music.data.model.Playlist>>>())
    private val albumDetailsCache = java.util.Collections.synchronizedMap(mutableMapOf<String, CacheEntry<List<Song>>>())
    private val artistDetailsCache = java.util.Collections.synchronizedMap(mutableMapOf<String, CacheEntry<ArtistDetails>>())
    
    // UNIFIED cache - key: query, value: all results (songs, artists, albums)
    private data class UnifiedSearchResult(
        val songs: List<Song>,
        val artists: List<Artist>,
        val albums: List<Album>
    )
    private val unifiedCache = java.util.Collections.synchronizedMap(mutableMapOf<String, CacheEntry<UnifiedSearchResult>>())
    
    private val CACHE_TTL = 30 * 60 * 1000L // 30 minutes
    private val maxCacheSize = 50
    
    private fun <T> isCacheValid(entry: CacheEntry<T>?): Boolean {
        return entry != null && (System.currentTimeMillis() - entry.timestamp) < CACHE_TTL
    }
    
    // Trim caches
    private fun <T> trimCache(cache: MutableMap<String, CacheEntry<T>>) {
        synchronized(cache) {
            if (cache.size > maxCacheSize) {
                val oldestKey = cache.entries.minByOrNull { it.value.timestamp }?.key
                oldestKey?.let { cache.remove(it) }
            }
        }
    }
    
    // Helper to force high-resolution thumbnails
    private fun forceHighResThumbnail(url: String?): String = SearchJsonHelpers.forceHighResThumbnail(url)

    override suspend fun search(query: String): SearchResult = withContext(Dispatchers.IO) {
        coroutineScope {
            val songsDeferred = async { searchSongs(query) }
            val artistsDeferred = async { searchArtists(query) }
            val albumsDeferred = async { searchAlbums(query) }
            val playlistsDeferred = async { searchPlaylists(query) }

            SearchResult(
                songsDeferred.await(),
                artistsDeferred.await(),
                albumsDeferred.await(),
                playlistsDeferred.await()
            )
        }
    }

    // PARALLEL FILTERED SEARCHES - More accurate than unified search
    // Each uses a specific filter param to get only Songs/Artists/Albums
    // HTTP/2 connection reuse makes these fast despite being 3 requests
    
    override suspend fun searchSongs(query: String): List<Song> = withContext(Dispatchers.IO) {
        val cached = songCache[query]
        if (isCacheValid(cached)) {
            return@withContext cached!!.data
        }
        
        val startTime = System.currentTimeMillis()
        try {
            com.amurayada.music.utils.AuraLogger.d("SearchDebug", "Searching SONGS for: $query")
            // Use SimpMusic filter params for better accuracy
            val allSongs = searchYtmDirect(query, SearchFilter.FILTER_SONG.param)
                .filterIsInstance<Song>()
                .distinctBy { it.id }
            
            if (allSongs.isNotEmpty()) {
                songCache[query] = CacheEntry(allSongs, System.currentTimeMillis())
                trimCache(songCache)
            }
            com.amurayada.music.utils.AuraLogger.d("SearchDebug", "Songs found: ${allSongs.size} (unfiltered) in ${System.currentTimeMillis() - startTime}ms")
            allSongs
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.e("SearchDebug", "Song search failed", e)
            emptyList()
        }
    }

    override suspend fun searchArtists(query: String): List<Artist> = withContext(Dispatchers.IO) {
        val cached = artistCache[query]
        if (isCacheValid(cached)) {
            return@withContext cached!!.data
        }
        
        val startTime = System.currentTimeMillis()
        try {
            com.amurayada.music.utils.AuraLogger.d("SearchDebug", "Searching ARTISTS for: $query")
            // Use SimpMusic filter params for better accuracy
            val allArtists = searchYtmDirect(query, SearchFilter.FILTER_ARTIST.param)
                .filterIsInstance<Artist>()
                .distinctBy { it.id }
            
            // Sort to prioritize exact matches (e.g. "Ozuna" before "Myke Towers" - if Myke had "Ozuna" in name)
            val sortedArtists = allArtists.sortedByDescending { 
                if (it.name.equals(query, ignoreCase = true)) 2 // Exact match
                else if (it.name.startsWith(query, ignoreCase = true)) 1 // Starts with
                else 0
            }
            
            if (sortedArtists.isNotEmpty()) {
                artistCache[query] = CacheEntry(sortedArtists, System.currentTimeMillis())
                trimCache(artistCache)
                
                // PREFETCH: Preload top artist details silently
                val topArtist = sortedArtists.first()
                if (topArtist.path.contains("channel/")) {
                    val prefetchScope = com.amurayada.music.MusicApplication.getInstance()?.applicationScope
                        ?: kotlinx.coroutines.CoroutineScope(
                            kotlinx.coroutines.SupervisorJob() +
                                Dispatchers.IO +
                                kotlinx.coroutines.CoroutineExceptionHandler { _, _ -> }
                        )
                    prefetchScope.launch {
                        try {
                            com.amurayada.music.utils.AuraLogger.d("SearchRepository", "Prefetching artist: ${topArtist.name}")
                            getArtistDetails(topArtist.path)
                        } catch (e: Exception) {
                            // Ignore prefetch errors
                        }
                    }
                }
            }
            com.amurayada.music.utils.AuraLogger.d("SearchDebug", "Artists found: ${sortedArtists.size} (filtered from ${allArtists.size}) in ${System.currentTimeMillis() - startTime}ms")
            sortedArtists
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.e("SearchDebug", "Artist search failed", e)
            emptyList()
        }
    }

    override suspend fun searchAlbums(query: String): List<Album> = withContext(Dispatchers.IO) {
        val cached = albumCache[query]
        if (isCacheValid(cached)) {
            return@withContext cached!!.data
        }
        
        val startTime = System.currentTimeMillis()
        try {
            com.amurayada.music.utils.AuraLogger.d("SearchDebug", "Searching ALBUMS for: $query")
            // Use SimpMusic filter params for better accuracy
            val allAlbums = searchYtmDirect(query, SearchFilter.FILTER_ALBUM.param)
                .filterIsInstance<Album>()
                .distinctBy { it.id }
            
            if (allAlbums.isNotEmpty()) {
                albumCache[query] = CacheEntry(allAlbums, System.currentTimeMillis())
                trimCache(albumCache)
            }
            com.amurayada.music.utils.AuraLogger.d("SearchDebug", "Albums found: ${allAlbums.size} (unfiltered) in ${System.currentTimeMillis() - startTime}ms")
            allAlbums
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.e("SearchDebug", "Album search failed", e)
            emptyList()
        }
    }

    override suspend fun searchPlaylists(query: String): List<com.amurayada.music.data.model.Playlist> = withContext(Dispatchers.IO) {
        val cached = playlistCache[query]
        if (isCacheValid(cached)) {
            return@withContext cached!!.data
        }
        
        val startTime = System.currentTimeMillis()
        try {
            com.amurayada.music.utils.AuraLogger.d("SearchDebug", "Searching PLAYLISTS for: $query")
            // Use Community Playlists filter as it covers most user searches
            val allPlaylists = searchYtmDirect(query, SearchFilter.FILTER_COMMUNITY_PLAYLIST.param)
                .filterIsInstance<com.amurayada.music.data.model.Playlist>()
                .distinctBy { it.id }
            
            if (allPlaylists.isNotEmpty()) {
                playlistCache[query] = CacheEntry(allPlaylists, System.currentTimeMillis())
                trimCache(playlistCache)
            }
            com.amurayada.music.utils.AuraLogger.d("SearchDebug", "Playlists found: ${allPlaylists.size} (unfiltered) in ${System.currentTimeMillis() - startTime}ms")
            allPlaylists
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.e("SearchDebug", "Playlist search failed", e)
            emptyList()
        }
    }

    override suspend fun getArtistDetails(url: String): ArtistDetails = withContext(Dispatchers.IO) {
        // Check cache first
        val cached = artistDetailsCache[url]
        if (isCacheValid(cached)) {
            com.amurayada.music.utils.AuraLogger.d("SearchRepository", "Returning artist details from cache: $url")
            return@withContext cached!!.data
        }

        try {
            // Extract channel ID from URL
            val channelId = url.substringAfter("/channel/").substringBefore("?").substringBefore("/")
            com.amurayada.music.utils.AuraLogger.d("SearchRepository", "Fetching YTM artist for channel ID: $channelId")
            
            // Try to get artist info from YouTube Music innertube API
            val artistData = fetchYouTubeMusicArtist(channelId)
            
            if (artistData != null) {
                // Cache the result
                artistDetailsCache[url] = CacheEntry(artistData, System.currentTimeMillis())
                trimCache(artistDetailsCache)
                artistData
            } else {
                // Fallback to search if innertube fails
                com.amurayada.music.utils.AuraLogger.d("SearchRepository", "Innertube failed, falling back to search")
                val searchResult = search(channelId)
                ArtistDetails(
                    Artist(channelId.hashCode().toLong(), channelId, 0, 0, url),
                    searchResult.songs,
                    searchResult.albums,
                    emptyList()
                )
            }
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.w("SearchRepositoryImpl", e.message ?: "Error inesperado", e)
            ArtistDetails(
                Artist(0, "Error: ${e.message}", 0, 0, ""),
                emptyList(),
                emptyList()
            )
        }
    }
    


    override suspend fun getAlbumDetails(url: String): List<Song> = withContext(Dispatchers.IO) {
        // Check cache first
        val cached = albumDetailsCache[url]
        if (isCacheValid(cached)) {
            com.amurayada.music.utils.AuraLogger.d("SearchRepository", "Returning album details from cache: $url")
            return@withContext cached!!.data
        }

        try {
            // Check if this is a YouTube Music album URL OR a simple ID (LM, PL..., MPRE...)
            val isYtmUrl = url.contains("music.youtube.com/") || url.contains("MPRE") || url.contains("list=") || url == "LM" || url.startsWith("PL") || url.startsWith("VL")
            
            if (isYtmUrl) {
                // Extract browse ID from URL
                var browseId = ""
                var params: String? = null
                if (url.contains("list=")) {
                    val listId = url.substringAfter("list=").substringBefore("&")
                    // Convert Playlist ID to Browse ID (VL prefix) for browse endpoint
                    browseId = if (listId.startsWith("VL")) listId else "VL$listId"
                } else if (url.contains("/browse/")) {
                    browseId = url.substringAfter("/browse/").substringBefore("?").substringBefore("/")
                    if (url.contains("params=")) {
                        params = url.substringAfter("params=").substringBefore("&")
                    }
                } else if (url == "LM") {
                    // "Liked Music" requires authentication
                    val authHeaders = YouTubeMusicClient.getAuthHeaders()
                    if (authHeaders.isEmpty() || authHeaders["Cookie"].isNullOrEmpty()) {
                        com.amurayada.music.utils.AuraLogger.w("SearchRepository", "Liked Music requires authentication. User not logged in.")
                        return@withContext emptyList()
                    }
                    browseId = "VLLM" // Browse ID for Liked Music
                } else if (url.startsWith("PL")) {
                    browseId = "VL$url"
                } else {
                    browseId = url
                }
                
                com.amurayada.music.utils.AuraLogger.d("SearchRepository", "Fetching YTM album/playlist for browse ID: $browseId params: $params")
                
                val songs = fetchYouTubeMusicAlbum(browseId, params)
                if (songs.isNotEmpty()) {
                    // Cache the result
                    albumDetailsCache[url] = CacheEntry(songs, System.currentTimeMillis())
                    trimCache(albumDetailsCache)
                    return@withContext songs
                }
                
                // If VLLM returned empty, user might not be logged in or have no liked songs
                if (browseId == "VLLM") {
                    com.amurayada.music.utils.AuraLogger.w("SearchRepository", "Liked Music returned empty. User may not be logged in or has no liked songs.")
                    return@withContext emptyList()
                }
            }
            
            
            // Fallback to standard YouTube playlist extraction
            // NOTE: LM and VLLM are NOT valid for NewPipe fallback (YTM-only feature)
            var cleanUrl = url
            if (!cleanUrl.startsWith("http")) {
                // Skip fallback for auth-only playlists
                if (cleanUrl == "VLLM" || cleanUrl == "LM") {
                    com.amurayada.music.utils.AuraLogger.w("SearchRepository", "Cannot fallback for Liked Music - requires YTM authentication")
                    return@withContext emptyList()
                }
                
                // Construct proper URL from ID
                if (cleanUrl.startsWith("VL")) {
                    cleanUrl = "https://music.youtube.com/playlist?list=${cleanUrl.substring(2)}"
                } else if (cleanUrl.startsWith("PL") || cleanUrl.startsWith("RD")) {
                    cleanUrl = "https://music.youtube.com/playlist?list=$cleanUrl"
                } else {
                    // Try browsing
                    cleanUrl = "https://music.youtube.com/browse/$cleanUrl"
                }
            }
            
            cleanUrl = cleanUrl.replace("music.youtube.com", "www.youtube.com")
            com.amurayada.music.utils.AuraLogger.d("SearchRepository", "Fallback using NewPipe with URL: $cleanUrl")
            
            val service = ServiceList.YouTube
            val playlistExtractor = service.getPlaylistExtractor(cleanUrl)
            playlistExtractor.fetchPage()
            
            val items = (playlistExtractor as ListExtractor<*>).initialPage.items
            
            items.filterIsInstance<StreamInfoItem>().map { item: StreamInfoItem ->
                val thumbnailUrl = item.thumbnails?.firstOrNull()?.url ?: ""
                Song(
                    id = item.url.hashCode().toLong(),
                    title = item.name,
                    artist = item.uploaderName ?: "Unknown",
                    album = playlistExtractor.name,
                    duration = item.duration * 1000L,
                    albumArtUri = if (thumbnailUrl.isNotEmpty()) Uri.parse(thumbnailUrl) else null,
                    path = item.url,
                    dateAdded = System.currentTimeMillis(),
                    albumId = url.hashCode().toLong()
                )
            }
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.e("SearchRepository", "Fallback failed for $url", e)
            emptyList()
        }
    }
    

    // Implementation of search suggestions
    override suspend fun getSearchSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        try {
            SearchSuggestions.getSuggestions(query)
        } catch (e: Exception) {
            emptyList()
        }
    }



    override suspend fun getTrending(): List<Song> = withContext(Dispatchers.IO) {
        // Legacy: keep for now or redirect
        searchSongs("Global Top 50 Released")
    }

    // Continuation token for Home infinite scroll
    private var lastHomeContinuation: String? = null

    override suspend fun getOnlineHomeSections(): List<HomeSection> = withContext(Dispatchers.IO) {
        // Reset continuation on fresh load
        lastHomeContinuation = null
        
        try {
            // Initial load from FEmusic_home
            val (sections, continuation) = fetchHomeContent("FEmusic_home")
            lastHomeContinuation = continuation
            
            // If we have very few sections, maybe auto-load next page?
            // For now, just return what we have (usually 3-4 sections + quick picks)
            if (sections.isEmpty()) {
                 com.amurayada.music.utils.AuraLogger.w("SearchRepository", "Home returned empty sections")
            }
            sections
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.w("SearchRepositoryImpl", e.message ?: "Error inesperado", e)
            emptyList()
        }
    }
    
    override suspend fun getContinueHome(continuation: String): Result<List<HomeSection>> = withContext(Dispatchers.IO) {
        try {
            // Use provided continuation or fallback to last known (though ViewModel should drive this)
            val token = if (continuation.isNotEmpty()) continuation else lastHomeContinuation
            
            if (token.isNullOrEmpty()) {
                return@withContext Result.failure(Exception("No continuation token available"))
            }
            
            val (sections, newContinuation) = fetchHomeContent(browseId = null, params = null, continuation = token)
            lastHomeContinuation = newContinuation
            
            Result.success(sections)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    
    /**
     * Unified fetcher for Home content (Initial or Continuation)
     * Returns Pair<List<HomeSection>, NextContinuationToken?>
     */

    private fun fetchYouTubeMusicArtist(channelId: String): ArtistDetails? {
        val raw = YouTubeInnerTubeApi.fetchArtistRawJson(channelId) ?: return null
        return YouTubeArtistAlbumParser.parseYouTubeMusicArtistResponse(raw, channelId)
    }

    private fun fetchYouTubeMusicAlbum(browseId: String, params: String? = null): List<Song> {
        val json = fetchYouTubeMusicAlbumRawJson(browseId, params)
        if (json.isEmpty()) return emptyList()
        return YouTubeArtistAlbumParser.parseYouTubeMusicAlbumResponse(json)
    }

    private fun fetchYouTubeMusicAlbumRawJson(browseId: String, params: String? = null): String =
        YouTubeInnerTubeApi.fetchAlbumRawJson(browseId, params)

    private fun fetchHomeContent(
        browseId: String? = null,
        params: String? = null,
        continuation: String? = null
    ): Pair<List<HomeSection>, String?> {
        val raw = YouTubeInnerTubeApi.fetchHomeRawJson(browseId, params, continuation) ?: return Pair(emptyList(), null)
        return YouTubeHomeParser.parseHomeResponseRobust(raw)
    }

    private fun searchYtmDirect(query: String, params: String): List<Any> {
        val raw = YouTubeInnerTubeApi.searchDirectRawJson(query, params) ?: return emptyList()
        return YouTubeArtistAlbumParser.parseYtmSearchResponse(raw)
    }

    private fun findJSONObject(json: org.json.JSONObject, key: String): org.json.JSONObject? =
        SearchJsonHelpers.findJSONObject(json, key)

    private fun findAllJSONObjects(json: org.json.JSONObject, key: String): List<org.json.JSONObject> =
        SearchJsonHelpers.findAllJSONObjects(json, key)

    override suspend fun getUserPlaylists(): List<com.amurayada.music.data.model.Playlist> = withContext(Dispatchers.IO) {
        if (!YouTubeMusicClient.isLoggedIn()) return@withContext emptyList()
        val browseId = "FEmusic_liked_playlists"
        
        try {
            val apiKeyParam = YouTubeMusicClient.API_KEY.takeIf { it.isNotBlank() }?.let { "key=$it&" } ?: ""
            val apiUrl = "${YouTubeMusicClient.BASE_URL}browse?${apiKeyParam}prettyPrint=false"
            val locale = YouTubeMusicClient.getLocale()
            
            val requestBody = """
                {
                    "context": {
                        "client": {
                            "clientName": "${YouTubeMusicClient.CLIENT_NAME}",
                            "clientVersion": "${YouTubeMusicClient.CLIENT_VERSION}",
                            "clientScreen": "WATCH",
                            "hl": "${locale.hl}",
                            "gl": "${locale.gl}",
                            "utcOffsetMinutes": ${YouTubeMusicClient.getUtcOffsetMinutes()},
                            "visitorData": "${YouTubeMusicClient.visitorData}"
                        },
                        "user": {
                            "enableSafetyMode": false,
                            "lockedSafetyMode": false
                        }
                    },
                    "browseId": "$browseId"
                }
            """.trimIndent()

            val mediaType = "application/json; charset=utf-8".toMediaType()
            val body = requestBody.toRequestBody(mediaType)
            
            val requestBuilder = okhttp3.Request.Builder()
                .url(apiUrl)
                .post(body)
                .header("Content-Type", "application/json")
                .header("User-Agent", YouTubeMusicClient.USER_AGENT)
                .header("Referer", YouTubeMusicClient.REFERER)
                .header("Origin", "https://music.youtube.com")
                .header("X-Goog-AuthUser", "0")
                .header("X-Goog-Api-Format-Version", "1")
                .header("X-YouTube-Client-Name", YouTubeMusicClient.INNER_TUBE_NAME.toString())
                .header("X-YouTube-Client-Version", YouTubeMusicClient.CLIENT_VERSION)
                .header("X-Goog-Visitor-Id", YouTubeMusicClient.visitorData)
            
            // Add auth headers
            val authHeaders = YouTubeMusicClient.getAuthHeaders()
            authHeaders.forEach { (key, value) ->
                requestBuilder.header(key, value)
            }
            
            val request = requestBuilder.build()
            val client = com.amurayada.music.data.newpipe.NewPipeDownloader.getClient()
            val response = client.newCall(request).execute()
            
            if (!response.isSuccessful) {
                response.close()
                return@withContext emptyList()
            }
            
            val responseString = response.use { it.body?.string() ?: "" }
            
            // Parse Response flexibly across gridRenderer / musicShelfRenderer / itemSectionRenderer
            val json = org.json.JSONObject(responseString)
            val sectionContents = json.optJSONObject("contents")
                ?.optJSONObject("singleColumnBrowseResultsRenderer")
                ?.optJSONArray("tabs")?.optJSONObject(0)
                ?.optJSONObject("tabRenderer")?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")

            val playlists = mutableListOf<com.amurayada.music.data.model.Playlist>()
            val seenIds = mutableSetOf<String>()

            if (sectionContents != null) {
                for (s in 0 until sectionContents.length()) {
                    val section = sectionContents.optJSONObject(s) ?: continue
                    val items = section.optJSONObject("gridRenderer")?.optJSONArray("items")
                        ?: section.optJSONObject("itemSectionRenderer")?.optJSONArray("contents")
                            ?.optJSONObject(0)?.optJSONObject("gridRenderer")?.optJSONArray("items")
                        ?: section.optJSONObject("musicShelfRenderer")?.optJSONArray("contents")
                        ?: continue

                    for (i in 0 until items.length()) {
                        val item = items.optJSONObject(i)?.optJSONObject("musicTwoRowItemRenderer") ?: continue
                        val title = item.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: ""
                        val subtitleRuns = item.optJSONObject("subtitle")?.optJSONArray("runs")
                        val authorName = subtitleRuns?.optJSONObject(0)?.optString("text") ?: ""

                        val navigationEndpoint = item.optJSONObject("navigationEndpoint")
                        val browseIdVal = navigationEndpoint?.optJSONObject("browseEndpoint")?.optString("browseId")
                            ?: navigationEndpoint?.optJSONObject("watchEndpoint")?.optString("playlistId")

                        val thumbnails = item.optJSONObject("thumbnailRenderer")
                            ?.optJSONObject("musicThumbnailRenderer")
                            ?.optJSONObject("thumbnail")
                            ?.optJSONArray("thumbnails")
                        val thumbUrl = thumbnails?.optJSONObject(thumbnails.length() - 1)?.optString("url")

                        if (title.isNotEmpty() && !browseIdVal.isNullOrEmpty() && seenIds.add(browseIdVal)) {
                            playlists.add(
                                com.amurayada.music.data.model.Playlist(
                                    id = browseIdVal.hashCode().toLong(),
                                    name = title,
                                    author = authorName,
                                    artworkUri = thumbUrl,
                                    remoteId = browseIdVal,
                                    songCount = 0
                                )
                            )
                        }
                    }
                }
            }
            
            return@withContext playlists
            
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.w("SearchRepositoryImpl", e.message ?: "Error inesperado", e)
            return@withContext emptyList()
        }
    }

    override suspend fun getCachedHomeSections(): List<HomeSection>? = withContext(Dispatchers.IO) {
        try {
            val file = java.io.File(context.cacheDir, "home_cache.json")
            if (!file.exists()) return@withContext null
            
            // Check expiry (e.g., 30 minutes)
            if (System.currentTimeMillis() - file.lastModified() > 30 * 60 * 1000) {
                return@withContext null
            }
            
            val content = file.readText()
            if (content.isEmpty()) return@withContext null
            
            val jsonArray = org.json.JSONArray(content)
            val sections = mutableListOf<HomeSection>()
            
            for (i in 0 until jsonArray.length()) {
                val sectionJson = jsonArray.optJSONObject(i)
                
                val title = sectionJson.optString("title")
                
                // Songs
                val songs = mutableListOf<Song>()
                val songsArray = sectionJson.optJSONArray("songs")
                if (songsArray != null) {
                    for (j in 0 until songsArray.length()) {
                        val s = songsArray.optJSONObject(j)
                        songs.add(Song(
                            id = s.optLong("id"),
                            title = s.optString("title"),
                            artist = s.optString("artist"),
                            album = s.optString("album"),
                            duration = s.optLong("duration"),
                            albumArtUri = if (s.has("art")) Uri.parse(s.optString("art")) else null,
                            path = s.optString("path", ""), 
                            dateAdded = 0
                        ))
                    }
                }
                
                // Albums
                val albums = mutableListOf<Album>()
                val albumsArray = sectionJson.optJSONArray("albums")
                if (albumsArray != null) {
                    for (j in 0 until albumsArray.length()) {
                        val a = albumsArray.optJSONObject(j)
                        albums.add(Album(
                            id = a.optLong("id"),
                            name = a.optString("name"),
                            artist = a.optString("artist"),
                            artworkUri = if (a.has("art")) Uri.parse(a.optString("art")) else null,
                            path = a.optString("path")
                        ))
                    }
                }
                
                // Playlists
                val playlists = mutableListOf<com.amurayada.music.data.model.Playlist>()
                val playlistsArray = sectionJson.optJSONArray("playlists")
                if (playlistsArray != null) {
                    for (j in 0 until playlistsArray.length()) {
                        val p = playlistsArray.optJSONObject(j)
                        playlists.add(com.amurayada.music.data.model.Playlist(
                            id = p.optLong("id"),
                            name = p.optString("name"),
                            songCount = p.optInt("count"),
                            artworkUri = if (p.has("art")) p.optString("art") else null,
                            remoteId = p.optString("remoteId")
                        ))
                    }
                }
                
                sections.add(HomeSection(title, songs, albums, emptyList(), playlists))
            }
            
            return@withContext sections
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.w("SearchRepositoryImpl", e.message ?: "Error inesperado", e)
            return@withContext null
        }
    }

    override suspend fun saveCachedHomeSections(sections: List<HomeSection>) = withContext(Dispatchers.IO) {
        try {
            val jsonArray = org.json.JSONArray()
            
            sections.forEach { section ->
                val json = org.json.JSONObject()
                json.put("title", section.title)
                
                // Songs
                val songsArray = org.json.JSONArray()
                section.songs.forEach { song ->
                    val s = org.json.JSONObject()
                    s.put("id", song.id)
                    s.put("title", song.title)
                    s.put("artist", song.artist)
                    s.put("album", song.album)
                    s.put("duration", song.duration)
                    if (song.path.isNotBlank()) s.put("path", song.path)
                    if (song.albumArtUri != null) s.put("art", song.albumArtUri.toString())
                    songsArray.put(s)
                }
                json.put("songs", songsArray)
                
                // Albums
                val albumsArray = org.json.JSONArray()
                section.albums.forEach { album ->
                    val a = org.json.JSONObject()
                    a.put("id", album.id)
                    a.put("name", album.name)
                    a.put("artist", album.artist)
                    if (album.artworkUri != null) a.put("art", album.artworkUri.toString())
                    a.put("path", album.path ?: "")
                    albumsArray.put(a)
                }
                json.put("albums", albumsArray)
                
                // Playlists
                val playlistsArray = org.json.JSONArray()
                section.playlists.forEach { playlist ->
                    val p = org.json.JSONObject()
                    p.put("id", playlist.id)
                    p.put("name", playlist.name)
                    p.put("count", playlist.songCount)
                    if (playlist.artworkUri != null) p.put("art", playlist.artworkUri)
                    if (playlist.remoteId != null) p.put("remoteId", playlist.remoteId)
                    playlistsArray.put(p)
                }
                json.put("playlists", playlistsArray)
                
                jsonArray.put(json)
            }
            
            val file = java.io.File(context.cacheDir, "home_cache.json")
            file.writeText(jsonArray.toString())
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.w("SearchRepositoryImpl", e.message ?: "Error inesperado", e)
        }
    }
}