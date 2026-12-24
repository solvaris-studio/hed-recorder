# Politique de confidentialité

Si cette traduction et le texte anglais diffèrent, c'est le texte anglais qui s'applique.

Hed Recorder, par Solvaris. Dernière modification : 24 décembre 2026.

[English](../../PRIVACY.md)

**En bref :** nous ne recevons rien de vous. Hed fonctionne sans compte, sans serveur à nous, sans publicité, sans statistiques d'utilisation et sans rapports de plantage automatiques. Les enregistrements restent sur votre téléphone, sauf si vous les envoyez quelque part.

## Ce qui est conservé sur votre téléphone

- Les enregistrements, transcriptions, résumés, titres, étiquettes et réglages, dans l'espace privé de l'application.
- Une deuxième copie de chaque enregistrement dans le dossier `Recordings/Hed`, pour qu'il survive à la désinstallation de l'application. Cette copie contient aussi le titre, les étiquettes, le dossier, les repères et les notes, la transcription, le résumé et les textes qui en sont tirés. Elle n'est pas chiffrée, et les autres applications autorisées à lire les fichiers audio peuvent la lire. Vous pouvez la déplacer ou la désactiver dans « Settings ».
- Les enregistrements que vous verrouillez sont chiffrés sur le téléphone et n'ont pas cette deuxième copie.
- Les caractéristiques de la voix des personnes, uniquement si vous activez la reconnaissance des personnes qui parlent. Ce sont des données biométriques. Supprimer un enregistrement supprime aussi ce que l'application en a appris, et désactiver cette fonction supprime toutes ces données du téléphone.

## Ce qui peut quitter le téléphone, et uniquement si vous le décidez

| Quoi | Destination | Quand |
|---|---|---|
| Le son et le texte | Votre propre ordinateur à la maison | Après l'avoir associé en scannant un code. La connexion est chiffrée |
| Une sauvegarde | Votre ordinateur ou un dossier de votre choix | Après l'avoir activée. Chiffrée par défaut. Les caractéristiques de la voix des personnes n'y sont incluses que si vous le demandez séparément |
| Une sauvegarde chiffrée | Un service de votre choix : Dropbox, Google Drive, Nextcloud ou un autre serveur WebDAV, ou un stockage S3 comme Backblaze B2, Cloudflare R2, Wasabi, Amazon S3 ou votre propre serveur | Après l'avoir ajouté dans « Settings ». Rien n'y est envoyé sans chiffrement. Les caractéristiques de la voix des personnes n'y sont incluses que si vous le demandez séparément |
| Tout ce que Hed conserve | Votre nouveau téléphone | Quand vous utilisez la fonction de transfert intégrée à Android pour passer à un nouveau téléphone, si elle inclut Hed. Hed ne chiffre pas ce transfert, mais les enregistrements verrouillés restent chiffrés |
| Du son ou du texte, non chiffré | Un dossier que vous choisissez pour une règle | Chaque fois que cette règle s'exécute, sans que vous ayez à toucher quoi que ce soit |
| Un enregistrement ou un texte | Une application que vous choisissez | Quand vous touchez « Share » ou « Export » |
| Du texte sur un enregistrement, jamais le son | Une adresse web que vous avez approuvée pour une règle | Quand une règle qui utilise cette adresse s'exécute. Vous voyez un exemple de ce qui sera envoyé avant d'approuver |
| Une demande de fichier | GitHub | Quand vous touchez le bouton pour télécharger un modèle |
| Une demande de la liste des versions | GitHub | Quand vous touchez le bouton pour chercher une mise à jour |

Dans les deux derniers cas, aucune information sur vous ni sur vos enregistrements n'est envoyée. Comme tout site web, GitHub voit votre adresse IP. Sa propre politique s'applique : https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement

Un service qui conserve votre sauvegarde reçoit vos identifiants pour ce service et des fichiers chiffrés, que seule votre clé de récupération ouvre. Il ne peut pas voir ce qu'ils contiennent, mais il voit leur nombre, leur taille, le moment où ils arrivent et l'adresse IP de votre téléphone. Quand vous ajoutez ou testez un emplacement, Hed y envoie aussi un minuscule fichier de test, qui ne contient rien sur vous, puis le supprime. La politique du service s'applique. Dropbox et Google Drive ne sont présents que dans les versions de Hed compilées avec eux.

« Settings » contient la liste de ce que Hed a envoyé par le réseau : à votre ordinateur, aux services qui conservent votre sauvegarde et aux adresses des règles. Les partages, les exports, les fichiers de test et les fichiers qu'une règle ou une sauvegarde écrit dans un dossier n'y figurent pas. Android lui-même peut afficher ou conserver certaines choses selon ses propres réglages, par exemple les notifications.

## Autorisations

- **Microphone :** pour enregistrer, pour un test de trois secondes avant un enregistrement quand vous le demandez, et pour l'enregistrement rétroactif (« Look-back recording »), uniquement tant qu'il est activé. Dans ce mode, le micro reste ouvert et Hed garde au plus les cinq dernières minutes, uniquement en mémoire vive. Elles sont intégrées au prochain enregistrement, que ce soit vous ou l'une de vos règles qui le lance ; sinon, elles sont effacées. Hed affiche une notification pendant tout l'enregistrement et tant que l'enregistrement rétroactif est activé, sauf si vous avez désactivé ses notifications.
- **Notifications :** pour montrer que l'enregistrement est en cours et pour l'arrêter.
- **Empreinte digitale ou code du téléphone :** pour ouvrir ce que vous avez verrouillé. Hed ne les voit jamais, il reçoit seulement le oui ou le non d'Android.
- **Internet et réseau local :** uniquement pour ce qui figure dans le tableau ci-dessus.
- **Fichiers audio :** uniquement si vous demandez à récupérer les enregistrements d'une installation précédente.
- **Agenda, Bluetooth, alarmes exactes :** uniquement si vous créez une règle qui en a besoin.

## Les autres personnes dans vos enregistrements

C'est vous qui décidez de ce que vous enregistrez et de ce que vous en faites, et vous êtes responsable du respect de la loi là où vous vous trouvez. Nous n'avons pas accès à vos enregistrements : nous ne pouvons donc ni les ouvrir, ni les modifier, ni les supprimer, pour qui que ce soit.

## Suppression

Un enregistrement supprimé va dans la corbeille pendant 30 jours, ou vous pouvez l'effacer tout de suite. Quand il est effacé, sa copie dans `Recordings/Hed` est supprimée aussi. La sauvegarde suivante le supprime de tous les emplacements où la sauvegarde est activée. Un emplacement que vous avez désactivé ou remplacé garde ce qu'il contient jusqu'à ce que vous l'y supprimiez. Sur votre propre ordinateur, un fichier de sauvegarde supprimé est encore conservé 30 jours dans un dossier nommé `removed`. Un service peut aussi garder un certain temps les fichiers supprimés, selon ses propres réglages. Les fichiers que vous avez partagés ou exportés restent là où ils sont.

Désinstaller l'application supprime tout ce qu'elle contient. Les copies dans `Recordings/Hed` et vos sauvegardes restent jusqu'à ce que vous les supprimiez.

## Modifications et contact

Les modifications de cette politique apparaissent dans l'historique de ce fichier. Questions : https://github.com/solvaris-studio/hed-recorder/issues. Les tickets sont publics : n'y mettez pas d'informations privées.
