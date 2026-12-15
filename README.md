# Suno Exporter (Android)

Application Android pour exporter ses musiques Suno en masse, comme
l'extension Chrome « Suno Tracks Exporter », puis les convertir en MP3
directement sur le téléphone.

## Fonctionnalités

- **Connexion compte Suno** : ouverture de suno.com dans une WebView ; la
  session Clerk (`__session`) est captée automatiquement, puis échangée contre
  des JWT d'accès via `clerk.suno.com` (comme le fait le site web).
- **Bibliothèque** : liste de toutes les pistes (workspaces `GET /api/project/me`,
  contenu via `POST /api/feed/v3`), recherche, sélection multiple.
- **Export M4A + TXT** : récupère les droits DRM « Mango »
  (`POST /api/mango/rights`), télécharge le flux chiffré, le déchiffre
  (enveloppe AES-GCM + média AES-CTR, portage Kotlin de la chaîne de
  l'extension) et enregistre `titre - artiste.m4a` + son sidecar `.txt`
  (titre, artiste, tags, modèle, durée, prompt, paroles…) dans
  `Téléchargements/SunoExport/`.
- **Conversion MP3** : décodage MediaCodec (Opus/AAC) → encodage LAME pur Java
  (jump3r, VBR q2 ≈ 190 kbps) → MP3 taggé ID3v2.3 (titre, artiste, album,
  genre, année, paroles, pochette) construit depuis le sidecar TXT.
- **Importer…** : permet de convertir aussi des paires m4a+txt copiées sur le
  téléphone depuis un PC (SAF, sans permission tout-fichiers).

## Build

```bash
export ANDROID_HOME=/opt/android-sdk
SUNOEXP_SIGNING_FILE=… SUNOEXP_SIGNING_PASSWORD=… gradle assembleRelease
```

minSdk 29 (Android 10) — décodeur Opus requis.

## Respect des droits

N'exportez que la musique que vous avez le droit d'exporter. L'app n'utilise
que votre propre session et les endpoints que le site suno.com appelle
lui-même.

## Licence

MIT pour le code de l'app. LAME/jump3r (LGPL 2.1) est utilisé comme dépendance
Maven Central `de.sciss:jump3r:1.0.4`.
