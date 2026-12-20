# LROP Radio – aplicația Android

Aceeași interfață ca `mobile.html`, dar sunetul îl redă telefonul (serviciu în prim-plan, Media3):
merge cu ecranul blocat, are notificare cu ◀ ▶ și pauză, butoane Bluetooth, Wi-Fi lock și
reconectare automată. În plus: banda **SW** (unde scurte prin KiwiSDR) cu scala de radio vechi și
canale de aviație HF (VOLMET, Shanwick).

## Instalare
Pe telefon: **https://github.com/cristiturcin-ro/lrop-radio/releases/latest/download/lrop-radio.apk**
→ Deschide → Instalează. Prima dată Android cere voie „aplicații din surse necunoscute” pentru browser.
O versiune nouă se instalează peste cea veche, cu setările păstrate.

Fiecare push pe `main` construiește un APK nou și îl pune în Releases (GitHub Actions,
`.github/workflows/android.yml`). Pe alte branch-uri APK-ul apare doar ca artifact al rulării.
Semnarea folosește secretele repo-ului: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

## Ce e diferit față de site
- **Afișajul e altul** (`web/dash.js`), același pe AIR și pe SW, în stilul bordurilor de mașină din anii '90:
  portocaliu `#FF7E00` pe negru. Antena, SQL, VOL și scala dispar (volumul = butoanele telefonului; squelch-ul
  rămâne la valoarea salvată, MON îl deschide).
- **LIGHT − / +**: 5 trepte, ținute minte, pe tot radioul (afișaj, butoane, carcasă), pe ambele benzi.
- **AIR**: PWR · LIGHT · BAND / ◀ · SCAN · ▶ / MON · CH/VFO · STEP; LOCK = PWR ținut apăsat. Rânduri: ORA LOC,
  SURSA, INFO, SQUELCH, REȚEA; jos grupurile (o atingere = primul canal din grup).
- **SW**: PWR · LIGHT · BAND / ◀ · SCAN · ▶ / LANG · LOCK. Rânduri: LIMBĂ → țintă, PROGRAM, URMEAZĂ, ȚARA,
  RECEPTOR (hub-ul, dB-ii, locul), REȚEA; S-metrul real; jos benzile 49–16 m. Atingere pe rândul CH = lista.
- **SW = ce se aude acum, măsurat.** Candidații sunt toate emisiunile EiBi în eter acum pe 49–16 m (fără
  utilitare, DRM, posturi religioase; China doar CRI). Aplicația le măsoară din cascada (W/F) a **6 receptoare
  fixe**, câte unul pe continent (EU, AF, AS, NA, SA, OC – `kiwi/Fixed.kt`, cu rezerve), în paralel
  (`kiwi/SpectrumScanner.kt`). În listă rămân doar posturile cu ≥ 15 dB peste zgomot pe cel puțin un receptor,
  câte o frecvență pe post (cea mai tare); fiecare se ascultă pe **receptorul pe care se aude cel mai bine**
  (`&z=AF`…; la ±3 dB rămâne Europa / receptorul de acum). Receptorul care a măsurat e și cel care cântă.
  Dacă postul de acum nu se aude, radioul trece pe cel mai tare. Pe Wi-Fi se măsoară la 15 minute; pe date
  mobile doar la intrarea pe SW (~2 MB). Până la prima măsurătoare: posturile spre Europa, pe receptorul Europei.
  Afișajul arată receptorul și dB-ii (RECEPTOR, SNR, lista de pe rândul CH). LANG filtrează după limbă.
- Două posturi pe același receptor = aceeași conexiune (doar un acord nou); alt receptor = reconectare de 1–2 s.
  Rezervele: fără sunet în 5 s, plin sau două căderi la rând → următorul.
- **BAND ținut apăsat** = lista receptoarelor KiwiSDR (Europa, după distanță), cu **căutare după țară sau oraș**
  (și în română: „Brazilia”, „Ungaria”…) în toată lista publică; atingi unul ca să-l fixezi, AUTOMAT îl eliberează.
- **Date mobile** (mașină): sunetul pornește de la ~2 s în buffer (pe Wi-Fi 0,5 s) și ține până la ~4 s,
  ca sughițurile rețelei să nu se audă.
- Dacă receptorul închide conexiunea, radioul rămâne pe același post și se reconectează (nu sare pe următorul).
- SCAN pe canale îl face serviciul, deci merge și cu ecranul blocat.
- Jurnalul (ține apăsat pe afișaj) arată și evenimentele native, marcate cu ▸.

## Cum e făcută
- `web/` – fișiere doar pentru aplicație: `app-bridge.js` (legătura cu partea nativă), `band.js`
  (BAND, lista WORLD, limba), `dash.js` (afișajul AIR/SW), `eibi.js` (programul EiBi), `app-channels.js` (canalele HF).
  Restul interfeței (`mobile.html`, `channels.js`…) se copiază la build din rădăcina repo-ului.
- `app/src/main/java/ro/lrop/radio/` – `MainActivity` (WebView), `Bridge` (`window.LropNative`),
  `RadioService` (Media3), `Reconnector`, `NoisePlayer`, `EiBi`, iar în `kiwi/` clientul KiwiSDR,
  lista de receptoare și măsurarea spectrului.

## Depanare
- Telefonul legat prin USB, cu „Depanare USB” pornită → în Chrome pe laptop `chrome://inspect`:
  consola și pagina aplicației, în timp real.
- Jurnalul nativ: `adb logcat -s LropRadio`
- Build local: `cd android && ./gradlew assembleRelease testReleaseUnitTest` (JDK 17+, Android SDK 35).
