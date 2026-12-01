# Nelo Browser

Browser Android rotunjit și simplu, securizat, care caută cu Google. Culori plate (fără gradiente), mascota Nelo animată.

## Funcții
- Căutare Google direct din bara de adrese (sau URL, dacă scrii o adresă)
- File multiple, descărcări, ecran complet pentru video, blocare pop-up-uri automate
- **Scut de confidențialitate**: HTTPS întâi, cookie-uri terțe blocate, Do Not Track / Global Privacy Control, certificate invalide blocate, conținut mixt blocat, Safe Browsing
- **Mod Turbo**: sare peste imagini pentru pagini mai ușoare
- Mascota: Welcome (start), Searching (se încarcă prima pagină), Turbo, Privacy Shield, Offline, Idle (adoarme după 25 s pe ecranul de start)
- Despre: declarație de neafiliere Google · Politică de confidențialitate GDPR (RO + EN, după limba telefonului)

## Cum obții APK-ul

### Varianta 1: GitHub (automat)
1. Creează un repository pe GitHub și urcă tot conținutul acestui folder.
2. Mergi la **Actions → Build APK → Run workflow** (se pornește și singur la fiecare push).
3. Când se termină, descarcă `NeloBrowser-apk` din secțiunea *Artifacts*.
4. Pentru o pagină de Release cu APK atașat: `git tag v1.0.0 && git push --tags`.

### Varianta 2: Android Studio
1. *File → Open* și alege acest folder (așteaptă sincronizarea Gradle).
2. *Build → Build Bundle(s) / APK(s) → Build APK(s)*.
3. APK-ul este în `app/build/outputs/apk/debug/`.

## Înainte de publicare
- În `app/src/main/res/values/strings.xml` și `values-ro/strings.xml`, înlocuiește `[your contact email]` / `[emailul tău de contact]` din politica de confidențialitate.
- Id-ul aplicației este `com.nelo.browser` (schimbă-l în `app/build.gradle.kts` dacă vrei altul).
- APK-ul generat este de tip *debug* (instalabil direct). Pentru Google Play ai nevoie de un build *release* semnat cu cheia ta.
