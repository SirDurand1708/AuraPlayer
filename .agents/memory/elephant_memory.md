# Elephant Memory — AuraPlayer

- **last_verified_commit:** `315dba4` (`v3.1.0`, `versionCode = 510`)
- **last_updated:** `2026-12-26`
- **branch:** `main`
- **latest_release:** `v3.2.0` (`versionCode = 520`) — Motor Paralelo DASH para Videos Largos (video + audio en paralelo + DashMuxer entrelazado sin recodificar + chunks adaptativos 2–16 MB + renovación de URL 403/410)

## Invariantes Arquitectónicos
- `:domain` permanece Kotlin puro (sin imports `android.*`).
- `FastParallelDownloader` usa un `Dispatcher` OkHttp dedicado (`maxRequests = 32`, `maxRequestsPerHost = 12`), chunks adaptativos (`2/4/8/16 MB`), omite `Accept-Encoding` manual, valida `Content-Range` en respuestas `206`, falla rápido en `RangeNotSupportedException` / `ENOSPC`, reintenta `429/5xx` y renueva URLs expiradas (`403/410`) con `Mutex` + `refreshGeneration`.
- `DashMuxer` entrelaza muestras de video y audio por `sampleTime` con `MediaMuxer` sin alterar/clampar PTS de B-frames, exige `videoSamples > 0 && audioSamples > 0`, y respalda con `libffmpeg.so -c copy` (sin `-movflags +faststart` y con cancelación inmediata vía `Job.invokeOnCompletion`).
- `UniversalDownloadEngine` descarga video y audio DASH en paralelo (incluyendo YouTube `MP4_MAX`), valida espacio libre real estimado (`2 * (video + audio) + 128 MB`), borra pistas temporales antes de exportar y desaloja `extractedInfoCache` si el muxing falla.
- `YtDlpRequestBuilder` mantiene el fallback `yt-dlp + aria2c` con `-k 4M --min-split-size=4M` y `4` (concurrente) / `8` (individual) conexiones.
- `Playlist.kt` soporta jerarquía de 1 nivel (`isFolder`, `parentId`) y referencias opcionales `songRefs: List<PlaylistSongRef>` para re-emparejamiento automático tras reinstalación o cambio de IDs de MediaStore.
- `PlaylistBackupCodec` (JVM puro con Gson) serializa `v2` (`{ version: 2, updatedAt, playlists }`) y decodifica tanto `v2` como `v1` (array plano).
- `PlaylistBackupManager` realiza doble respaldo:
  1. Carpeta SAF persistida (`aura_playlists_backup.json`, `"wt"` truncado seguro con recreación si falla).
  2. Espejo MediaStore `Documents/AuraPlayer/Backups/playlists.json` (recuerda `mediastore_backup_uri` en `SharedPreferences("aura_playlist_backup_prefs")` para evitar bucles `playlists (1).json` tras reinstalar).
  3. Orden de lectura: SAF -> `Documents/AuraPlayer/Backups/` -> `Documents/OmniVault/Backups/` (legado), descartando backups vacíos o corruptos.
- `PlaylistRepository` usa `_playlists.update { ... }` atómico, `pruneMissing = false` en el `LaunchedEffect` automático de `MainAppScaffold.kt` (enriquece `songRefs` y remapea sin borrar canciones en escaneos parciales), y solo restaura desde backup externo en `loadPlaylists()` si `playlists.json` local no existe, está en blanco o está corrupto.
- La barra de selección múltiple de Canciones (`LarkSongsContent.kt`) vive fijada fuera del `LazyColumn` en un `Column` superior, sin solapamiento con `AuraFastScroller`.
