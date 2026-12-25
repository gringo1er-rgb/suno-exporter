# Suno Exporter (Android)

Application Android moderne (Kotlin · Jetpack Compose · Material 3) pour exporter ses musiques Suno en masse, les écouter en aperçu et les convertir en MP3 taggés directement sur le téléphone.

## Nouveautés v2.0

- **Interface Jetpack Compose + Material 3** : design studio sombre & clair (avec sélecteur Système / Sombre / Clair), affichage bord à bord (edge-to-edge) et icône modernisée.
- **Bibliothèque enrichie** : pochettes d'album, barre de recherche arrondie, puces de filtrage par espace de travail, fiche détaillée par piste (tags, prompt, paroles, export rapide) et sélection conservée entre onglets.
- **Mini-lecteur persistant** : aperçu audio des pistes Suno et des fichiers locaux (M4A/WAV/MP3) avec barre de progression interactive et pause/reprise.
- **Suivi global des tâches** : bannière de progression visible depuis tous les onglets avec possibilité d'annuler un export ou une conversion en cours.
- **Gestionnaire de fichiers modernisé** : filtres par type (Tous, À convertir, MP3, Paroles), lecteur de fichiers TXT/LRC intégré, suppression avec confirmation et accès direct au dossier d'export.
- **Socle technique actualisé** : Gradle 9.1, AGP 9.0, Kotlin 2.3, Android SDK 36 (compileSdk / targetSdk 36), `minSdk 29`.

## Fonctionnalités

- **Connexion compte Suno** : ouverture de `suno.com` dans une WebView intégrée ; la session Clerk (`__session`) est captée automatiquement puis échangée contre des JWT d'accès via `clerk.suno.com`. Import manuel du cookie `__session` en solution de secours.
- **Export M4A + TXT + LRC** : récupère les droits DRM « Mango » (`POST /api/mango/rights`), déchiffre le flux (AES-GCM + AES-CTR), récupère les paroles synchronisées (`aligned_lyrics/v3` ou page publique) et enregistre dans le dossier choisi (`Téléchargements/SunoExport/` par défaut).
- **Conversion MP3** : décodage MediaCodec (Opus/AAC, gestion PCM 16/32 bits) → encodage LAME pur Java (`jump3r`, VBR q2 ≈ 190 kbps) + patch Xing/TOC → MP3 taggé ID3v2.3 (titre, artiste, album, genre, année, paroles `USLT`/`SYLT`, pochette).
- **Importer…** : permet aussi de convertir des paires M4A/WAV + TXT/LRC copiées sur le téléphone (SAF).

## Build

```bash
export ANDROID_HOME=~/Library/Android/sdk
./gradlew testDebugUnitTest assembleDebug
```

Pour un build release signé :

```bash
SUNOEXP_SIGNING_FILE=… SUNOEXP_SIGNING_PASSWORD=… ./gradlew assembleRelease
```

`minSdk 29` (Android 10) — décodeur Opus requis.

## Respect des droits

N'exportez que la musique que vous avez le droit d'exporter. L'app n'utilise que votre propre session et les endpoints que le site `suno.com` appelle lui-même.

## Licence

MIT pour le code de l'app. LAME/jump3r (LGPL 2.1) est utilisé comme dépendance Maven Central `de.sciss:jump3r:1.0.4`.
