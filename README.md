# Aura Player (Android)

Reproductor de música y descargador multimedia nativo para Android construido con **Kotlin**, **Jetpack Compose** y **Media3 ExoPlayer**.

## Características principales
- Reproductor nativo con soporte de **Android Auto** (`MediaLibraryService`), crossfade, ecualizador multibanda y **Super Volumen (hasta 300%)**.
- Letras sincronizadas (`.lrc`), modo inmersivo, cola reordenable con drag-and-drop y **Fast Scroller** lateral.
- Gestor de playlists locales, carpetas, álbumes, artistas y reproductor de video integrado con gestos.
- Descargas en segundo plano (`yt-dlp` + `FFmpeg` + `Aria2c`) y actualización automática por arquitectura (`arm64-v8a` / `armeabi-v7a` / `universal`).

## Compilación local
```powershell
.\gradlew.bat compileDebugKotlin testDebugUnitTest
.\gradlew.bat assembleRelease
```
