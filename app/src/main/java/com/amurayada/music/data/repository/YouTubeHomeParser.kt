package com.amurayada.music.data.repository

import android.net.Uri
import com.amurayada.music.data.model.Album
import com.amurayada.music.data.model.Artist
import com.amurayada.music.data.model.Song
import com.amurayada.music.data.youtube.YouTubeMusicClient

/**
 * Parser dedicado de secciones Home, carruseles y grillas de YouTube Music.
 */
internal object YouTubeHomeParser {
    /**
     * Robust Parser adapted from SimpMusic logic
     */
    fun parseHomeResponseRobust(response: String): Pair<List<HomeSection>, String?> {
        val sections = mutableListOf<HomeSection>()
        var continuationToken: String? = null
        
        try {
            val json = org.json.JSONObject(response)
            
             // Update Visitor Data
            val newVisitorData = json.optJSONObject("responseContext")?.optString("visitorData")
            if (!newVisitorData.isNullOrEmpty()) {
                YouTubeMusicClient.visitorData = newVisitorData
            }

            // Locate Section List
            var sectionListRenderer = json.optJSONObject("contents")
                ?.optJSONObject("singleColumnBrowseResultsRenderer")
                ?.optJSONArray("tabs")?.optJSONObject(0)
                ?.optJSONObject("tabRenderer")?.optJSONObject("content")
                ?.optJSONObject("sectionListRenderer")
                
            // If checking continuation response
            if (sectionListRenderer == null) {
                sectionListRenderer = json.optJSONObject("continuationContents")
                    ?.optJSONObject("sectionListContinuation")
            }
            
            if (sectionListRenderer != null) {
                // Extract Continuations
                val continuations = sectionListRenderer.optJSONArray("continuations")
                if (continuations != null && continuations.length() > 0) {
                    continuationToken = continuations.optJSONObject(0)
                        ?.optJSONObject("nextContinuationData")?.optString("continuation")
                }
                
                // Parse Sections
                val contents = sectionListRenderer.optJSONArray("contents")
                if (contents != null) {
                    for (i in 0 until contents.length()) {
                        val item = contents.optJSONObject(i)
                        
                        // 1. Music Carousel Shelf (Horizontal Scroll)
                        val carousel = item.optJSONObject("musicCarouselShelfRenderer") 
                            ?: item.optJSONObject("musicImmersiveCarouselShelfRenderer")
                        
                        if (carousel != null) {
                            val section = parseCarouselShelf(carousel)
                            if (section != null) sections.add(section)
                        }
                        
                        // 2. Music Grid (Quick Picks often appears here)
                        val grid = item.optJSONObject("gridRenderer")
                        if (grid != null) {
                             val section = parseGridShelf(grid)
                             if (section != null) sections.add(section)
                        }
                        
                        // 2. Music Description Shelf (Text blocks, e.g. "Welcome")
                        // Ignored for now as we want playable content
                        
                        // 3. Music Playlist Shelf (Vertical lists often found in Charts)
                         // SimpMusic treats these as large items. We might skip or flatten.
                    }
                }
            }
            
        } catch (e: Exception) {
            com.amurayada.music.utils.AuraLogger.w("SearchRepositoryImpl", e.message ?: "Error inesperado", e)
        }
        
        return Pair(sections, continuationToken)
    }




    private fun parseGridShelf(renderer: org.json.JSONObject): HomeSection? {
        try {
            val header = renderer.optJSONObject("header")?.optJSONObject("gridHeaderRenderer")
            val title = header?.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: ""
            
            // Moods Categories might not have a header title in the renderer itself if it's the only thing?
            // Usually they do.
            
            val items = renderer.optJSONArray("items") ?: return null
            val albums = mutableListOf<Album>()
            
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i)
                val musicTwoRowItemRenderer = item?.optJSONObject("musicTwoRowItemRenderer")
                
                if (musicTwoRowItemRenderer != null) {
                    // Start: Optimized Check for Navigation Endpoint (Categories vs Albums)
                    // Categories navigate to 'browseEndpoint' with 'params'.
                    // We treat them as Albums for now (they will open as AlbumDetailOnline -> which processes URL).
                    // If URL is category, getAlbumDetails might fail or return songs.
                    // Ideally we should have Category Card.
                    // But using Album Card is fine for now.
                    
                    val album = YouTubeArtistAlbumParser.parseMusicTwoRowItem(musicTwoRowItemRenderer, "YouTube Music")
                    if (album != null) {
                        albums.add(album)
                    }
                }
                // Handle musicNavigationButtonRenderer (often in Moods)
                val navButton = item?.optJSONObject("musicNavigationButtonRenderer")
                if (navButton != null) {
                    val buttonText = navButton.optJSONObject("buttonText")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: ""
                     // This is heavily mood specific. 
                     // Color? Solid color usually.
                     // Making a fake album for it is hacky but consistent with UI.
                     val browseId = navButton.optJSONObject("clickCommand")?.optJSONObject("browseEndpoint")?.optString("browseId", "") ?: ""
                     val params = navButton.optJSONObject("clickCommand")?.optJSONObject("browseEndpoint")?.optString("params", "") ?: ""
                     
                     // Construct a special URL to trigger Mood fetch if clicked?
                     // Or just ignore "Moods" buttons if we can't render them separately.
                     // User asked for "Moods".
                     // Extract thumbnail if available
                     var categoryArtwork: String? = null
                     
                     // Try to get thumbnail from buttonText runs or from nested thumbnail
                     val thumbnailsArray = navButton.optJSONObject("thumbnail")
                         ?.optJSONObject("musicThumbnailRenderer")
                         ?.optJSONObject("thumbnail")
                         ?.optJSONArray("thumbnails")
                     
                     if (thumbnailsArray != null && thumbnailsArray.length() > 0) {
                         var url = thumbnailsArray.optJSONObject(thumbnailsArray.length() - 1)?.optString("url")
                         if (url != null && url.isNotEmpty()) {
                             // Force high resolution
                             url = url.replace(Regex("=[whs]\\d+(-[wh]\\d+)*"), "=w540-h540")
                             categoryArtwork = url
                         }
                     }
                     
                     // Categories use placeholder if no thumbnail (Moods removed from Home)
                     
                     if (buttonText.isNotEmpty() && browseId.isNotEmpty()) {
                          albums.add(Album(
                              id = browseId.hashCode().toLong(),
                              name = buttonText,
                              artist = "Category",
                              artworkUri = if (categoryArtwork != null) android.net.Uri.parse(categoryArtwork) else null,
                              path = "https://music.youtube.com/browse/$browseId" + (if(params.isNotEmpty()) "?params=$params" else "")
                          ))
                     }
                }
            }
            
            if (albums.isEmpty()) return null
            
            // If title is empty, maybe use "Categorías"
            val finalTitle = if (title.isEmpty()) "Categorías" else title
            
            return HomeSection(finalTitle, emptyList(), albums, emptyList())
            
        } catch (e: Exception) {
            return null
        }
    }

    private fun parseCarouselShelf(renderer: org.json.JSONObject): HomeSection? {
        try {
            // Get Header Title
            val header = renderer.optJSONObject("header")?.optJSONObject("musicCarouselShelfBasicHeaderRenderer") 
                        ?: renderer.optJSONObject("header")?.optJSONObject("musicImmersiveHeaderRenderer") // Fallback for immersive
            
            val title = header?.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") 
                ?: renderer.optJSONObject("header")?.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text")
                ?: ""
            
            if (title.isEmpty()) return null

            val contents = renderer.optJSONArray("contents") ?: return null
            
            val songs = mutableListOf<Song>()
            val albums = mutableListOf<Album>()
            val artists = mutableListOf<Artist>()
            
            for (i in 0 until contents.length()) {
                val item = contents.optJSONObject(i)
                
                // Songs / Videos / Artists (in list format)
                val listItemRenderer = item?.optJSONObject("musicResponsiveListItemRenderer")
                if (listItemRenderer != null) {
                    // Check if it's an artist by navigation endpoint
                    val navEndpoint = listItemRenderer.optJSONObject("navigationEndpoint")
                    val browseId = navEndpoint?.optJSONObject("browseEndpoint")?.optString("browseId", "") ?: ""
                    
                    if (browseId.startsWith("UC")) {
                        // It's an artist!
                        // We need to parse artist from list item renderer
                        // Reuse existing Song/Artist parsers or ad-hoc?
                        // Let's do ad-hoc extraction for Home Artist List Item
                        val name = listItemRenderer.optJSONArray("flexColumns")?.optJSONObject(0)
                            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                            ?.optJSONObject("text")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: "Unknown"
                            
                        val thumb = listItemRenderer.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
                            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                            ?.let { if (it.length() > 0) it.optJSONObject(it.length() - 1)?.optString("url") else null }
                            
                        artists.add(Artist(browseId.hashCode().toLong(), name, 0, 0, "https://music.youtube.com/channel/$browseId", thumb))
                    } else {
                        // It's a song/video
                        val song = YouTubeArtistAlbumParser.parseMusicListItem(listItemRenderer, "Various Artists")
                        if (song != null) songs.add(song)
                    }
                }
                
                // Albums / Playlists / Artists (in card format)
                val twoRowRenderer = item?.optJSONObject("musicTwoRowItemRenderer")
                if (twoRowRenderer != null) {
                     val navEndpoint = twoRowRenderer.optJSONObject("navigationEndpoint")
                     val browseId = navEndpoint?.optJSONObject("browseEndpoint")?.optString("browseId", "") ?: ""
                     
                     if (browseId.startsWith("UC")) {
                         // It's an Artist Card
                         val title = twoRowRenderer.optJSONObject("title")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text") ?: "Unknown"
                         val thumb = twoRowRenderer.optJSONObject("thumbnailRenderer")?.optJSONObject("musicThumbnailRenderer")
                             ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                             ?.let { if (it.length() > 0) it.optJSONObject(it.length() - 1)?.optString("url") else null }
                             
                         artists.add(Artist(browseId.hashCode().toLong(), title, 0, 0, "https://music.youtube.com/channel/$browseId", thumb))
                     } else {
                         // Album / Playlist
                         val album = YouTubeArtistAlbumParser.parseMusicTwoRowItem(twoRowRenderer, "Unknown")
                         if (album != null) {
                             albums.add(album)
                         }
                     }
                }
            }
            
            if (songs.isEmpty() && albums.isEmpty() && artists.isEmpty()) return null
            
            return HomeSection(title, songs, albums, artists)
            
        } catch (e: Exception) {
            return null
        }
    }
    
}