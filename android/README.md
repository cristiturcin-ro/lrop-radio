# LROP Radio – aplicația Android

Aceeași interfață ca `mobile.html`, dar sunetul îl redă telefonul (serviciu în prim-plan, Media3):
merge cu ecranul blocat, are notificare cu ◀ ▶ și pauză, butoane Bluetooth, Wi-Fi lock și
reconectare automată. În plus: banda **SW** (unde scurte, recepție reală prin receptoare UberSDR) și
canale de aviație HF (VOLMET, Shanwick, prin KiwiSDR).

## Instalare
Pe telefon: **https://github.com/cristiturcin-ro/lrop-radio/releases/latest/download/lrop-radio.apk**
→ Deschide → Instalează. Prima dată Android cere voie „aplicații din surse necunoscute” pentru browser.
O versiune nouă se instalează peste cea veche, cu setările păstrate.

Fiecare push pe `main` construiește un APK nou și îl pune în Releases (GitHub Actions,
`.github/workflows/android.yml`). Pe alte branch-uri APK-ul apare doar ca artifact al rulării.
Semnarea folosește secretele repo-ului: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

## Ce e diferit față de site
- **Afișajul e altul** (`dash.js`), același pe AIR și pe SW, în stilul bordurilor de mașină din anii '90:
  portocaliu `#FF7E00` pe negru. Antena, SQL, VOL și scala dispar (volumul = butoanele telefonului; squelch-ul
  rămâne la valoarea salvată, MON îl deschide).
- **LIGHT − / +**: 5 trepte, ținute minte, pe tot radioul (afișaj, butoane, carcasă), pe ambele benzi.
- **AIR**: PWR · LIGHT · BAND / ◀ · SCAN · ▶ / MON · CH/VFO · STEP; LOCK = PWR ținut apăsat. Rânduri: ORA LOC,
  SURSA, INFO, SQUELCH, REȚEA; jos grupurile (o atingere = primul canal din grup).
- **SW**: PWR · LIGHT · BAND / ◀ · SCAN · ▶ / LANG · LOCK. Rânduri: LIMBĂ, PROGRAM, URMEAZĂ, ȚARA (kW și frecvența
  de rezervă: atingere pe rând = trece pe ea), RECEPTOR, REȚEA; S-metrul și SNR-ul măsurate pe loc; jos benzile 75–16 m.
  Atingere pe rândul CH = lista.
- **SW = câte un receptor pe zonă, o listă verificată.** Sunetul vine de la receptoare UberSDR (ubersdr.org) așezate acolo
  unde bat emisiunile (`uber/UberDirectory.kt`): EU Slovenia, ME Atena, AF Canare, NA Pennsylvania, SA Itajaí, IN Bangalore,
  JP Yokohama, fiecare cu rezerve. Lista (`sw-list.js`) are emisiunile de cel puțin 90 kW spre zona receptorului, care
  apar și în EiBi, și în ghidurile DX Guides (Tony Rogers): câte o frecvență pe post și limbă, într-o singură zonă o dată.
  Lista merge pe zone; în aceeași zonă un post nou e doar un acord, în altă zonă se face o conexiune nouă.
  Radioul ține minte SNR-ul posturilor ascultate: cele sub 10 dB trec la coada listei 3 zile.
  Nu se măsoară nimic dinainte. Sub 12 dB peste zgomot afișajul propune rezerva; când emisiunea se termină, o spune;
  când postul se mută pe altă frecvență la fix, radioul merge după el. LANG filtrează după limbă.
- **Lista e pentru sezonul B26** (până pe 27 martie 2027). După aceea aplicația ia aceleași posturi din EiBi
  (`EIBI.shortRows`), fără puteri, până se pune o listă nouă în `sw-list.js`.
- Alt post din aceeași zonă = doar un acord pe aceeași conexiune (cu fâșâitul dintre posturi cât se face acordul). Pe rezervă se trece doar
  dacă receptorul e plin, nu dă sunet în 8 s, cade de două ori la rând sau i-a expirat limita de timp.
- **BAND ținut apăsat** = lista receptoarelor UberSDR, cu căutare; atingi unul ca să-l fixezi pentru zona postului ales, AUTOMAT îl eliberează.
- **Date mobile** (mașină): sunetul pornește de la 2 s în buffer (pe Wi-Fi 1 s). Sunetul vine comprimat Opus.
- SCAN pe canale îl face serviciul, deci merge și cu ecranul blocat.
- Jurnalul (ține apăsat pe afișaj) arată și evenimentele native, marcate cu ▸.

## Undele scurte pe site
Aceeași bandă SW, cu aceeași listă, dar alte receptoare: UberSDR nu dă sunet paginilor de pe alte site-uri (`enable_cors`
e oprit la toate), așa că `websw.js` folosește receptoare PhantomSDR+ / NovaSDR care acoperă 0–30 MHz și răspund pe https:
Messina, Jaworzno (Polonia) și Atena. Merg doar zonele EU și ME. Fără SNR (receptoarele nu-l trimit cu sunetul), iar după
sezonul listei nu există rezerva din EiBi. Link direct: `mobile.html?sw`.

## Cum e făcută
- Rădăcina repo-ului – comun cu site-ul, se copiază la build: `mobile.html`, `channels.js`…, `band.js` (BAND, posturile
  de acum, limba), `sw-list.js` (lista verificată), `dash.js` (afișajul AIR/SW), `eibi.js` (programul EiBi, de rezervă).
- `web/` – fișiere doar pentru aplicație: `app-bridge.js` (legătura cu partea nativă), `app-channels.js` (canalele HF).
- Doar pe site: `websw.js` (undele scurte în browser) și `lib/` (decodoare Opus și FLAC, licență MIT).
- `app/src/main/java/ro/lrop/radio/` – `MainActivity` (WebView), `Bridge` (`window.LropNative`),
  `RadioService` (Media3), `Reconnector`, `NoisePlayer`, `EiBi`; în `uber/` clientul UberSDR (unde scurte), iar în
  `kiwi/` clientul KiwiSDR (doar canalele HF de aviație).

## Depanare
- Telefonul legat prin USB, cu „Depanare USB” pornită → în Chrome pe laptop `chrome://inspect`:
  consola și pagina aplicației, în timp real.
- Jurnalul nativ: `adb logcat -s LropRadio`
- Build local: `cd android && ./gradlew assembleRelease testReleaseUnitTest` (JDK 17+, Android SDK 35).
