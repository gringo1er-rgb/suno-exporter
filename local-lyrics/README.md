# Suno Paroles pour Android

Application installable séparément de Suno Exporter (`fr.delaguila.sunoparoles`, Android 10+). Elle traite uniquement les fichiers audio locaux non protégés : aucun compte, cookie, ni téléchargement de flux audio. Le bouton de récupération des paroles consulte uniquement la page publique Suno du morceau identifié par son URL ou par le `clip_id` du TXT.

1. Dans **Choisir les fichiers**, sélectionner un M4A, un WAV ou un MP3 et, s’ils existent, le TXT et le LRC correspondants. On peut aussi ajouter le TXT ou le LRC ensuite.
2. Si le TXT n’a pas les paroles, appuyer sur **Récupérer les paroles publiques**, ou coller le texte. Le bouton **Caler les lignes à l’écoute** permet d’ajouter des repères manuellement si aucun fichier ne les fournit. La récupération en ligne ne récupère pas d’horodatage.
3. **Exporter MP3 + TXT + LRC** écrit dans `Téléchargements/SunoParoles`. Le texte complet est en `USLT`, les repères en millisecondes en `SYLT`. Le LRC n’est créé que s’il existe des repères. Les sources ne sont jamais modifiées.

## Build et tests

`ANDROID_HOME=/opt/android-sdk /opt/gradle-8.11.1/bin/gradle testDebugUnitTest assembleDebug`

Pour le build release signé, utiliser les variables `SUNOEXP_SIGNING_FILE` et `SUNOEXP_SIGNING_PASSWORD` avec `assembleRelease`.
