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
- Apăsare lungă pe **BAND**: fixezi un receptor KiwiSDR, sau AUTOMAT.
- **AUTOMAT** (implicit): la fiecare 10 minute aplicația măsoară posturile pe până la 5 receptoare
  (cel mai apropiat, cele mai bune din estul și centrul Europei, 1–2 din vest). Fiecare post se ascultă
  de pe receptorul unde se aude cel mai bine atunci. Pe același receptor, schimbarea postului e doar
  un acord nou pe aceeași conexiune (sub o secundă).
- Pe SW, scala arată doar benzile și posturile care se aud acum: din programul EiBi, doar emisiunile spre
  Europa, Orientul Mijlociu, Africa de Nord și Caucaz, câte **un post pe oraș** (frecvența care se aude
  cel mai bine), măsurate cu ≥ 15 dB peste zgomot. Atingi un oraș → acul se mută acolo. ◀ ▶ și SCAN trec doar prin ele.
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
