# Elephant Memory — AuraPlayer

- **last_verified_commit:** `21ed1d0` (`v3.2.1`, `versionCode = 521`)
- **last_updated:** `2026-12-27`
- **branch:** `main`
- **latest_release:** `v3.2.2` (`versionCode = 522`) — Zero-Copy MediaStore Muxing + FileUtils.copy + Pool HTTP/1.1 10× (8 MiB rolling chunks)

## Invariantes Arquitectónicos
- `:domain` permanece Kotlin puro (sin imports `android.*`).
- `FastParallelDownloader` fuerza `Protocol.HTTP_1_1`, `followSslRedirects(false)` y `ConnectionPool(20, 5m)` para sockets TCP reales en paralelo; usa cola rodante de bloques de `8 MiB`, workers adaptativos (`computeRecommendedVideoConnections`: `4` concurrente / `6` <50 MB / `8` 50–199 MB / `10` >=200 MB), `RollingSpeedTracker` (EMA), omite `Accept-Encoding` manual, exige y valida `Content-Range` (prefijo + tamaño total), falla rápido en `RangeNotSupportedException` / `ENOSPC`, reintenta `429/5xx`, cancela hermanos ante error fatal y renueva URLs expiradas (`403/410`) con `Mutex` + `refreshGeneration`.
- `DashMuxer` entrelaza muestras por `sampleTime` con `MediaMuxer` (soportando `muxToFileDescriptor` zero-copy en API 26+ y `HEVC` desde API 26+), omite `muxer.stop()` ante error/cancelación, exige `videoSamples > 0 && audioSamples > 0`, y respalda con `libffmpeg.so -c copy` (`AtomicReference<Process?>`, `skipNativeMuxer = true` tras fallo zero-copy, sin `-movflags +faststart`).
- `MediaExportHelper` gestiona destinos `IS_PENDING = 1` con `ParcelFileDescriptor` (`finalizePendingTarget` devuelve `Boolean` tras `update() > 0`), cierra `pfd` antes de `IS_PENDING = 0`, usa `Os.fstat` + `statSize`, borra `IS_PENDING` en `finally` si `!finalized`, usa `FileUtils.copy` con fallback buffered de 1 MB en API 29+ y propaga `CancellationException`.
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
