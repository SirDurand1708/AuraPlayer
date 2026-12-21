package com.amurayada.music.data.repository

import android.net.Uri
import com.amurayada.music.data.model.Album
import com.amurayada.music.data.model.Artist
import com.amurayada.music.data.model.Song
import com.amurayada.music.data.youtube.parsers.AlbumResultParser
import com.amurayada.music.data.youtube.parsers.ArtistResultParser
import com.amurayada.music.data.youtube.parsers.SongResultParser

/**
 * Parser dedicado para respuestas de artistas, álbumes y búsqueda directa de YouTube Music.
 */
internal object YouTubeArtistAlbumParser {
    fun parseYouTubeMusicArtistResponse(response: String, channelId: String): ArtistDetails? {
        try {
            val json = org.json.JSONObject(response)
            
            // Get artist name from header
            var artistName = "Unknown Artist"
            var artistImage: String? = null
            var subscriberCount = 0
            
            val header = json.optJSONObject("header")
            if (header != null) {
                val musicImmersiveHeaderRenderer = header.optJSONObject("musicImmersiveHeaderRenderer")
                val musicVisualHeaderRenderer = header.optJSONObject("musicVisualHeaderRenderer")
                val musicResponsiveHeaderRenderer = header.optJSONObject("musicResponsiveHeaderRenderer")
                
                val targetHeader = musicImmersiveHeaderRenderer ?: musicVisualHeaderRenderer ?: musicResponsiveHeaderRenderer

                if (targetHeader != null) {
                    val title = targetHeader.optJSONObject("title")
                    artistName = title?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: artistName
                    
                    val thumbnail = targetHeader.optJSONObject("thumbnail")
                    val thumbnails = thumbnail?.optJSONObject("musicThumbnailRenderer")?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                    if (thumbnails != null && thumbnails.length() > 0) {
                        artistImage = thumbnails.optJSONObject(thumbnails.length() - 1)?.optString("url")
                    }
                    
                    // Parse subscriber count from subscriptionButton
                    val subscriptionButton = targetHeader.optJSONObject("subscriptionButton")
                    val subscriberCountText = subscriptionButton?.optJSONObject("subscribeButtonRenderer")
                        ?.optJSONObject("subscriberCountText")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                    
                    if (subscriberCountText != null) {
                        // Parse "1.5M subscribers" or "1,500,000 suscriptores"
                        val numText = subscriberCountText.replace(Regex("[^0-9.,KMkm]"), "")
                        subscriberCount = try {
                            when {
                                numText.contains("M", ignoreCase = true) -> (numText.replace(Regex("[^0-9.]"), "").toDouble() * 1_000_000).toInt()
                                numText.contains("K", ignoreCase = true) -> (numText.replace(Regex("[^0-9.]"), "").toDouble() * 1_000).toInt()
                                else -> numText.replace(Regex("[^0-9]"), "").toIntOrNull() ?: 0
                            }
                        } catch (e: Exception) { 0 }
                    }
                }
            }
            
            com.amurayada.music.utils.AuraLogger.d("SearchRepository", "Parsed artist: $artistName, subscribers: $subscriberCount")
            
            val artist = Artist(
                id = channelId.hashCode().toLong(),
                name = artistName,
                albumCount = 0,
                songCount = subscriberCount, // Using songCount as subscriber count proxy
                path = "https://music.youtube.com/channel/$channelId",
                imageUrl = artistImage
            )
            
            val allSongs = mutableListOf<Song>()
            val allAlbums = mutableListOf<Album>()
            val allSingles = mutableListOf<Album>()
            
            // Parse contents (shelves)
            val contents = json.optJSONObject("contents")
                ?.optJSONObject("singleColumnBrowseResultsRenderer")
                ?.optJSONArray("tabs")?.optJSONObject(0)
                ?.optJSONObject("tabRenderer")?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")
            
            if (contents != null) {
                for (i in 0 until contents.length()) {
                    val shelf = contents.optJSONObject(i)
                    val musicShelfRenderer = shelf?.optJSONObject("musicShelfRenderer")
                    val musicCarouselShelfRenderer = shelf?.optJSONObject("musicCarouselShelfRenderer")
                    
                    // Get shelf title
                    val shelfTitle = (musicShelfRenderer ?: musicCarouselShelfRenderer)
                        ?.optJSONObject("header")
                        ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                        ?.optJSONObject("title")
                        ?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                        ?: ""
                    
                    com.amurayada.music.utils.AuraLogger.d("SearchRepository", "Processing shelf: $shelfTitle")
                    
                    val shelfContents = (musicShelfRenderer ?: musicCarouselShelfRenderer)?.optJSONArray("contents")
                    
                    if (shelfContents != null) {
                        for (j in 0 until shelfContents.length()) {
                            val item = shelfContents.optJSONObject(j)
                            
                            // Songs (musicResponsiveListItemRenderer)
                            val listItemRenderer = item?.optJSONObject("musicResponsiveListItemRenderer")
                            if (listItemRenderer != null) {
                                val song = parseMusicListItem(listItemRenderer, artistName)
                                if (song != null) allSongs.add(song)
                            }
                            
                            // Albums/Singles (musicTwoRowItemRenderer)
                            val twoRowRenderer = item?.optJSONObject("musicTwoRowItemRenderer")
                            if (twoRowRenderer != null) {
                                val album = parseMusicTwoRowItem(twoRowRenderer, artistName)
                                if (album != null) {
                                    // Filter: Only add if it's an album (MPREb_) or single, not a playlist (VL)
                                    val isPlaylist = album.path.contains("/browse/VL") || 
                                        shelfTitle.contains("playlist", ignoreCase = true) ||
                                        shelfTitle.contains("lista", ignoreCase = true)
                                    
                                    if (!isPlaylist) {
                                        val lowerTitle = shelfTitle.lowercase()
                                        if (lowerTitle.contains("single") || lowerTitle.contains("sencillo")) {
                                            allSingles.add(album)
                                        } else if (lowerTitle.contains("latest") || lowerTitle.contains("último") || lowerTitle.contains("new") || lowerTitle.contains("nuevo")) {
                                             // Check subtitle or type to decide if album or single, defaulting to album if unsure but usually 'Latest Release' is a single or album
                                             // If it has 'Single' in subtitle (year • Single), put in singles
                                             // We don't have subtitle easily here without re-parsing, but let's assume if it's not explicitly an album it might be a single?
                                             // Actually safesty is to add to Albums usually, or check if we can differentiate.
                                             // Let's add to both lists? No, duplicates.
                                             // Let's put in Albums as default for "Latest", unless it says "Single" in title (already caught).
                                             allAlbums.add(album)
                                        } else if (lowerTitle.contains("album") || lowerTitle.contains("álbum") ||
                                            lowerTitle.contains("ep") || album.path.contains("MPREb_")) {
                                            allAlbums.add(album)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            
            com.amurayada.music.utils.AuraLogger.d("SearchRepository", "Total YTM: ${allSongs.size} songs, ${allAlbums.size} albums, ${allSingles.size} singles")
            
            return ArtistDetails(artist, allSongs, allAlbums, allSingles)
            
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.e("SearchRepository", "Error parsing YTM response", e)
            return null
        }
    }
    
    fun parseMusicListItem(renderer: org.json.JSONObject, artistName: String): Song? {
        try {
            val flexColumns = renderer.optJSONArray("flexColumns")
            if (flexColumns == null || flexColumns.length() == 0) return null
            
            // Title from first column
            val titleRuns = flexColumns.optJSONObject(0)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")?.optJSONArray("runs")
            val title = titleRuns?.optJSONObject(0)?.optString("text") ?: return null
            
            // Get video ID from multiple sources (same as search parsing)
            val playlistItemData = renderer.optJSONObject("playlistItemData")
            var videoId = playlistItemData?.optString("videoId", "") ?: ""
            
            // Fallback 1: watchEndpoint in overlay
            if (videoId.isEmpty()) {
                videoId = renderer.optJSONObject("overlay")
                    ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                    ?.optJSONObject("content")
                    ?.optJSONObject("musicPlayButtonRenderer")
                    ?.optJSONObject("playNavigationEndpoint")
                    ?.optJSONObject("watchEndpoint")
                    ?.optString("videoId", "") ?: ""
            }
            
            // Fallback 2: Direct navigationEndpoint
            if (videoId.isEmpty()) {
                videoId = renderer.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("watchEndpoint")
                    ?.optString("videoId", "") ?: ""
            }
            
            if (videoId.isEmpty()) {
                com.amurayada.music.utils.AuraLogger.w("ParseMusicListItem", "No videoId found for: $title")
                return null
            }
            
            // Thumbnail
            val thumbnails = renderer.optJSONObject("thumbnail")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            
            var thumbnailUrl = ""
            if (thumbnails != null && thumbnails.length() > 0) {
                // Get the last thumbnail (usually highest res)
                var url = thumbnails.optJSONObject(thumbnails.length() - 1)?.optString("url")
                // Force high resolution
                if (url != null) {
                    url = url.replace(Regex("=[whs]\\d+(-[wh]\\d+)*"), "=w540-h540")
                    url = url.replace(Regex("/[whs]\\d+(-[wh]\\d+)*/"), "/s540/")
                    thumbnailUrl = url
                }
            }
            
            var extractedArtist = artistName
            var extractedAlbum = "YouTube Music"
            
            // Try to extract Artist/Album from second column
            if (flexColumns.length() > 1) {
                val secondColumnRuns = flexColumns.optJSONObject(1)
                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                    ?.optJSONObject("text")?.optJSONArray("runs")
                
                if (secondColumnRuns != null) {
                    for (k in 0 until secondColumnRuns.length()) {
                        val run = secondColumnRuns.optJSONObject(k)
                        val text = run?.optString("text") ?: continue
                        
                        val browseId = run.optJSONObject("navigationEndpoint")
                            ?.optJSONObject("browseEndpoint")?.optString("browseId", "") ?: ""
                        
                        if (browseId.startsWith("UC")) {
                            // If we have a generic artist name, override it. 
                            // Or if we prioritize the specific artist for this song.
                            if (extractedArtist == "Various Artists" || extractedArtist == "Unknown" || true) {
                                extractedArtist = text
                            }
                        } else if (browseId.startsWith("MPRE") || browseId.startsWith("OLAK")) {
                            extractedAlbum = text
                        } else if (extractedArtist == "Various Artists" && k == 0 && text != " • ") {
                             // Fallback: First text element often artist if no browseId available
                             extractedArtist = text
                        }
                    }
                }
            }

            return Song(
                id = videoId.hashCode().toLong(),
                title = title,
                artist = extractedArtist,
                album = extractedAlbum,
                duration = 0L,
                albumArtUri = if (thumbnailUrl.isNotEmpty()) android.net.Uri.parse(thumbnailUrl) else null,
                path = "https://music.youtube.com/watch?v=$videoId",
                dateAdded = System.currentTimeMillis(),
                albumId = 0
            )
        } catch (e: Exception) {
            return null
        }
    }
    
    fun parseMusicTwoRowItem(renderer: org.json.JSONObject, artistName: String): Album? {
        try {
            // Title
            val title = renderer.optJSONObject("title")
                ?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: return null
            
            // Browse ID (album ID) - with proper empty handling
            // Browse ID (album ID) or Watch ID (Playlist/Mix)
            val navEndpoint = renderer.optJSONObject("navigationEndpoint")
            var browseId = navEndpoint?.optJSONObject("browseEndpoint")?.optString("browseId", "") ?: ""
            var isPlaylistOrMix = false
            
            if (browseId.isEmpty()) {
                // Try watchEndpoint for Mixes/Radios
                val watchEndpoint = navEndpoint?.optJSONObject("watchEndpoint")
                if (watchEndpoint != null) {
                    val playlistId = watchEndpoint.optString("playlistId")
                    if (playlistId.isNotEmpty()) {
                        browseId = playlistId // Treat playlist ID as browse ID for our purposes
                        isPlaylistOrMix = true
                    }
                }
            }
            
            if (browseId.isEmpty()) {
                // com.amurayada.music.utils.AuraLogger.w("ParseTwoRowItem", "No browseId found for album: $title")
                return null
            }
            
            // Thumbnail
            val thumbnails = renderer.optJSONObject("thumbnailRenderer")
                ?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
            
            var thumbnailUrl = ""
            if (thumbnails != null && thumbnails.length() > 0) {
                // Get the last thumbnail (usually highest res)
                var url = thumbnails.optJSONObject(thumbnails.length() - 1)?.optString("url")
                // Force high resolution by replacing dimensions
                if (url != null) {
                    url = url.replace(Regex("=[whs]\\d+(-[wh]\\d+)*"), "=w540-h540")
                    url = url.replace(Regex("/[whs]\\d+(-[wh]\\d+)*/"), "/s540/")
                    thumbnailUrl = url
                }
            }
            
            // Parse subtitle for year, song count, and ARTIST
            var year = 0
            var songCount = 0
            var extractedArtist = artistName
            
            val subtitleRuns = renderer.optJSONObject("subtitle")?.optJSONArray("runs")
            
            if (subtitleRuns != null) {
                for (i in 0 until subtitleRuns.length()) {
                    val run = subtitleRuns.optJSONObject(i)
                    val text = run?.optString("text") ?: continue
                    
                    // Check for Artist by Browse ID
                    val runBrowseId = run.optJSONObject("navigationEndpoint")
                        ?.optJSONObject("browseEndpoint")?.optString("browseId", "") ?: ""
                        
                    if (runBrowseId.startsWith("UC")) {
                        extractedArtist = text
                    } else if (extractedArtist == "Unknown" || extractedArtist == "YouTube Music" || extractedArtist == "Various Artists") {
                         // Heuristic: If we don't have a specific artist yet, pick the first text that isn't a separator or metadata
                         if (text != " • " && !text.matches(Regex("\\d{4}")) && !text.contains("song") && !text.contains("cancion") && !text.contains("visitas") && !text.contains("views")) {
                             // Avoid "Album", "Single", "EP" if possible, but often they are listed.
                             // Usually "Artist • Year". 
                             if (i == 0 || (i == 2 && (subtitleRuns.optJSONObject(0)?.optString("text")?.contains("Album") == true))) {
                                  extractedArtist = text
                             } else if (extractedArtist == "Unknown" && i == 0) {
                                  // Fallback: First item is often the artist (e.g. "Bad Bunny • 2023")
                                  extractedArtist = text
                             }
                         }
                    }
                    
                    // Year (4 digits)
                    if (text.matches(Regex("\\d{4}"))) {
                        year = text.toIntOrNull() ?: 0
                    }
                    
                    // Song count (e.g. "12 songs" or "12 canciones")
                    if (text.contains("song") || text.contains("canción") || text.contains("canciones")) {
                        songCount = text.replace(Regex("[^0-9]"), "").toIntOrNull() ?: 0
                    }
                }
            }
            
            return Album(
                id = browseId.hashCode().toLong(),
                name = title,
                artist = extractedArtist,
                artworkUri = if (thumbnailUrl.isNotEmpty()) android.net.Uri.parse(thumbnailUrl) else null,
                year = year,
                songCount = songCount,
                path = if (isPlaylistOrMix) "https://music.youtube.com/playlist?list=$browseId" else "https://music.youtube.com/browse/$browseId"
            )
        } catch (e: Exception) {
            return null
        }
    }

    fun parseYouTubeMusicAlbumResponse(response: String): List<Song> {
        val songs = mutableListOf<Song>()
        
        try {
            val json = org.json.JSONObject(response)
            
            // 1. Find Header (recursively)
            var albumName = "Unknown Album"
            var albumArtist = "Unknown Artist"
            var albumThumbnail: String? = null
            
            val header = SearchJsonHelpers.findJSONObject(json, "musicDetailHeaderRenderer") ?: SearchJsonHelpers.findJSONObject(json, "musicResponsiveHeaderRenderer")
            
            if (header != null) {
                // Title
                albumName = header.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: albumName
                
                // Artist - Check straplineTextOne FIRST (where artists usually are for albums)
                val straplineRuns = header.optJSONObject("straplineTextOne")?.optJSONArray("runs")
                val subtitleRuns = header.optJSONObject("subtitle")?.optJSONArray("runs")
                
                // Priority 1: straplineTextOne with UC endpoint
                if (straplineRuns != null) {
                    for (i in 0 until straplineRuns.length()) {
                        val run = straplineRuns.optJSONObject(i)
                        val browseId = run?.optJSONObject("navigationEndpoint")
                            ?.optJSONObject("browseEndpoint")
                            ?.optString("browseId", "") ?: ""
                        if (browseId.startsWith("UC")) {
                            albumArtist = run?.optString("text") ?: albumArtist
                            com.amurayada.music.utils.AuraLogger.d("AlbumParse", "Found artist in strapline: $albumArtist")
                            break
                        }
                    }
                }
                
                // Priority 2: subtitle with UC endpoint
                if (albumArtist == "Unknown Artist" && subtitleRuns != null) {
                    for (i in 0 until subtitleRuns.length()) {
                        val run = subtitleRuns.optJSONObject(i)
                        val browseId = run?.optJSONObject("navigationEndpoint")
                            ?.optJSONObject("browseEndpoint")
                            ?.optString("browseId", "") ?: ""
                        if (browseId.startsWith("UC")) {
                            albumArtist = run?.optString("text") ?: albumArtist
                            com.amurayada.music.utils.AuraLogger.d("AlbumParse", "Found artist in subtitle: $albumArtist")
                            break
                        }
                    }
                }
                
                // Fallback: First non-type text from strapline or subtitle
                if (albumArtist == "Unknown Artist") {
                    val allRuns = (straplineRuns ?: subtitleRuns)
                    if (allRuns != null) {
                        for (i in 0 until allRuns.length()) {
                            val text = allRuns.optJSONObject(i)?.optString("text") ?: ""
                            if (text.isNotBlank() && 
                                !text.matches(Regex("^\\d{4}$")) &&
                                !text.contains("Album", ignoreCase = true) && 
                                !text.contains("Álbum", ignoreCase = true) &&
                                !text.contains("Single", ignoreCase = true) && 
                                !text.contains("Sencillo", ignoreCase = true) &&
                                !text.contains("EP", ignoreCase = true) &&
                                text != " • ") {
                                albumArtist = text
                                com.amurayada.music.utils.AuraLogger.d("AlbumParse", "Found artist via fallback: $albumArtist")
                                break
                            }
                        }
                    }
                }
                
                // Thumbnail
                val thumbnails = header.optJSONObject("thumbnail")?.optJSONObject("croppedSquareThumbnailRenderer")
                    ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails") 
                    ?: header.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
                    ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                
                if (thumbnails != null && thumbnails.length() > 0) {
                    // Get the last thumbnail (usually highest res)
                    var url = thumbnails.optJSONObject(thumbnails.length() - 1)?.optString("url")
                    // Force high resolution by replacing dimensions
                    if (url != null) {
                        // Replace any size param like =w120-h120, =s540, =w540-h540, etc. with =s1200 (max res square)
                        url = url.replace(Regex("=[whs]\\d+(-[wh]\\d+)*"), "=w540-h540")
                        // Also handle cases where it might be /s120/ path segment
                        url = url.replace(Regex("/[whs]\\d+(-[wh]\\d+)*/"), "/s540/")
                        albumThumbnail = url
                    }
                }
            }
            
            com.amurayada.music.utils.AuraLogger.d("SearchRepository", "Parsed album: $albumName by $albumArtist")
            
            // 2. Find Tracks (recursively find all musicResponsiveListItemRenderer)
            val trackItems = SearchJsonHelpers.findAllJSONObjects(json, "musicResponsiveListItemRenderer")
            
            for (item in trackItems) {
                // Check if it's a song (has videoId)
                val playlistItemData = item.optJSONObject("playlistItemData")
                val videoId = playlistItemData?.optString("videoId")
                
                // Some items might be headers or other things, ensure it has a videoId
                if (videoId != null && videoId.isNotEmpty()) {
                    val flexColumns = item.optJSONArray("flexColumns")
                    if (flexColumns != null && flexColumns.length() > 0) {
                        // Title from first column
                        val title = flexColumns.optJSONObject(0)
                            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                            ?.optJSONObject("text")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                        
                        if (title != null) {
                            // Duration
                            val duration = item.optJSONArray("fixedColumns")?.optJSONObject(0)
                                ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
                                ?.optJSONObject("text")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                            val durationMs = SearchJsonHelpers.parseDuration(duration ?: "0:00")
                            
                            // Artist for this track (might differ from album artist)
                            var trackArtist = albumArtist
                            if (flexColumns.length() > 1) {
                                val secondaryText = flexColumns.optJSONObject(1)
                                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                    ?.optJSONObject("text")?.optJSONArray("runs")
                                
                                if (secondaryText != null) {
                                    var foundTrackArtist = false
                                    // 1. Try endpoint
                                    for (k in 0 until secondaryText.length()) {
                                        val run = secondaryText.optJSONObject(k)
                                        val endpoint = run?.optJSONObject("navigationEndpoint")
                                        if (endpoint?.optJSONObject("browseEndpoint")?.optString("browseId")?.startsWith("UC") == true) {
                                            trackArtist = run.optString("text")
                                            foundTrackArtist = true
                                            break
                                        }
                                    }
                                    // 2. Fallback text scan if different from album artist
                                    if (!foundTrackArtist) {
                                         for (k in 0 until secondaryText.length()) {
                                            val text = secondaryText.optJSONObject(k)?.optString("text") ?: ""
                                            if (text.isNotBlank() && text != " • " && !text.matches(Regex("^\\d{4}$")) && !text.contains(":")) {
                                                // If it's not the album artist, maybe it's a feature?
                                                // Actually, usually secondary text in album view is JUST artist.
                                                // If we didn't find a link, carefully accept text avoiding Year
                                                if (text != albumArtist && text != albumName) {
                                                     trackArtist = text
                                                     break
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Extract per-song thumbnail (important for playlists like "Liked Music")
                            var songThumbnail = albumThumbnail
                            val thumbnailRenderer = item.optJSONObject("thumbnail")
                                ?.optJSONObject("musicThumbnailRenderer")
                                ?.optJSONObject("thumbnail")
                                ?.optJSONArray("thumbnails")
                            
                            if (thumbnailRenderer != null && thumbnailRenderer.length() > 0) {
                                var thumbUrl = thumbnailRenderer.optJSONObject(thumbnailRenderer.length() - 1)?.optString("url")
                                if (thumbUrl != null && thumbUrl.isNotEmpty()) {
                                    // Force high resolution
                                    thumbUrl = thumbUrl.replace(Regex("=[whs]\\d+(-[wh]\\d+)*"), "=w540-h540")
                                    thumbUrl = thumbUrl.replace(Regex("/[whs]\\d+(-[wh]\\d+)*/"), "/s540/")
                                    songThumbnail = thumbUrl
                                }
                            }
                            
                            // Fallback: construct from videoId if no thumbnail found
                            if (songThumbnail == null || songThumbnail.isEmpty()) {
                                songThumbnail = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                            }

                            songs.add(Song(
                                id = videoId.hashCode().toLong(),
                                title = title,
                                artist = trackArtist,
                                album = albumName,
                                duration = durationMs,
                                albumArtUri = android.net.Uri.parse(songThumbnail),
                                path = "https://music.youtube.com/watch?v=$videoId",
                                dateAdded = System.currentTimeMillis(),
                                albumId = 0
                            ))
                        }
                    }
                }
            }
            
            com.amurayada.music.utils.AuraLogger.d("SearchRepository", "Parsed ${songs.size} tracks from album")
            
            // Fail-safe for "Moods" / Categories
            // If we found NO songs, but we see a grid of items (playlists), this is likely a Category page.
            if (songs.isEmpty()) {
                val gridItems = SearchJsonHelpers.findAllJSONObjects(json, "gridRenderer")
                if (gridItems.isNotEmpty()) {
                    com.amurayada.music.utils.AuraLogger.d("SearchRepository", "No songs found but Grid detected. Trying to fetch first playlist from category.")
                    
                    // Try to find the first playlist browse endpoint
                    var firstPlaylistBrowseId: String? = null
                    
                    // Search in the grid items
                    val items = gridItems[0].optJSONArray("items")
                    if (items != null && items.length() > 0) {
                        for (i in 0 until items.length()) {
                            val item = items.optJSONObject(i)
                            // Look for musicTwoRowItemRenderer (Playlist card)
                            val renderer = item.optJSONObject("musicTwoRowItemRenderer") 
                                ?: item.optJSONObject("musicNavigationButtonRenderer") // Sometimes simpler buttons
                            
                            val endpoint = renderer?.optJSONObject("navigationEndpoint") 
                                ?: renderer?.optJSONObject("clickCommand")
                                
                            val browseId = endpoint?.optJSONObject("browseEndpoint")?.optString("browseId")
                            
                            if (!browseId.isNullOrEmpty() && (browseId.startsWith("VL") || browseId.startsWith("PL") || browseId.startsWith("MPRE"))) {
                                firstPlaylistBrowseId = browseId
                                break
                            }
                        }
                    }
                    
                    if (firstPlaylistBrowseId != null) {
                        com.amurayada.music.utils.AuraLogger.d("SearchRepository", "Auto-redirecting to first playlist: $firstPlaylistBrowseId")
                        // Recursive call to fetch the playlist content
                        return parseYouTubeMusicAlbumResponse(
                            YouTubeInnerTubeApi.fetchAlbumRawJson(firstPlaylistBrowseId)
                        )
                    }
                }
            }
            
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.e("SearchRepository", "Error parsing YTM album response", e)
        }
        
        return songs
    }
    
    // Helper to recursively find a JSONObject by key

    fun parseYtmSearchResponse(jsonString: String): List<Any> {
        val results = mutableListOf<Any>()
        try {
            val json = org.json.JSONObject(jsonString)
            
            // Try different paths to find the sectionListRenderer
            var contents = json.optJSONObject("contents")
                ?.optJSONObject("tabbedSearchResultsRenderer")
                ?.optJSONArray("tabs")?.optJSONObject(0)
                ?.optJSONObject("tabRenderer")?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")

            // Fallback for non-tabbed results (common in filtered searches)
            if (contents == null) {
                contents = json.optJSONObject("contents")
                    ?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")
            }
            
            if (contents == null) {
                 // Try single column
                 contents = json.optJSONObject("contents")
                    ?.optJSONObject("singleColumnSearchResultsRenderer")
                    ?.optJSONObject("primaryContents")
                    ?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")
            }

            com.amurayada.music.utils.AuraLogger.d("SearchDump", "JSON Response Length: ${jsonString.length}. Contents found: ${contents != null}")
            
            if (contents != null) {
                for (i in 0 until contents.length()) {
                    val shelf = contents.optJSONObject(i)?.optJSONObject("musicShelfRenderer")
                    val items = shelf?.optJSONArray("contents")
                    
                    if (items != null) {
                        for (j in 0 until items.length()) {
                            val item = items.optJSONObject(j)?.optJSONObject("musicResponsiveListItemRenderer")
                            if (item != null) {
                                val flexColumns = item.optJSONArray("flexColumns")
                                if (flexColumns == null || flexColumns.length() == 0) continue
                                
                                // Title
                                val title = flexColumns.optJSONObject(0)
                                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                    ?.optJSONObject("text")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: continue

                                // Subtitle (Artist, Album, etc.)
                                val subtitleRuns = flexColumns.optJSONObject(1)
                                    ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                                    ?.optJSONObject("text")?.optJSONArray("runs")
                                
                                // Parse Duration from subtitle or fixed columns
                                // Duration usually comes in fixedColumns for songs
                                var durationMs = 0L
                                val fixedColumns = item.optJSONArray("fixedColumns")
                                if (fixedColumns != null && fixedColumns.length() > 0) {
                                    val text = fixedColumns.optJSONObject(0)
                                        ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
                                        ?.optJSONObject("text")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                                    if (text != null) {
                                        durationMs = SearchJsonHelpers.parseDuration(text)
                                    }
                                }
                                
                                val subtitleParts = mutableListOf<String>()
                                var artistName = "Unknown"
                                var albumName = ""
                                var contentType = "unknown" // song, video, artist, album
                                
                                if (subtitleRuns != null) {
                                    for (k in 0 until subtitleRuns.length()) {
                                        val run = subtitleRuns.optJSONObject(k)
                                        val text = run?.optString("text") ?: ""
                                        
                                        if (text != " • " && text.isNotBlank()) {
                                            subtitleParts.add(text)
                                            // Also check subtitle for duration if not found in fixed columns
                                            if (durationMs == 0L && text.contains(":")) {
                                                durationMs = SearchJsonHelpers.parseDuration(text)
                                            }
                                            
                                            // SMART PARSING: Check endpoints to identify Artist vs Album
                                            val browseEndpoint = run?.optJSONObject("navigationEndpoint")
                                                ?.optJSONObject("browseEndpoint")
                                            val browseId = browseEndpoint?.optString("browseId", "") ?: ""
                                            
                                            if (browseId.isNotEmpty()) {
                                                when {
                                                    browseId.startsWith("UC") || browseId.startsWith("F_") -> {
                                                        artistName = text
                                                    }
                                                    browseId.startsWith("MPRE") || browseId.startsWith("OLAK") -> {
                                                        albumName = text
                                                    }
                                                }
                                            } else if (artistName == "Unknown" && !text.contains(":") && text != "Song" && text != "Canción") {
                                                // If no browseId, but it's the first non-metadata part, assume it's artist
                                                val isMetadata = text.equals("Song", true) || text.equals("Canción", true) ||
                                                                text.equals("Video", true) || text.equals("Vídeo", true) ||
                                                                text.contains("views", true) || text.contains("vistas", true)
                                                if (!isMetadata && artistName == "Unknown") {
                                                    artistName = text
                                                }
                                            }
                                        }
                                    }
                                }
    
                                    // Detect content type from subtitle parts
                                    val lowerParts = subtitleParts.map { it.lowercase() }
                                    when {
                                        lowerParts.any { it == "song" || it == "canción" } -> contentType = "song"
                                        lowerParts.any { it == "video" || it == "vídeo" } -> contentType = "video"
                                        lowerParts.any { it == "artist" || it == "artista" } -> contentType = "artist"
                                        lowerParts.any { it == "album" || it == "álbum" || it == "ep" || it == "single" } -> contentType = "album"
                                        lowerParts.any { it == "playlist" || it == "lista" || it == "lista de reproducción" } -> contentType = "playlist"
                                        // Heuristic: If it mentions "views", "vistas", or "visualizaciones", it's likely a video/UGC/Interview
                                        lowerParts.any { it.contains("views") || it.contains("vistas") || it.contains("visualizaciones") } -> contentType = "video"
                                    }
                                
                                    // Identification by Navigation ID (More reliable)
                                    val ids = item.optJSONObject("navigationEndpoint")
                                        ?.optJSONObject("browseEndpoint")?.optString("browseId")
                                    val watchId = item.optJSONObject("playlistItemData")?.optString("videoId")
                                    
                                    if (ids != null) {
                                        if (ids.startsWith("UC")) contentType = "artist"
                                        else if (ids.startsWith("MPRE") || ids.startsWith("OLAK")) contentType = "album"
                                        else if (ids.startsWith("VL") || ids.startsWith("PL")) contentType = "playlist"
                                    }

                                    // Thumbnail
                                    val thumb = item.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
                                        ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                                        ?.let { if (it.length() > 0) it.optJSONObject(it.length() - 1)?.optString("url") else null }
                                    val hqThumb = SearchJsonHelpers.forceHighResThumbnail(thumb)

                                    when (contentType) {
                                        "song" -> {
                                           if (watchId != null && watchId.isNotEmpty()) {
                                               results.add(Song(watchId.hashCode().toLong(), title, artistName, albumName, durationMs, if (hqThumb.isNotEmpty()) android.net.Uri.parse(hqThumb) else null, "https://music.youtube.com/watch?v=$watchId", System.currentTimeMillis(), 0))
                                           }
                                        }
                                        "video" -> {
                                           if (watchId != null && watchId.isNotEmpty()) {
                                               // Treat videos as songs
                                               results.add(Song(watchId.hashCode().toLong(), title, artistName, albumName, durationMs, if (hqThumb.isNotEmpty()) android.net.Uri.parse(hqThumb) else null, "https://music.youtube.com/watch?v=$watchId", System.currentTimeMillis(), 0))
                                           }
                                        }
                                        "artist" -> {
                                             val id = ids ?: item.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId")
                                             if (id != null) {
                                                 // Correct order: path (channel URL), then imageUrl (thumbnail)
                                                 results.add(Artist(id.hashCode().toLong(), title, 0, 0, "https://music.youtube.com/channel/$id", hqThumb))
                                             }
                                        }
                                        "album" -> {
                                            val id = ids ?: item.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId")
                                            if (id != null) {
                                                // Try to reliably get artist name. If we found one in subtitle, use it.
                                                // Subtitle for albums is usually "Album • Artist • Year" or just "Artist"
                                                val finalArtist = if (artistName != "Unknown") artistName else subtitleParts.firstOrNull { it != "Album" && it != "EP" && it != "Single" && !it.matches(Regex("\\d{4}")) } ?: "Unknown"
                                                
                                                results.add(Album(id.hashCode().toLong(), title, finalArtist, if (hqThumb.isNotEmpty()) android.net.Uri.parse(hqThumb) else null, 0, 0, "https://music.youtube.com/browse/$id"))
                                            }
                                        }
                                        "playlist" -> {
                                            val id = ids ?: item.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId")
                                            if (id != null) {
                                                // Parse song count if available (e.g. "50 songs")
                                                val countPart = subtitleParts.find { it.contains("songs") || it.contains("canciones") }
                                                val count = countPart?.filter { it.isDigit() }?.toIntOrNull() ?: 0
                                                val author = if (artistName != "Unknown") artistName else subtitleParts.firstOrNull { !it.contains("song") && !it.contains("cancion") && !it.contains("playlist") } 

                                                results.add(com.amurayada.music.data.model.Playlist(
                                                    id = id.hashCode().toLong(),
                                                    name = title,
                                                    songIds = emptyList(), // No IDs yet
                                                    remoteId = id,
                                                    artworkUri = hqThumb,
                                                    songCount = count,
                                                    author = author
                                                ))
                                            }
                                        }
                                    }
                                    
                                    // Fallback: Parse artist and album from parts if not found via endpoints
                                    // Filter out types, duration, and YEARS to avoid metadata swaps
                                    val filteredParts = subtitleParts.filter { part ->
                                        val lower = part.lowercase()
                                        lower != "song" && lower != "canción" && lower != "video" && lower != "vídeo" &&
                                        lower != "artist" && lower != "artista" && lower != "album" && lower != "álbum" &&
                                        lower != "ep" && lower != "single" &&
                                        !part.contains(":") && // Remove duration
                                        !part.matches(Regex("^\\d{4}$")) && // Remove Year (Critical Fix)
                                        !part.contains("views") && !part.contains("vistas") // Remove views
                                    }
                                    
                                    if (artistName == "Unknown" && filteredParts.isNotEmpty()) {
                                        // Taking first valid part as artist (avoid album if possible)
                                        artistName = filteredParts.firstOrNull { it != albumName && it.isNotBlank() } 
                                            ?: filteredParts[0]
                                    }
                                    if (albumName.isEmpty() && filteredParts.size > 1) {
                                        // Logic: If artistName was found via endpoint, check if filteredParts has it.
                                        // If filteredParts[0] == artistName, then album is [1].
                                        // If filteredParts[0] != artistName, it's ambiguous, but usually [0] is artist.
                                        
                                        if (filteredParts[0] != artistName) {
                                            // Weird case. Respect endpoint-found artist. 
                                            // Assume [0] might be album if artist was extracted but not present here (impossible)
                                            // Just assign [1] to album if [0] is artist
                                            albumName = filteredParts[0] 
                                        } else {
                                            albumName = filteredParts[1]
                                        }
                                    }
                                    
                                    // ID - Check multiple locations for videoId
                                val playlistItemData = item.optJSONObject("playlistItemData")
                                var videoId = playlistItemData?.optString("videoId")
                                
                                // Fallback 1: watchEndpoint in overlay (common for songs)
                                if (videoId.isNullOrEmpty()) {
                                    videoId = item.optJSONObject("overlay")
                                        ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                                        ?.optJSONObject("content")
                                        ?.optJSONObject("musicPlayButtonRenderer")
                                        ?.optJSONObject("playNavigationEndpoint")
                                        ?.optJSONObject("watchEndpoint")
                                        ?.optString("videoId")
                                }
                                
                                // Fallback 2: Direct navigationEndpoint with watchEndpoint
                                if (videoId.isNullOrEmpty()) {
                                    videoId = item.optJSONObject("navigationEndpoint")
                                        ?.optJSONObject("watchEndpoint")
                                        ?.optString("videoId")
                                }
                                
                                val navigationEndpoint = item.optJSONObject("navigationEndpoint")
                                val browseId = navigationEndpoint?.optJSONObject("browseEndpoint")?.optString("browseId")
                                
                                // Thumbnail
                                val thumbnails = item.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
                                    ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                                
                                var thumbnail = ""
                                if (thumbnails != null && thumbnails.length() > 0) {
                                    thumbnail = thumbnails.optJSONObject(thumbnails.length() - 1)?.optString("url") ?: ""
                                    thumbnail = SearchJsonHelpers.forceHighResThumbnail(thumbnail)
                                }

                                if (videoId != null && videoId.isNotEmpty()) {
                                    // FILTER VIDEOS: Relaxed Logic
                                    // Previously we skipped all videos, but this hides results for queries like "Live" or specific versions
                                    // Now we only skip if duration is > 20 mins (Interviews)
                                    // But try to prioritize SONGS if possible.
                                    // The main offender for "junk" is interviews.
                                    
                                    // DURATION FILTER: Discard items > 20 minutes (1,200,000ms)
                                    // This kills 90-minute interviews/concerts
                                    val MAX_SONG_DURATION_MS = 20 * 60 * 1000L
                                    if (durationMs > MAX_SONG_DURATION_MS) {
                                        com.amurayada.music.utils.AuraLogger.d("SearchParse", "Skipping LONG ITEM ($durationMs ms): $title")
                                        continue
                                    }
                                    
                                    results.add(Song(
                                        id = videoId.hashCode().toLong(),
                                        title = title,
                                        artist = artistName,
                                        album = if (albumName.isNotEmpty()) albumName else "YouTube Music",
                                        duration = durationMs,
                                        albumArtUri = if (thumbnail.isNotEmpty()) Uri.parse(thumbnail) else null,
                                        path = "https://music.youtube.com/watch?v=$videoId",
                                        dateAdded = System.currentTimeMillis(),
                                        albumId = 0
                                    ))
                                } else if (browseId != null) {
                                    // Artist detection - STRICT
                                    // Must explicitly say "Artist" OR have "Subscribers" count
                                    // Just starting with "UC" is not enough (that includes random user channels)
                                    val isVerifiedArtist = contentType == "artist" || 
                                           subtitleParts.any { it.lowercase().contains("subscribers") || it.lowercase().contains("suscriptores") }

                                    if (isVerifiedArtist) {
                                        results.add(Artist(
                                            id = browseId.hashCode().toLong(),
                                            name = title,
                                            albumCount = 0,
                                            songCount = 0,
                                            path = "https://music.youtube.com/channel/$browseId",
                                            imageUrl = if (thumbnail.isNotEmpty()) thumbnail else null
                                        ))
                                    } else if (browseId.startsWith("MPREb_") || browseId.startsWith("OLAK5uy_") || contentType == "album") {
                                        // Album
                                        results.add(Album(
                                            id = browseId.hashCode().toLong(),
                                            name = title,
                                            artist = artistName,
                                            artworkUri = if (thumbnail.isNotEmpty()) android.net.Uri.parse(thumbnail) else null,
                                            year = 0,
                                            songCount = 0,
                                            path = "https://music.youtube.com/browse/$browseId"
                                        ))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.w("SearchRepositoryImpl", e.message ?: "Error inesperado", e)
        }
        return results
    }

}