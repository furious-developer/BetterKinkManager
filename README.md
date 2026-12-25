# BetterKinkManager v2.0

100% offline, nativna Android aplikacija (**Kotlin + Jetpack Compose + Material 3**) za sigurnu, enkriptiranu i diskretnu pohranu privatnog adult sadržaja — bez internetskih dozvola, bez računa i bez ikakve telemetrije.

## Značajke (v2.0)

### Sigurnost i diskrecija (Zero-Knowledge & Stealth)
- **100% Offline**: `android.permission.INTERNET` i `ACCESS_NETWORK_STATE` eksplicitno su zabranjene u manifestu (`tools:node="remove"`).
- **Kriptografija**: Master DEK (256-bit) zaštićen PBKDF2-HMAC-SHA256 (210.000 iteracija) + AES-256-GCM; HKDF-SHA256 subključevi; Room baza u potpunosti enkriptirana **SQLCipher**-om (v2 shema s migracijom `1 -> 2`); datoteke u chunked **AES-256-GCM** formatu (`MYKV` v1, 64 KB blokovi s O(1) seekanjem i paralelnim SHA-256 hashom).
- **Stealth Kalkulator & promjena ikone**: Radni **Kalkulator** (`PIN + =` otključava trezor; dugi pritisak na `=` pokreće biometriju) + promjena launcher ikone/naziva (`Kalkulator`, `Bilješke`, `Trezor`).
- **Decoy Vault (Lažni trezor)**: Zaseban PIN otvara potpuno izoliranu bazu bez ikakvog traga pravog trezora.
- **Face-Down Panic Lock**: Okretanje mobitela ekranom prema dolje trenutno zaustavlja reprodukciju i zaključava trezor.
- **Intruder Log (RSA-2048 OAEP Dropbox)** + **opcionalni Auto-Wipe**: Bilježi pogrešne PIN pokušaje (+ tiha fotka prednjom kamerom nakon 3. pokušaja) i opcionalno nudi samo-uništenje pravog trezora nakon 5 / 10 / 15 pogrešnih PIN-ova.
- **Auto-brisanje međuspremnika** + **`FLAG_SECURE`**: Automatski briše kopirane sexting poruke/linkove nakon 30/60 sekundi i blokira screenshotove.

### Galerija, Pro Video Player v2 & Kamera
- **Galerija v2**: **Multi-Select** (dugi pritisak za grupno tagiranje, albume, favorite i brisanje), **klikabilni Tag Cloud**, **Swipe listanje (`HorizontalPager`)** u pregledniku slika, **SHA-256 detekcija duplikata**, pametni filteri (*Nikad poslano*, *Dugi >15m*, *Najgledanije*) i brisanje originala iz galerije.
- **Pro Video Player v2 (Media3)**: O(1) streaming velikih filmova bez raspakiravanja, **VLC geste za svjetlinu i glasnoću**, **Playlist Auto-Next**, **Lossless Video Trimmer** (izrezivanje kratkih klipova izravno u trezor), **Safe Share za video** (remux bez GPS/metapodataka), **oznake scena (Timestamps)**, **Resume**, **Hold-to-2x**, **A-B Loop**, **Custom Thumbnail** i **Shuffle**.
- **Tajna kamera (CameraX)**: Slikanje i snimanje videa izravno u trezor bez galerije i clouda.
- **Privacy Editor v2 & Safe Share**: Cenzura prstom (*Zamućenje*, *Pikselizacija*, *Crna traka*), **Crop (obrezivanje + brzi "bez lica" preset)**, **svjetlina/kontrast/boje**, **vodeni žig** s brzim odabirom partnera i skidanje **100% EXIF/GPS metapodataka**.

### Sexting, Partneri, Audio, Linkovi & Backup
- **Sexting & Bilješke + Sexting Setovi + Kink Dice**: Predlošci/fantazije, **Tease → Explicit Setovi** s evidencijom kojem partneru je koji set poslan, te **Kink Dice & Izazovi generator** s vlastitim karticama.
- **Partneri & Kink Matrica ("Da / Možda / Ne")**: Profili partnera, vizualna evidencija poslanog sadržaja i **Kink matrica s automatskim prikazom zajedničkih poklapanja**.
- **Audio & Linkovi + Share Target + `.mvault` Backup**: Snimač glasa, enkriptirani audio player, privatni bookmarksi, dijeljenje iz drugih aplikacija u trezor i enkriptirani `.mvault` backup.

## Build & Test

Zahtijeva JDK 17 i Android SDK 35 (`local.properties` sa `sdk.dir=...`):

```bash
gradle testDebugUnitTest assembleRelease
```

Potpisani optimizirani `arm64-v8a` Release APK nalazi se u GitHub **Releases**.
