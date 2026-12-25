# BetterKinkManager v3.0

100% offline, nativna Android aplikacija (**Kotlin + Jetpack Compose + Material 3**) za sigurnu, enkriptiranu i diskretnu pohranu raznolikog privatnog adult sadržaja — bez internetskih dozvola, bez računa i bez telemetrije.

## Što sve uključuje (v3.0)

### Sigurnost, pohrana i stealth
- **100% Offline**: `INTERNET` i `ACCESS_NETWORK_STATE` eksplicitno su zabranjene u manifestu (`tools:node="remove"`).
- **Zero-Knowledge kriptografija**: PBKDF2-HMAC-SHA256 (210k), HKDF-SHA256, AES-256-GCM, SQLCipher baza (migracije `v1 -> v2 -> v3`), chunked AES-256-GCM (`MYKV` v1, 64 KB blokovi s O(1) seekanjem i SHA-256 hashom).
- **SD kartica / USB-C OTG vanjski trezor (`#49`)**: O(1) streaming enkriptiranih filmova izravno s vanjske pohrane preko Android SAF `FileChannel`-a + prebacivanje stavki između interne i vanjske pohrane.
- **Secure Shredder (`#44`)**: Sigurno prepisivanje datoteka nasumičnim bajtovima prije brisanja.
- **Stealth Kalkulator, Decoy Vault, Intruder Log & Auto-Wipe**: Radni kalkulator, promjena launcher ikone (`Kalkulator` / `Bilješke` / `Trezor`), izolirani lažni trezor, RSA-2048 Intruder Dropbox (+ tiha fotka), opcionalni Auto-Wipe.
- **Face-Down + Shake-to-Lock + Instant Minimize (`#40`)** + **Quick Settings pločica i neutralni Home-Screen Widget (`#41`)** + **Auto-brisanje međuspremnika** + **`FLAG_SECURE`**.

### Galerija, Pro Video Player v3, Kamera & Studio
- **Galerija v3**: **Folder Import (`#3` → podmape postaju albumi)**, **Ocjene 1–5★ i Sortiranje (`#4`)**, **Čistač prostora (`#15`)**, **Smart Playlists (`#24`)**, Multi-Select, Tag Cloud, Swipe preglednik (`HorizontalPager`), SHA-256 detekcija duplikata i zasebne mape **`Uređene slike`** (`edited_images/`) i **`Uređeni videi`** (`edited_videos/`).
- **Pro Video Player v3 (Media3)**: **Mute-Start (`#21`)**, **Auto-Pause pri odspajanju slušalica (`#22`)**, **Pinch/Step Zoom & Horizontalni Flip/Mirror (`#23`)**, **PMV spajanje više klipova (`#25`)**, Lossless Video Trimmer, Video Safe Share, VLC geste, Oznake scena, A-B Loop, Hold-to-2x, Resume, Custom Thumbnail i Shuffle.
- **Tajna kamera v2 (CameraX)**: **Samookidač 3s/5s/10s + Burst 3×/5× (`#27`)**, **Volume-button okidač (`#28`)**, 0 tragova u galeriji/cloudu.
- **Privacy Studio v3 & Kolaž**: **Progresivni Tease Blur (`#6`)**, **Geometrijski oblici cenzure (`#30` — Pravokutnik, Elipsa, Traka za oči)**, **1-tap filteri (`#31` — Noir B&W, Low-Light, Soft Glow, Vinjeta)**, **Kolaž kreator 2×1 / 1×2 / 2×2 (`#32`)**, **Micro-ID pečat (`#35` — `#P04-2512`)**, **Upozorenje *"Već poslano ovom partneru!"* (`#34`)**, Crop, bez-EXIF Safe Share.

### Sexting, Partneri, Audio, Alt-Računi & Backup
- **Sexting & Setovi & Kink Dice**: Predlošci, fantazije, Tease-to-Explicit paketi s evidencijom slanja i Kink Dice generator.
- **Partneri & Kink Matrica + Kartica Granica (`#38`)**: Profili, zajednička poklapanja i 1-tap generator tekstualne kartice pravila/granica.
- **Audio Pitch Shifter (`#36`) & 18+ Alt-Računi (`#47`)**: Snimač glasa, **offline glasovni modulator (-6 do +6 polutonova)**, privatni linkovi i enkriptirani trezor 18+ lozinki s generatorom jakih lozinki.
- **Android Share Target & `.mvault` Backup v3**.

## Build & Test

```bash
gradle testDebugUnitTest assembleRelease
```

Potpisani R8-optimizirani `arm64-v8a` Release APK dostupan je u **GitHub Releases**.
