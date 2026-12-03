# Sound

Sound est un lecteur de musique pour Android. Il lit les fichiers audio déjà sur ton téléphone et fonctionne hors ligne. Tu peux reprendre ton écoute, parcourir tes playlists et suivre tes statistiques.

[**Télécharger Sound pour Android**](https://github.com/Nolanndch/Sound/releases/latest/download/Sound.apk) · [Voir les versions et les nouveautés](https://github.com/Nolanndch/Sound/releases)

## Aperçu

<p>
  <img src="docs/media/sound-lecteur.png" alt="Lecteur Sound avec la pochette en plein écran et les commandes en verre" width="270">
  <img src="docs/media/sound-playlist.png" alt="Playlist Sound avec une mosaïque de pochettes et le titre en cours" width="270">
</p>

### Démo vidéo

Le mini-lecteur suit les gestes et réfracte les couleurs des cartes qui défilent dessous.

https://github.com/user-attachments/assets/68053bc4-9dda-4008-a7c2-a3f7aa9d4898

## Installation

Il te faut un téléphone sous **Android 10 ou plus récent**.

1. Télécharge `Sound.apk` sur ton téléphone, puis ouvre le fichier téléchargé.
2. Si Android te le demande, autorise l’installation d’applications depuis la source qui a ouvert le fichier.
3. Lance Sound et donne-lui accès à ta musique. Les titres indexés sur le téléphone apparaissent dans la bibliothèque.

Pour mettre Sound à jour, installe l’APK de la nouvelle version par-dessus l’application. Tes playlists et tes statistiques sont conservées lors d’une mise à jour.

## À l’écoute

- Bibliothèque locale, recherche par titre, album ou artiste, favoris et playlists.
- Reprise de lecture, file d’attente, lecture en arrière-plan et commandes sur l’écran verrouillé.
- Historique et statistiques d’écoute, égaliseur, minuterie et paroles synchronisées au format LRC.
- Mini-lecteur en verre. Balaye vers le haut pour l’ouvrir, puis vers le bas pour le réduire. Balaye le mini-lecteur ou la pochette pour changer de titre.

## Compiler

Le projet utilise Kotlin, Jetpack Compose et Media3. Installe le **JDK 17** et le **SDK Android 36**, puis ouvre le dépôt dans Android Studio ou lance la compilation locale.

```bash
./gradlew :app:assembleDebug
```

L’APK de développement est disponible dans `app/build/outputs/apk/debug/`. Les versions publiées et leur empreinte SHA-256 sont dans les [Releases GitHub](https://github.com/Nolanndch/Sound/releases/latest).
