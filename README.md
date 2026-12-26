# BetterKinkManager v5.0

100% offline, nativna Android aplikacija (**Kotlin + Jetpack Compose + Material 3**) za sigurnu, enkriptiranu i diskretnu pohranu raznolikog privatnog adult sadržaja — bez internetskih dozvola, bez računa i bez telemetrije.

## Što je novo u v5.0 (svih 20 nadogradnji stabilnosti, UX-a i sigurnosti)

### Stabilnost, Prijenosi & Prostor
- **Globalni pozadinski `VaultTransferManager`**: Uvoz velikih mapa, pojedinačnih medija, `.mvault` backup i USB-C sync rade u `AppScope`-u (preživljavaju prebacivanje tabova!) s globalnom trakom napretka i gumbom **Otkaži**.
- **Premjesti u trezor (Move-Import)**: Opcionalni način uvoza koji briše original fajl-po-fajl tek nakon verifikacije enkriptiranog `MYKV` zaglavlja (0 dupliranja prostora kod 15+ GB videa!).
- **Pametni ponovni uvoz duplikata**: Ponovni uvoz mape automatski vraća stavke bez albuma ili iz Koša natrag u njihov album.
- **Koš za smeće (30 dana)**: Meko brisanje (`deletedAt`) s vraćanjem 1 dodirom i automatskim Secure Shreddingom nakon isteka roka.
- **Vrati iz trezora (Izvoz)**: 1-tap dekriptirani izvoz pojedine slike, GIF-a ili videa iz trezora.
- **Čistač siročadi (Orphan File Cleaner)**: Pronalazi i sigurno uništava eventualne nereferencirane `.tmp` / `.enc` datoteke na disku.

### Premium Galerija, Viewer & Video Player v5
- **Kartice Albuma s naslovnicama**: 2-stupčani vizualni prikaz albuma s prilagođenim naslovnicama, brojem stavki, ukupnim trajanjem te jasnim izborom kod brisanja albuma (*zadrži medije* vs *u Koš*).
- **Material 3 `ModalBottomSheet` paneli & `2 / 3 / 4` stupca mreže**: Čistiji top bar s overflow menijem (`⋮`) i brzi izbor gustoće mreže i sortiranja.
- **MediaViewer v5**: Glatki swipe kroz slike, GIF-ove i videe (`Album / Sve`), **Swipe-down za zatvaranje**, **Filmstrip traka minijatura na dnu**, double-tap zoom (`1× ↔ 2.5×`).
- **Video Player v5**: **RAM-keširani 12-frame Storyboard** za trenutni Live Seek Preview bez lagga, **1-tap Spremi kadar kao sliku** u `Uređene slike`, horizontalni swipe za Sljedeći/Prethodni video i **pozadinska audio reprodukcija** (ASMR/video sa zaključanim ekranom).

### Sigurnost, Smart Alati & CI/CD
- **Zaseban PIN za zaključane albume**: Neovisan o glavnom PIN-u trezora.
- **Plausible-Deniability `vault_meta.json`**: Uvijek prisutan nasumični decoy slot iste veličine + šifrirana oznaka za REAL trezor.
- **Provjera integriteta `.mvault` backupa + 1-tap USB-C/SD Inkrementalni Sync + 30-dnevni podsjetnik**.
- **Globalna pretraga kroz cijeli trezor (Universal Search)**: Istovremena pretraga medija, albuma, sexting predložaka, partnera, dnevnika susreta, chat arhiva, linkova, liste želja i 18+ računa.
- **Privacy Studio 1-tap Preseti** (*Telegram*, *Reddit*, *Tease*, *Reset*) & **Sexting `{ime}` varijable** u Aktivnoj sesiji.
- **GitHub Actions CI/CD**: Automatski unit testovi na svaki push (`ci-tests.yml`) i automatski potpisani Release APK s `aapt2` provjerom 0 mrežnih dozvola na svaki `v*` tag (`release-apk.yml`).

## Build & Test

```bash
gradle testDebugUnitTest assembleRelease
```

Potpisani R8-optimizirani `arm64-v8a` Release APK dostupan je u **GitHub Releases**.
