<p align="center">
  <img src="docs/assets/banner.jpg" width="100%" alt="Aura Player Banner" style="border-radius: 14px;" />
</p>

<p align="center">
  <img src="docs/assets/logo.png" width="96" height="96" alt="Aura Player Logo" />
</p>

<h1 align="center">Aura Player</h1>

<p align="center">
  <b>Reproductor de música y descargador multimedia nativo para Android</b><br/>
  Construido con <b>Kotlin</b>, <b>Jetpack Compose</b> y <b>Media3 ExoPlayer</b> • Estética <i>Obsidian &amp; Neon</i>
</p>

<p align="center">
  <a href="https://github.com/SirDurand1708/AuraPlayer/releases/latest">
    <img src="https://img.shields.io/github/v/release/SirDurand1708/AuraPlayer?style=for-the-badge&color=00E5FF&labelColor=0F1012&label=Release" alt="Latest Release" />
  </a>
  <img src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024--36)-3DDC84?style=for-the-badge&logo=android&logoColor=white&labelColor=0F1012" alt="Android API" />
  <img src="https://img.shields.io/badge/Kotlin-2.0-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white&labelColor=0F1012" alt="Kotlin" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white&labelColor=0F1012" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Media3-ExoPlayer-00E676?style=for-the-badge&labelColor=0F1012" alt="Media3 ExoPlayer" />
</p>

---

## 📦 Descarga Rápida (¿Qué APK debo elegir?)

Cada release incluye **3 APKs limpios (sin duplicados)** y el archivo `SHA256SUMS.txt` para verificar su integridad:

| Archivo | Arquitectura | Tamaño aprox. | ¿Para qué teléfono? |
| :--- | :--- | :---: | :--- |
| **`AuraPlayer-vX.Y.Z-arm64-v8a.apk`** | 64 bits (ARM64) | **~62 MB** | ⭐ **Recomendado** para casi todos los teléfonos Android modernos. |
| **`AuraPlayer-vX.Y.Z-armeabi-v7a.apk`** | 32 bits (ARMv7) | **~56 MB** | Teléfonos antiguos de 32 bits. |
| **`AuraPlayer-vX.Y.Z-universal.apk`** | Universal (todas) | **~216 MB** | Si no sabes la arquitectura de tu equipo o usas emuladores x86. |

> [!TIP]
> **Actualización automática inteligente:** Desde **Ajustes → Actualizaciones de la App**, Aura Player consulta el último release en GitHub y descarga automáticamente el APK **ligero** compatible con la arquitectura de tu teléfono (`arm64-v8a` o `armeabi-v7a`, con respaldo a `universal`).

---

## ✨ Características Principales

### 🎵 Reproductor Nativo de Alta Fidelidad
- **Media3 ExoPlayer + Android Auto:** Implementa `MediaLibraryService` con soporte de navegación desde Android Auto, notificaciones multimedia persistentes y widget en pantalla de inicio.
- **Ecualizador & Super Volumen (0% – 300%):** Control por bandas, `BassBoost`, `Virtualizer` y amplificador `LoudnessEnhancer` accesible también mediante el **HUD flotante** usando los botones físicos de volumen (`100% / 200% / 300%`).
- **Transiciones suaves (Crossfade) y velocidad de reproducción.**
- **Letras sincronizadas (`.lrc`):** Carga automática, importación manual con validación segura de tamaño y modo karaoke interactivo.
- **Apertura directa sin reinicio:** Tocar cualquier canción abre el reproductor al instante; si esa canción ya es la pista actual, continúa donde estaba (o se reanuda si estaba en pausa) sin volver a `0:00`.

### 📂 Biblioteca y Playlists Fluidas
- **Barra de búsqueda en cápsula compacta:** Filtrado instantáneo en una sola línea dentro de tu música local.
- **Fast Scroller lateral (`=`):** Píldora flotante que aparece al desplazarte por listas largas (`Canciones`, `Playlists`, `Carpetas` y `Álbumes`) con burbuja `A–Z` o `#N`.
- **Reordenamiento manual fluido:** Arrastra canciones en tus playlists y en la cola de reproducción con desplazamiento continuo, auto-scroll en bordes y guardado diferido para evitar bloqueos.
- **Soporte de carpetas, álbumes, artistas, etiquetas ID3 y carátulas** con caché optimizado y respaldo de playlists en `.json`.

### 📥 Descargador Multimedia Integrado
- Motor en segundo plano con **Foreground Service**, barra de progreso en vivo, cola persistente en **Room** y almacenamiento en `Music/OmniVault` o `Movies/OmniVault`.
- Integración con el menú **Compartir** de Android (`ACTION_SEND`) y gestión de almacenamiento personalizado (SAF / MicroSD).
- **Reproductor de video integrado** con gestos de brillo/volumen/adelanto, modo candado y manejo claro de errores/buffering.

### 🎨 Personalización y Temas
- Modo **oscuro**, **claro** y **AMOLED**, colores dinámicos (*Material You*), paleta de acentos personalizada y fondo de pantalla opcional.
- Interfaz traducida en **Español** e **Inglés** (`values/` y `values-en/`).

---

## 🏗️ Arquitectura del Proyecto

```mermaid
flowchart TD
    UI["UI Layer (Jetpack Compose + Material 3)"] --> VM["ViewModels (Playback, Library, Download, Playlist, Search, Videos, Settings)"]
    VM --> DI["AppContainer & Repositories"]
    DI --> Room["Room Database (Downloads & Queue)"]
    DI --> Prefs["SharedPreferences / EncryptedSharedPreferences"]
    VM --> Playback["MusicPlaybackService (MediaLibraryService + ExoPlayer + DSP)"]
    VM --> Downloads["MediaDownloadService + UniversalDownloadEngine (yt-dlp / FFmpeg / Aria2c)"]
    Playback --> Auto["Android Auto / Notification / Widget"]
    DI --> Updater["UpdateRepositoryImpl (GitHub Releases API por ABI)"]
```

### Estructura de Carpetas
```text
AuraPlayer/
├── app/src/main/java/
│   ├── com/amurayada/music/
│   │   ├── data/               # Modelos, Room, repositorios, caché, auth, YouTube/NewPipe
│   │   ├── di/                 # AppContainer
│   │   ├── service/            # MusicPlaybackService, HeadphoneUsageMonitor
│   │   ├── ui/
│   │   │   ├── components/     # AuraFastScroller, VolumeBoostHud, MiniPlayer, etc.
│   │   │   ├── navigation/     # MainNavGraph
│   │   │   ├── screens/        # Música, Playlists, NowPlaying, Descargas, Videos, Ajustes
│   │   │   └── viewmodel/      # ViewModels de estado
│   │   ├── utils/              # AudioEffectsManager, ShareUtils
│   │   └── widget/             # Glance AppWidget
│   └── com/omnivault/media/
│       ├── downloader/         # UniversalDownloadEngine, MediaExtractor
│       ├── service/            # MediaDownloadService, ClipboardMonitorService, BootReceiver
│       └── utils/              # UpdateManager, NotificationHelper, CoverArtHelper, etc.
├── app/src/main/res/           # Strings (ES/EN), íconos, FileProvider (file_paths.xml)
├── app/src/test/               # Pruebas unitarias
├── docs/assets/                # Banner y logo para documentación
└── .github/workflows/          # android-ci.yml y release.yml (Node 24 + GitHub Secrets)
```

---

## 🔧 Compilación Local

### Requisitos
- **JDK 17**
- **Android SDK** (`platform-tools`, `platforms;android-36`, `build-tools;35.0.0`)
- `local.properties` en la raíz con `sdk.dir=<ruta-a-tu-sdk>`

### Comandos
```powershell
# Compilar y ejecutar pruebas unitarias
.\gradlew.bat compileDebugKotlin testDebugUnitTest

# Compilar APKs Release (requiere keystore y variables de firma)
$env:RELEASE_STORE_PASSWORD="..."
$env:RELEASE_KEY_ALIAS="..."
$env:RELEASE_KEY_PASSWORD="..."
.\gradlew.bat assembleRelease
```

---

## 🔄 Actualizaciones y Firma de Releases

- Los releases se compilan y firman automáticamente en **GitHub Actions** (`.github/workflows/release.yml`) restaurando el keystore oficial desde **GitHub Secrets** (`RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`).
- El keystore nunca se sube al repositorio público (`*.keystore` y `*.jks` están en `.gitignore`).
- Al crear un tag `vX.Y.Z`, GitHub Actions ejecuta las pruebas unitarias, compila los APKs por arquitectura + universal, genera `SHA256SUMS.txt` y publica el Release oficial.

---

## 🛡️ Seguridad y Privacidad
- **Cero telemetría y sin publicidad.**
- **`FileProvider` acotado** a subdirectorios específicos (`images/` y `updates/`) para compartir imágenes y ejecutar el instalador interno de forma segura.
- **Limpieza automática** de directorios temporales de caché y descargas canceladas.
- **Verificación de integridad** con `SHA256SUMS.txt` en cada release.
