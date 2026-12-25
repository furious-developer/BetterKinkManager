# BetterKinkManager

100% offline, nativna Android aplikacija (**Kotlin + Jetpack Compose + Material 3**) za sigurnu, enkriptiranu i diskretnu pohranu privatnog adult sadržaja — bez internetskih dozvola, bez računa i bez ikakve telemetrije.

## Glavne značajke

### Sigurnost i diskrecija (Zero-Knowledge & Stealth)
- **100% Offline**: `android.permission.INTERNET` i `ACCESS_NETWORK_STATE` eksplicitno su uklonjene iz manifesta (`tools:node="remove"`).
- **Kriptografija**: Master DEK (256-bit) zaštićen PBKDF2-HMAC-SHA256 (210.000 iteracija) + AES-256-GCM; subključevi putem HKDF-SHA256; Room baza enkriptirana **SQLCipher**-om; sve medijske datoteke enkriptirane chunked **AES-256-GCM** formatom (`MYKV` v1, 64 KB blokovi s O(1) random-access seekanjem i paralelnim SHA-256 hashiranjem).
- **Stealth Kalkulator & promjena ikone**: Zadani zaslon i ikona aplikacije je radni **Kalkulator** (`PIN + =` otključava trezor; dugi pritisak na `=` pokreće biometriju). Ikona i naziv u launcheru mogu se promijeniti u `Kalkulator`, `Bilješke` ili `Trezor`.
- **Decoy Vault (Lažni trezor)**: Zasebni lažni PIN otvara potpuno izoliranu SQLCipher bazu i mapu datoteka bez ikakvog traga pravog trezora.
- **Face-Down Panic Lock**: Okretanje mobitela ekranom prema dolje trenutno zaustavlja reprodukciju, briše ključeve iz RAM-a i zaključava u Kalkulator.
- **Intruder Log (RSA-2048 OAEP Dropbox)**: Bilježi neuspjele pokušaje PIN-a (i opcionalno tiho okida fotku prednjom kamerom nakon 3. pogrešnog unosa) enkriptirano javnim ključem dok je trezor zaključan.
- **`FLAG_SECURE`**: Blokira screenshotove, snimanje zaslona i skriva pregled u nedavnim aplikacijama.

### Sadržaj i praktični alati
- **Mediji (Slike, GIF-ovi, Video, Albumi)**: Enkriptirani in-memory prikaz (Coil bez disk cachea), tagovi, favoriti, **SHA-256 detekcija duplikata**, pametni filteri (*Nikad poslano*, *Dugi >15m*, *Najgledanije*), opcija brisanja originala iz galerije.
- **Pro Video Player (Media3 ExoPlayer)**: O(1) streaming velikih filmova izravno iz enkriptirane datoteke bez raspakiravanja na disk, **oznake scena (Timestamp Bookmarks)**, **Resume playback**, **Hold-to-2x ubrzanje**, **A-B Loop**, **Custom Thumbnail** iz trenutnog kadra i **Shuffle (Iznenađenje)**.
- **Tajna kamera (CameraX)**: Slikanje i snimanje videa izravno u enkriptirani trezor bez dodirivanja sistemske galerije ili clouda.
- **Privacy Editor & Safe Share**: Crtanje cenzure prstom (*Zamućenje*, *Pikselizacija*, *Crna traka*), diskretni **vodeni žig** (uz brzi odabir partnera), automatsko skidanje **100% EXIF/GPS metapodataka** i evidencija poslanog sadržaja.
- **Sexting & Bilješke**: Predlošci, fantazije i bilješke s 1-tap kopiranjem (`EXTRA_IS_SENSITIVE`) i dijeljenjem.
- **Partneri**: Profili preferencija/granica + vizualni pregled što je kojem partneru već poslano.
- **Audio & Linkovi**: Uvoz audija, ugrađeni snimač glasa s trenutnom enkripcijom, enkriptirani audio player i privatni bookmarksi.
- **Android Share Target**: Dijeljenje slika, videa, audija i URL-ova iz drugih aplikacija izravno u trezor.
- **Enkriptirani Backup (`.mvault`)**: Izvoz i uvoz cijelog trezora u jednu lozinkom zaštićenu arhivu (PBKDF2 + AES-256-GCM).

## Build & Test

Zahtijeva JDK 17 i Android SDK 35 (kreiraj `local.properties` sa `sdk.dir=/putanja/do/android-sdk`).

```bash
gradle testDebugUnitTest assembleDebug
```

Debug APK se generira na: `app/build/outputs/apk/debug/app-debug.apk`.
