# Elephant Memory — AuraPlayer

- **last_verified_commit:** `69395cb` (`v3.0.3`, `versionCode = 503`)
- **last_updated:** `2026-12-24`
- **branch:** `main`
- **pending_local_feature:** Blindaje de respaldo de playlists, carpetas y subplaylists (`v2` + SAF + MediaStore, listo para `v3.0.4` si el usuario decide publicarlo)

## Invariantes Arquitectónicos
- `:domain` permanece Kotlin puro (sin imports `android.*`).
- `Playlist.kt` soporta jerarquía de 1 nivel (`isFolder`, `parentId`) y referencias opcionales `songRefs: List<PlaylistSongRef>` para re-emparejamiento automático tras reinstalación o cambio de IDs de MediaStore.
- `PlaylistBackupCodec` (JVM puro con Gson) serializa `v2` (`{ version: 2, updatedAt, playlists }`) y decodifica tanto `v2` como `v1` (array plano).
- `PlaylistBackupManager` realiza doble respaldo:
  1. Carpeta SAF persistida (`aura_playlists_backup.json`, `"wt"` truncado seguro con recreación si falla).
  2. Espejo MediaStore `Documents/AuraPlayer/Backups/playlists.json` (recuerda `mediastore_backup_uri` en `SharedPreferences("aura_playlist_backup_prefs")` para evitar bucles `playlists (1).json` tras reinstalar).
  3. Orden de lectura: SAF -> `Documents/AuraPlayer/Backups/` -> `Documents/OmniVault/Backups/` (legado), descartando backups vacíos o corruptos.
- `PlaylistRepository` usa `_playlists.update { ... }` atómico, `pruneMissing = false` en el `LaunchedEffect` automático de `MainAppScaffold.kt` (enriquece `songRefs` y remapea sin borrar canciones en escaneos parciales), y solo restaura desde backup externo en `loadPlaylists()` si `playlists.json` local no existe, está en blanco o está corrupto.
- La barra de selección múltiple de Canciones (`LarkSongsContent.kt`) vive fijada fuera del `LazyColumn` en un `Column` superior, sin solapamiento con `AuraFastScroller`.
