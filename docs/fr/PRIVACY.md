# Politique de confidentialité

Si cette traduction et le texte anglais diffèrent, c'est le texte anglais qui s'applique.

Hed Recorder, par Solvaris. Dernière modification : 25 décembre 2026.

[English](../../PRIVACY.md)

**En bref :** nous ne recevons rien de vous. Hed fonctionne sans compte, sans serveur à nous, sans publicité, sans statistiques d'utilisation et sans rapports de plantage automatiques. Les enregistrements restent sur votre téléphone, sauf si vous les envoyez quelque part.

## Ce qui est conservé sur votre téléphone

- Les enregistrements, transcriptions, résumés, titres, étiquettes et réglages, dans l'espace privé de l'application.
- Une deuxième copie de chaque enregistrement dans le dossier `Recordings/Hed`, pour qu'il survive à la désinstallation de l'application. Cette copie contient aussi le titre, les étiquettes, le dossier, les repères et les notes, la transcription, le résumé et les textes qui en sont tirés. Le son y est celui d'origine et le texte est entier : les passages que vous avez coupés ou masqués s'y entendent et s'y lisent encore. Elle n'est pas chiffrée, et les autres applications autorisées à lire les fichiers audio peuvent la lire. Vous pouvez la déplacer ou la désactiver dans « Settings ».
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
| Un enregistrement ou un texte. Avec tout dedans, un enregistrement emporte aussi son nom, son dossier, ses étiquettes, ses repères, son texte et son résumé, sans chiffrement | Une application que vous choisissez | Quand vous touchez « Share » ou « Export » |
| La liste de vos enregistrements, et ceux que vous téléchargez, avec tout dedans. Aucun enregistrement verrouillé ni passage masqué ; les passages coupés sont dedans | Un ordinateur de votre réseau, dans son navigateur | Uniquement tant que l'écran de transfert est ouvert, après avoir saisi le code affiché sur le téléphone. La connexion est chiffrée |
| Du texte sur un enregistrement, jamais le son | Une adresse web que vous avez approuvée pour une règle | Quand une règle qui utilise cette adresse s'exécute. Vous voyez un exemple de ce qui sera envoyé avant d'approuver |
| Une demande de fichier | GitHub | Quand vous touchez le bouton pour télécharger un modèle |
| Une demande de la liste des versions | GitHub | Quand vous touchez le bouton pour chercher une mise à jour |

Dans les deux derniers cas, aucune information sur vous ni sur vos enregistrements n'est envoyée. Comme tout site web, GitHub voit votre adresse IP. Sa propre politique s'applique : https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement

Un enregistrement avec tout dedans, téléchargé dans le navigateur ou envoyé avec « Share », est un seul fichier : le son avec son nom, son dossier, ses étiquettes, les repères et les notes, la transcription, le résumé et les textes qui en sont tirés. Le fichier n'est pas chiffré. Il indique aussi quand l'enregistrement a été fait (date, heure et fuseau horaire) et quand il a été mis en pause ou interrompu. Les passages que vous avez coupés sont dedans aussi, son et mots, et un lecteur ordinaire les fait entendre. Les passages masqués n'y sont jamais : une tonalité les remplace, leurs mots sont remplacés dans le texte et leurs repères sont retirés, et un enregistrement qui contient des passages masqués part sans son résumé ni les textes qui en sont tirés. Les caractéristiques de la voix des personnes n'y sont pas. Les enregistrements verrouillés ne sont pas envoyés de cette façon.

Un service qui conserve votre sauvegarde reçoit vos identifiants pour ce service et des fichiers chiffrés, que seule votre clé de récupération ouvre. Il ne peut pas voir ce qu'ils contiennent, mais il voit leur nombre, leur taille, le moment où ils arrivent et l'adresse IP de votre téléphone. Quand vous ajoutez ou testez un emplacement, Hed y envoie aussi un minuscule fichier de test, qui ne contient rien sur vous, puis le supprime. La politique du service s'applique. Dropbox et Google Drive ne sont présents que dans les versions de Hed compilées avec eux.

« Settings » contient la liste de ce que Hed a envoyé par le réseau : à votre ordinateur (y compris chaque enregistrement qu'un ordinateur télécharge dans son navigateur), aux services qui conservent votre sauvegarde et aux adresses des règles. Les partages, les exports, les fichiers de test, les fichiers qu'une règle ou une sauvegarde écrit dans un dossier et la liste des enregistrements affichée par le navigateur n'y figurent pas. Android lui-même peut afficher ou conserver certaines choses selon ses propres réglages, par exemple les notifications.

## Autorisations

- **Microphone :** pour enregistrer, pour un test de trois secondes avant un enregistrement quand vous le demandez, et pour l'enregistrement rétroactif (« Look-back recording »), uniquement tant qu'il est activé. Dans ce mode, le micro reste ouvert et Hed garde au plus les cinq dernières minutes, uniquement en mémoire vive. Elles sont intégrées au prochain enregistrement, que ce soit vous ou l'une de vos règles qui le lance ; sinon, elles sont effacées. Hed affiche une notification pendant tout l'enregistrement et tant que l'enregistrement rétroactif est activé, sauf si vous avez désactivé ses notifications.
- **Notifications :** pour montrer que l'enregistrement est en cours et pour l'arrêter.
- **Empreinte digitale ou code du téléphone :** pour ouvrir ce que vous avez verrouillé. Hed ne les voit jamais, il reçoit seulement le oui ou le non d'Android.
- **Internet et réseau local :** uniquement pour ce qui figure dans le tableau ci-dessus, et pour recevoir les fichiers que vous envoyez depuis un ordinateur tant que l'écran de transfert est ouvert.
- **Fichiers audio :** uniquement si vous demandez à récupérer les enregistrements d'une installation précédente.
- **Agenda, Bluetooth, alarmes exactes :** uniquement si vous créez une règle qui en a besoin.
- **État du réseau :** pour savoir si vous êtes en Wi-Fi et si la connexion est limitée. Une sauvegarde vers un service attend une connexion non limitée (en général le Wi-Fi), sauf si vous autorisez les données mobiles ; un modèle n'est téléchargé depuis la page du projet que par une connexion Wi-Fi ou filaire non limitée ; et une règle peut dépendre du Wi-Fi. Pour le transfert avec un ordinateur, il sert aussi à trouver l'adresse du téléphone sur votre réseau et à tout arrêter quand ce réseau est perdu ou change.
- **Démarrage après un redémarrage ou une mise à jour :** pour sauver un enregistrement interrompu et pour reprogrammer les tâches planifiées et vos règles.
- **Travail en arrière-plan :** pour continuer à enregistrer, à lire ou à terminer un long travail quand l'écran est éteint, avec une notification.
- **Vibreur :** pour vous faire sentir qu'un enregistrement a commencé ou s'est arrêté.

## Les autres personnes dans vos enregistrements

C'est vous qui décidez de ce que vous enregistrez et de ce que vous en faites, et vous êtes responsable du respect de la loi là où vous vous trouvez. Nous n'avons pas accès à vos enregistrements : nous ne pouvons donc ni les ouvrir, ni les modifier, ni les supprimer, pour qui que ce soit.

## Suppression

Un enregistrement supprimé va dans la corbeille pendant au moins 30 jours, ou vous pouvez l'effacer tout de suite. Quand il est effacé, sa copie dans `Recordings/Hed` est supprimée aussi. La sauvegarde suivante le supprime de tous les emplacements où la sauvegarde est activée. Il y a deux exceptions. Tant qu'un autre téléphone gère une sauvegarde (ou que c'était ce téléphone avant la réinstallation de l'application), ce téléphone n'y supprime rien tant que vous n'avez pas choisi de poursuivre cette sauvegarde d'ici. Et le son qu'un autre téléphone partageant la sauvegarde a retiré de lui-même n'y est pas supprimé tant que vous ne le demandez pas. Un emplacement que vous avez désactivé ou remplacé garde ce qu'il contient jusqu'à ce que vous l'y supprimiez. Sur votre propre ordinateur, un fichier de sauvegarde supprimé est encore conservé 30 jours dans un dossier nommé `removed`. Un service peut aussi garder un certain temps les fichiers supprimés, selon ses propres réglages. Les fichiers que vous avez partagés ou exportés, ou qu'un ordinateur a téléchargés, restent là où ils sont.

Vous pouvez retirer du téléphone le son d'un enregistrement pour libérer de la place, une fois qu'une sauvegarde hors du téléphone a été relue et trouvée identique. La seconde copie que Hed connaît à ce moment-là dans la mémoire du téléphone, comme celle dans `Recordings/Hed`, est retirée aussi, et le son se trouve alors là où vous avez choisi de sauvegarder. Une copie sur une carte mémoire, dans une autre application, ou que Hed ne connaît plus (par exemple d'avant une réinstallation de l'application) y reste. Avant que le son soit retiré, un petit fichier est ajouté à cette sauvegarde, pour qu'un autre téléphone qui la poursuit n'efface pas le son. Un tel enregistrement reste dans la corbeille jusqu'à ce que vous le supprimiez vous-même.

Désinstaller l'application supprime tout ce qu'elle contient. Les copies dans `Recordings/Hed` et vos sauvegardes restent jusqu'à ce que vous les supprimiez.

## Modifications et contact

Les modifications de cette politique apparaissent dans l'historique de ce fichier. Questions : https://github.com/solvaris-studio/hed-recorder/issues. Les tickets sont publics : n'y mettez pas d'informations privées.
