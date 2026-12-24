# Hed Recorder (הד)

Un enregistreur vocal pour Android qui ne perd jamais un enregistrement, transcrit l'hébreu parlé directement sur le téléphone et vous laisse le contrôle de tout.

[English](README.md)

**Ceci est une bêta publique.** Gardez une autre copie des enregistrements que vous ne pouvez pas vous permettre de perdre. L'application peut en faire une toute seule.

## Ce que fait l'application

- **Elle enregistre en toute sécurité.** Chaque seconde est écrite sur le disque au moment où elle est prononcée. Si le téléphone s'éteint ou si l'application est fermée de force, l'enregistrement est là à la prochaine ouverture.
- **Elle transcrit sur le téléphone.** Pas de service cloud, pas de compte. Touchez un mot pour l'écouter. La transcription est conçue pour l'hébreu, y compris les termes anglais qui s'y mêlent.
- **Elle retrouve ce que vous cherchez.** Recherche par titre, par étiquette, par date ou par n'importe quel mot prononcé.
- **Elle modifie sans rien abîmer.** Coupez, divisez, assemblez et égalisez le volume. L'original ne change jamais.
- **Elle exporte** le son en M4A, MP3, Opus, FLAC et WAV, et le texte en TXT, Markdown, DOCX, PDF, SRT, VTT et JSON.
- **Elle sauvegarde** dans un ou plusieurs emplacements : un dossier, votre propre ordinateur ou un service de votre choix (Nextcloud, un autre serveur WebDAV ou un stockage S3, ainsi que Dropbox et Google Drive dans les versions compilées avec eux). Par défaut, la sauvegarde est chiffrée sur le téléphone : un service ne reçoit jamais vos enregistrements ni vos textes en clair, et pour un dossier ou votre ordinateur vous pouvez désactiver le chiffrement.
- **Elle peut verrouiller des enregistrements.** Un enregistrement verrouillé est chiffré, et l'application ne l'ouvre qu'après vérification de votre empreinte digitale ou du code du téléphone. Un code de récupération permet de l'ouvrir sur un autre téléphone.
- **Elle suit des règles**, par exemple : quand un enregistrement se termine, le transcrire et le ranger dans un dossier.
- **En option : votre propre ordinateur à la maison** peut transcrire plus vite, distinguer les personnes qui parlent, résumer et répondre à des questions. Cette partie est expérimentale. Voir [home/](home/README.md).

Les écrans de l'application sont en hébreu et en anglais, pas en français. Il n'y a ni publicité, ni pistage, ni compte, et tout est gratuit.

## Installation

Il vous faut Android 12 ou plus récent et un téléphone ARM 64 bits, ce qui est le cas de presque tous les téléphones de ces dernières années.

1. Téléchargez `hed-<version>.apk` depuis [Releases](https://github.com/solvaris-studio/hed-recorder/releases).
2. Ouvrez le fichier. Android demande une seule fois d'autoriser l'installation depuis votre navigateur.
3. Ouvrez Hed et lisez le premier écran.

Pour les mises à jour automatiques, ajoutez `https://github.com/solvaris-studio/hed-recorder` à [Obtainium](https://github.com/ImranR98/Obtainium) et activez « Include prereleases ».

Pour vérifier que le fichier vient bien de nous, comparez son certificat de signature (SHA-256) :

```
7447d24575c5955cdd2bcb05d237737683f58b637514dcb3513fa4844d29cd00
```

C'est l'empreinte du certificat, et non celle du fichier. Pour la voir : `apksigner verify --print-certs hed-<version>.apk`, avec le programme fourni dans les build-tools du SDK Android.

## Le modèle de reconnaissance vocale

La transcription a besoin d'un modèle de 874 Mo, qui n'est pas inclus dans l'application. Dans Hed, ouvrez « Settings », puis « Transcription and summary », et touchez « Download from the project page ». Le modèle se télécharge une seule fois, uniquement en Wi-Fi. Deux modèles plus petits sont facultatifs : le texte en direct pendant l'enregistrement (72 Mo) et la recherche par le sens (123 Mo).

## Vie privée

Les enregistrements restent sur votre téléphone, sauf si vous les envoyez quelque part. La liste complète de ce qui peut quitter le téléphone, et à quel moment, se trouve dans la [politique de confidentialité](PRIVACY.fr.md).

## Enregistrement et loi

Les lois sur l'enregistrement des conversations varient d'un pays à l'autre, et certaines exigent l'accord de tous les participants. C'est à vous de vérifier ce qui s'applique dans votre cas. Hed affiche une notification pendant l'enregistrement, sauf si vous avez désactivé ses notifications, et n'a pas de mode caché.

## Compiler l'application vous-même

JDK 21, Android SDK 37.1, NDK 30.0.16248370 et SDK CMake 4.1.2. Définissez `ANDROID_HOME` sur le dossier de votre SDK, ou écrivez `sdk.dir=<folder>` dans `local.properties`. La première compilation télécharge whisper.cpp depuis GitHub.

```
git clone https://github.com/solvaris-studio/hed-recorder
cd hed-recorder
./gradlew :app:assembleDebug
```

La version debug sert uniquement aux tests : elle contient des actions de test que d'autres applications du téléphone peuvent utiliser, n'y enregistrez donc rien de réel. Pour votre téléphone, utilisez `./gradlew :app:assemblePreview`. Une version que vous compilez ne peut pas être installée par-dessus l'application officielle, et désinstaller une application supprime les enregistrements qu'elle garde en interne : sauvegardez d'abord.

Tests : `./gradlew testDebugUnitTest`. Nous testons aussi l'enregistreur en l'arrêtant de force et en coupant l'alimentation d'un émulateur en plein enregistrement : voir `scripts/`.

## Problèmes et idées

Ouvrez un [ticket](https://github.com/solvaris-studio/hed-recorder/issues). Les tickets sont publics : n'y joignez ni enregistrements ni transcriptions. Pour un problème de sécurité, voir [SECURITY.md](SECURITY.md).

## Soutenir le projet

Hed est gratuit. Si l'application vous est utile, vous pouvez la soutenir sur [Ko-fi](https://ko-fi.com/solvaris1), [Buy Me a Coffee](https://buymeacoffee.com/solvaris), [GitHub Sponsors](https://github.com/sponsors/DrummingBird1) ou [Patreon](https://patreon.com/Solvaris).

## Licence

Apache License 2.0, voir [LICENSE](LICENSE). Les travaux d'autres auteurs utilisés par Hed sont listés dans [THIRD_PARTY.md](THIRD_PARTY.md).
