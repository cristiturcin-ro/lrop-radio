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
- Pe SW, **SCAN ținut apăsat** = zona spre care emit posturile (EUROPA, AFRICA, ASIA, AM.NORD, AM.SUD,
  OCEANIA; zonele fără nicio emisiune acum se sar), **STEP ținut apăsat** = limba (TOATE, ROMÂNĂ,
  ENGLEZĂ, FRANCEZĂ, ITALIANĂ, GERMANĂ, SPANIOLĂ). Afișajul arată scurt, de ex. `AFRICA · FRANCEZĂ 2`.
  Apăsarea scurtă face ce făcea; pe AIR apăsarea lungă rămâne ajutorul.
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
  (BAND, scala), `eibi.js` (programul EiBi), `app-channels.js` (canalele HF).
  Restul interfeței (`mobile.html`, `channels.js`…) se copiază la build din rădăcina repo-ului.
- `app/src/main/java/ro/lrop/radio/` – `MainActivity` (WebView), `Bridge` (`window.LropNative`),
  `RadioService` (Media3), `Reconnector`, `NoisePlayer`, `EiBi`, iar în `kiwi/` clientul KiwiSDR,
  lista de receptoare și măsurarea spectrului.

## Depanare
- Telefonul legat prin USB, cu „Depanare USB” pornită → în Chrome pe laptop `chrome://inspect`:
  consola și pagina aplicației, în timp real.
- Jurnalul nativ: `adb logcat -s LropRadio`
- Build local: `cd android && ./gradlew assembleRelease testReleaseUnitTest` (JDK 17+, Android SDK 35).
