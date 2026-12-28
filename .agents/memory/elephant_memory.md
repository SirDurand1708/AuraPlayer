# Elephant Memory — AuraPlayer

- **last_verified_commit:** `3f2cffb` (`v3.3.0`, `versionCode = 530`)
- **last_updated:** `2026-12-28`
- **branch:** `main`
- **latest_release:** `v3.4.0` (`versionCode = 540`) — Detalle de Playlist Cinemático OLED (Stitch Opción 2) + Playlists de Videos Ultra-Denso (Stitch Opción 4)

## Invariantes Arquitectónicos
- `:domain` permanece Kotlin puro (sin imports `android.*`).
- `MainActivity` declara `android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|keyboardHidden"` para evitar recreaciones al rotar durante reproducción de video.
- `VideoPlayerScreen` persiste `activeIndex`, `savedPositionMs`, `wasPlaying`, `resizeMode`, `playbackSpeed` e `isLocked` con `rememberSaveable`, restaura posición/velocidad/estado al construir `ExoPlayer` y resetea `savedPositionMs` solo al cambiar realmente de video.
- `LarkPlaylistsContent` usa el diseño **Stitch Opción 4** (Breadcrumb Editorial Ultra-Denso): subencabezado fijado compacto sobre `HorizontalDivider(1.dp)` (resumen + botones circulares Crear/Exportar/Importar/Ordenar en raíz; `← Playlists / Carpeta` + contadores + `▶` + `+` en carpeta) y tarjetas densas (`44.dp`, `padding 12×8dp`).
- `PlaylistDetailScreen` usa el diseño **Stitch Opción 2** (Backdrop Cinemático OLED): `LazyColumn` full-bleed con **exactamente 1** ítem de cabecera (`playlist_hero_header`, invariante `headerItemCount = 1`), portada con gradiente adaptativo oscuro/claro, barra superior flotante medida dinámicamente (`onSizeChanged` para evitar solapamiento con hero/`AuraFastScroller`/auto-scroll de drag), `selectedIds: Set<Long>` keyed por `playlist.id` y podado ante cambios, `uniqueSongs = distinctBy { it.id }`, `draggingIndex` reseteado si `canDragGlobally` cambia, `palette.danger`/`onAccent`/`textSecondary` y `navigationBarsPadding()`/`displayCutoutPadding()`.
- `VideosPlaylistsSection` usa el diseño **Stitch Opción 4** (Breadcrumb Editorial Ultra-Denso): subencabezado fijado en raíz (`X playlist(s) · Y video(s)` + `+` circular) y breadcrumb `← Playlists / Nombre` con `▶` (debounce 500ms) + `✎` en carpeta abierta; deduplica `pl.videoIds` con `.distinct()` y usa `ClipData` + mensaje seguro en `shareVideoItem`.
- `FastParallelDownloader` fuerza `Protocol.HTTP_1_1`, `followSslRedirects(false)` y `ConnectionPool(20, 5m)` para sockets TCP reales en paralelo; usa cola rodante de bloques de `8 MiB`, workers adaptativos (`computeRecommendedVideoConnections`: `4` concurrente / `6` <50 MB / `8` 50–199 MB / `10` >=200 MB), `RollingSpeedTracker` (EMA), omite `Accept-Encoding` manual, exige y valida `Content-Range` (prefijo + tamaño total), falla rápido en `RangeNotSupportedException` / `ENOSPC`, reintenta `429/5xx`, cancela hermanos ante error fatal y renueva URLs expiradas (`403/410`) con `Mutex` + `refreshGeneration`.
- `DashMuxer` prioriza `libffmpeg.so -c copy` en `cacheDir` (`ext4`/`f2fs`, sin FUSE ni ~960k llamadas JNI por muestra), con `-progress pipe:1`, `LD_LIBRARY_PATH` completo (`ffmpeg`/`python`/`aria2c`), `-max_muxing_queue_size 4096` y `AtomicReference<Process?>` para cancelación inmediata; usa `MediaMuxer` entrelazado en `cacheDir` únicamente como respaldo (omitiendo `muxer.stop()` ante error/cancelación, `HEVC` desde API 26+, exigiendo `videoSamples > 0 && audioSamples > 0`).
- `MediaExportHelper` exporta con `FileUtils.copy` a nivel de kernel en API 29+ (con fallback buffered de 1 MiB ante errores OEM/SAF), `finalizePendingTarget` verificando `update() > 0`, limpieza de parciales SAF y propagación de `CancellationException`.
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
