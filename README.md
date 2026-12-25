# BetterKinkManager v4.0

100% offline, nativna Android aplikacija (**Kotlin + Jetpack Compose + Material 3**) za sigurnu, enkriptiranu i diskretnu pohranu raznolikog privatnog adult sadržaja — bez internetskih dozvola, bez računa i bez telemetrije.

## Što je novo u v4.0 (20 novih nadogradnji)

### Pro Video Player v4 & Konverteri
- **Live Storyboard seek preview (`#1`)**: Pri povlačenju vremenske trake u realnom vremenu prikazuje sličicu kadra na odabranoj sekundi.
- **3×3 Contact Sheet (`#2`)**: Jednim dodirom generira preglednu 3×3 mrežu ključnih scena kroz cijeli video za brzi skok.
- **Video → Animirani GIF (`#5`)**: Pure-Kotlin offline GIF89a (LZW) konverter za kratke tease loopove (automatski sprema u `Uređene slike`).
- **Audio-ekstraktor iz videa (`#26`)**: Jednim dodirom izvlači audio zapis (M4A/AAC) iz bilo kojeg videa izravno u enkriptirani Audio tab.
- **"Jump to Action" + korak premotavanja (`#60`)**: Opcionalno preskače uvodnih 20% duljih videa i omogućuje konfiguraciju koraka `±5 / 10 / 15 / 30 / 60s`.

### Sigurnost, Privatnost & Stealth v4
- **Fake Crash maska (`#12`)**: Prikazuje lažnu sistemsku grešku *"Aplikacija se stalno zaustavlja"* — običan klik gasi aplikaciju, a **dugi pritisak na `U redu`** otkriva PIN/biometriju.
- **Per-Album PIN zaključavanje (`#13`)**: Dodatna zaštita pojedinog albuma PIN-om i nakon otključavanja trezora.
- **Over-the-Shoulder Blur-Thumbnails (`#52`)**: 1-tap zamućenje svih sličica u galeriji (korisno u javnosti ili uz druge ljude).
- **Travel Mode / Skriveni albumi (`#59`)**: Skriva označene albume iz prikaza; upis `#otkrij` u pretragu privremeno ih prikazuje.
- **Black-Screen Stealth snimanje (`#29`)**: U Tajnoj kameri gasi ekran u potpuno crno dok Volume tipka snima fotke (dvostruki dodir vraća prikaz).
- **Offline Auto-Hide lica (`#51`)**: U Privacy Studiju koristi ugrađeni Android `FaceDetector` (100% offline) za automatsko zamućivanje/pikselizaciju lica.
- **Inkrementalni `.mvault` Backup (`#42`)**: Brzo izvozi samo nove/izmijenjene stavke od zadnjeg backupa.

### Galerija, Sexting, Partneri & Audio v4
- **Brzi Dashboard & Statistike kolekcije (`#48 + #50`)**: Nastavi zadnji video, brzi pristup Aktivnoj sesiji, Tajnoj kameri, Slideshowu i ukupnom pregledu kolekcije.
- **Pronalazak vizualno sličnih slika (`#53`)**: 64-bitni perceptualni hash (`dHash`) u Čistaču prostora pronalazi gotovo identične burst fotke.
- **Fullscreen automatski Slideshow (`#57`)**: Automatsko listanje albuma/GIF-ova (`3s / 5s / 10s`, Shuffle, Play/Pause).
- **Aktivna Sexting Sesija (`#55`)**: Brza ladica s 5–10 pripremljenih fotki/poruka za 1-tap Safe Share i live oznake `✓ Poslano u ovoj sesiji`.
- **Ilustrirane priče i bilješke (`#58`)**: Prilaganje enkriptiranih slika izravno uz fantazije i bilješke.
- **Tihi Tajmer za igre / edging (`#18`)**: Potpuno tihi tajmer sa skrivenom vibracijom (bez obavijesti na zaključanom zaslonu).
- **Privatni Dnevnik susreta (`#16`)**: Datumi, partner, 1–5★ ocjene, bilješke i povezane fotke/videi.
- **Zero-Leak Kink Match kod (`#19`)**: Razmjena SHA-256 `BKM-MATCH1:` koda koja otkriva ISKLJUČIVO zajedničke `DA` interese.
- **Arhiva WhatsApp / Telegram `.txt` razgovora (`#54`)**: Uvoz chat izvoza u tamne enkriptirane chat oblačiće unutar profila partnera.
- **ASMR / Intimni topli šapat DSP filter (`#56`)** & **Lista želja / opreme (`#17`)**: Mekani topli EQ + noise-gate u Audio Modulatoru te privatna lista igračaka, rublja i veličina.

## Jezgra iz v1–v3
- **100% Offline**: `INTERNET` i `ACCESS_NETWORK_STATE` eksplicitno su uklonjene u manifestu (`tools:node="remove"`).
- **Zero-Knowledge kriptografija**: PBKDF2-HMAC-SHA256 (210k), HKDF-SHA256, AES-256-GCM, SQLCipher baza (migracije `v1 -> v2 -> v3 -> v4`), chunked AES-256-GCM (`MYKV` v1, 64 KB blokovi s O(1) seekanjem), Secure Shredder (`#44`), SD/USB-C OTG vanjski trezor (`#49`).
- **Stealth Kalkulator, Decoy Vault, Intruder Log & Auto-Wipe**, Face-Down + Shake-to-Lock (`#40`), Quick Settings pločica & Widget (`#41`), Folder Import (`#3`), Smart Playlists (`#24`), PMV spajanje klipova (`#25`), Kolaž kreator (`#32`), Audio Pitch Shifter (`#36`), 18+ Alt-Računi (`#47`).

## Build & Test

```bash
gradle testDebugUnitTest assembleRelease
```

Potpisani R8-optimizirani `arm64-v8a` Release APK dostupan je u **GitHub Releases**.
