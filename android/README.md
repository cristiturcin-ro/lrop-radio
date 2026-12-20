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
- **BAND** (în locul lui LIGHT): AIR ⇄ SW. Lumina = o atingere scurtă pe afișaj.
- Apăsare lungă pe **BAND**: fixezi un receptor KiwiSDR din zona aleasă, sau AUTOMAT.
- **Pe SW afișajul e altul** (`web/sw-dash.js`), în stilul bordurilor de mașină din anii '90: portocaliu
  `#FF7E00` pe negru. Antena, SQL, VOL și scala dispar (volumul = butoanele telefonului). Afișajul arată:
  frecvența pe 7 segmente și banda, CH, orașul și postul, LIMBĂ → zonă, PROGRAM (ora telefonului),
  URMEAZĂ (ce vine după pe aceeași frecvență), REGIUNE, RECEPTOR (PRINCIPAL / REZERVA n / FIXAT / AUTOMAT),
  REȚEA (Wi-Fi sau date mobile, bufferul), S-metrul real (S, dBm) și SNR-ul măsurat, benzile 49–16 m.
- Butoane pe SW: PWR · **LIGHT − / +** (5 trepte, ținute minte) · BAND / ◀ · SCAN · ▶ /
  **ZONE** · **LANG** · LOCK. ZONE = zona spre care emit posturile (EUROPA, WORLD, AFRICA, ASIA, AM.NORD,
  AM.SUD, OCEANIA; zonele fără nicio emisiune acum se sar), LANG = limba (TOATE, ROMÂNĂ, ENGLEZĂ,
  FRANCEZĂ, ITALIANĂ, GERMANĂ, SPANIOLĂ). Atingere pe rândul CH = lista posturilor; pe o bandă = postul
  din bandă. Pe AIR totul e ca înainte.
- **WORLD** = marii radiodifuzori internaționali (VOA, BBC, REE, Radio Martí, RRI, Voice of Turkey, Vatican,
  Radio Slovakia, Radio Prague, CRI – singurul chinezesc –, NHK, KBS, RTI, AIR India, Voice of Vietnam,
  Radio Thailand, IRIB, Voice of Korea, Radio Habana Cuba, RNZ Pacific, TWR, AWR), câte unul: emisiunea
  spre Europa pe receptorul Europei; dacă nu are nimic spre Europa acum, cea spre altă zonă, pe
  receptorul acelei zone.
- **AUTOMAT** (implicit): fiecare zonă are un receptor fixat dinainte și două rezerve (`kiwi/Fixed.kt`,
  alese după SNR, fără limită de timp, 8 locuri, stabilitate). Pe EUROPA întâi cel mai apropiat de
  București. Aplicația merge direct pe principal și trece pe rezervă doar dacă nu dă sunet în 5 s, e plin
  sau cade de două ori la rând; abia apoi caută în lista publică. Rămâne pe receptorul care merge:
  schimbarea postului e doar un acord nou pe aceeași conexiune (sub o secundă).
- Ce se aude se măsoară pe receptorul zonei (o singură conexiune): pe Wi-Fi la 10 minute, pe date mobile
  doar la intrarea pe SW / schimbarea zonei.
- **Date mobile** (mașină): sunetul pornește de la ~2 s în buffer (pe Wi-Fi 0,5 s) și ține până la ~4 s,
  ca sughițurile rețelei să nu se audă.
- Pe SW, scala arată doar benzile și posturile care se aud acum: din programul EiBi, doar emisiunile spre
  zona aleasă (EUROPA = Europa, Orientul Mijlociu, Africa de Nord și Caucaz) și în limba aleasă, câte
  **un post pe oraș** (frecvența care se aude cel mai bine), măsurate cu ≥ 15 dB peste zgomot.
  Atingi un oraș → acul se mută acolo. ◀ ▶ și SCAN trec doar prin ele.
- Dacă receptorul închide conexiunea, radioul rămâne pe același post și se reconectează (nu sare pe următorul).
- SCAN pe canale îl face serviciul, deci merge și cu ecranul blocat.
- Jurnalul (ține apăsat pe afișaj) arată și evenimentele native, marcate cu ▸.

## Cum e făcută
- `web/` – fișiere doar pentru aplicație: `app-bridge.js` (legătura cu partea nativă), `band.js`
  (BAND, scala, zona/limba), `sw-dash.js` (afișajul SW), `eibi.js` (programul EiBi), `app-channels.js` (canalele HF).
  Restul interfeței (`mobile.html`, `channels.js`…) se copiază la build din rădăcina repo-ului.
- `app/src/main/java/ro/lrop/radio/` – `MainActivity` (WebView), `Bridge` (`window.LropNative`),
  `RadioService` (Media3), `Reconnector`, `NoisePlayer`, `EiBi`, iar în `kiwi/` clientul KiwiSDR,
  lista de receptoare și măsurarea spectrului.

## Depanare
- Telefonul legat prin USB, cu „Depanare USB” pornită → în Chrome pe laptop `chrome://inspect`:
  consola și pagina aplicației, în timp real.
- Jurnalul nativ: `adb logcat -s LropRadio`
- Build local: `cd android && ./gradlew assembleRelease testReleaseUnitTest` (JDK 17+, Android SDK 35).
