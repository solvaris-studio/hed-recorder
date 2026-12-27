[English](../../CHANGELOG.md) · [עברית](../he/CHANGELOG.md) · [العربية](../ar/CHANGELOG.md) · [Deutsch](../de/CHANGELOG.md) · [Español](../es/CHANGELOG.md) · **Français** · [Português](../pt-BR/CHANGELOG.md) · [Русский](../ru/CHANGELOG.md)

# Journal des modifications

## 0.21.0

La troisième bêta publique.

**Gardez une autre copie des enregistrements que vous ne pouvez pas vous permettre de perdre.** Hed en fait une tout seul dans `Recordings/Hed`, et peut conserver une sauvegarde chiffrée.

Toutes les modifications depuis la version 0.20.0 sont ci-dessous.

### Nouveautés

- **Vos propres types d'enregistrement.** Créez-les dans « Paramètres », sous « Types d’enregistrement », et réglez la qualité et le micro de chacun. Les règles et les dossiers intelligents peuvent les utiliser. Ils sont conservés dans le fichier des paramètres et dans la sauvegarde.
- Un type que vous avez créé peut être renommé. Les règles et les dossiers intelligents qui l'utilisent suivent le nouveau nom ; les enregistrements précédents gardent l'ancien. Un type peut aussi être supprimé, et ses enregistrements gardent son nom.
- **Choisissez les types affichés sur l'écran d'enregistrement.** Chaque type a un interrupteur, et au moins un reste toujours affiché.
- **Annulez un enregistrement lancé par erreur :** un bouton corbeille sur l'écran d'enregistrement, qui demande d'abord confirmation, et un bouton « Annuler » dans la notification pendant les 30 premières secondes (ensuite, la même place est occupée par « Repère »). Le bouton « Annuler » de la notification ne demande pas confirmation.
- Un enregistrement annulé va dans la corbeille pendant 30 jours. Aucune copie n'en est faite hors de l'application, et les règles n'agissent pas sur lui.
- Quand vous revenez dans l'application après une annulation, un bandeau le signale et propose de restaurer.

### Changements

- **Transférer avec un ordinateur** a quitté le menu de la liste des enregistrements pour « Paramètres », sous « Sauvegarde et restauration ». « Retour » y ramène.
- Noms plus courts dans « Paramètres », par exemple « Transcription » au lieu de « Transcription et résumé », et « Transfert vers PC » au lieu de « Transférer avec un ordinateur ».
- La plupart des lignes d'explication ont été retirées des rangées de « Paramètres » et de la rangée de restauration de la page de sauvegarde.
- L'avertissement sur la perte de la clé des enregistrements verrouillés est désormais une ligne à part sur la page « Confidentialité ».

### Corrections

#### Enregistrement et finalisation

- La finalisation d'un enregistrement n'attend plus que toute la bibliothèque soit copiée.
- Un appui sur « Enregistrer » juste après un arrêt n'est plus ignoré : l'enregistrement démarre quand le précédent est clos.
- Un encodage qui échoue ne laisse plus de fichier à moitié écrit.

#### Règles, sauvegarde et transcription

- Ouvrir l'application n'arrête plus pour les relancer une règle ou une sauvegarde en cours.
- Une règle qui demandait d'enregistrer alors qu'un autre enregistrement était en cours est notée comme occupée dans le journal.
- Une règle en cours de modification n'est pas perdue après un verrouillage ou un enregistrement.
- Une modification apportée à un enregistrement pendant qu'une règle le lit n'est pas manquée.
- La liste des textes en attente de transcription n'en perd plus un quand deux actions la mettent à jour en même temps.

#### Partage, restauration et transfert

- Un fichier partagé vers l'application n'est plus importé de nouveau quand l'application est ouverte depuis les applications récentes.
- Une restauration prend le fichier de paramètres le plus récent.
- Un envoi depuis le navigateur attend son tour et n'échoue pas.
- Un envoi vers l'ordinateur à la maison bloqué pendant 60 secondes est arrêté.
- Le serveur de l'ordinateur à la maison dit pourquoi quand il refuse un fichier.

#### Vitesse et rapports

- Conserver la position de lecture ne fait plus relire tout l'enregistrement.
- Un rapport de plantage indique désormais l'endroit exact dans le code.


Android 12 ou plus récent, ARM 64 bits. S'installe par-dessus la 0.20.0 et conserve vos enregistrements.

Connu, aussi dans la 0.20.0 : si le téléphone s'éteint brusquement, une copie en trop peut rester dans `Recordings/Hed`, et supprimer ou verrouiller l'enregistrement ne la retire pas. Après cela, regardez dans le dossier quand vous supprimez ou verrouillez quelque chose de privé.

Connu, aussi dans la 0.20.0 : quand un emplacement de sauvegarde est activé et qu'un autre est désactivé ou retiré, la question de suppression peut encore dire que la sauvegarde sera supprimée, alors que la copie dans cet autre emplacement reste.

Pas encore vérifié : les modifications de cette version ont été essayées sur un émulateur, en hébreu et en anglais. Sur un vrai téléphone, seules la mise à jour et l'ouverture de l'application ont été vérifiées. Non vérifiés : les autres langues à l'écran, et le transfert avec un ordinateur depuis son nouvel emplacement.

## 0.20.0

La deuxième bêta publique.

**Gardez une autre copie des enregistrements que vous ne pouvez pas vous permettre de perdre.** Hed en fait une tout seul dans `Recordings/Hed`, et peut conserver une sauvegarde chiffrée.

Toutes les modifications depuis la version 0.12.0 sont ci-dessous.

### Nouveautés

#### Transférer avec un ordinateur

- Un nouvel écran, « Transférer avec un ordinateur », dans le menu de la liste des enregistrements. Un navigateur sur un ordinateur du même réseau Wi-Fi ou câblé télécharge des enregistrements depuis le téléphone et lui envoie des fichiers. Rien n'est installé sur l'ordinateur.
- L'écran affiche l'adresse complète à saisir dans le navigateur.
- La connexion est chiffrée (HTTPS) avec un certificat créé par le téléphone, le navigateur dit donc qu'elle n'est pas privée. L'écran affiche l'empreinte du certificat, à comparer avant de continuer.
- Le certificat est créé une seule fois, sa clé reste dans le magasin de clés sécurisé du téléphone, et le même port est utilisé quand il est libre : l'adresse reste la même et le navigateur peut se souvenir du téléphone.
- Un code à six chiffres affiché sur le téléphone laisse entrer un navigateur, une seule fois. Ensuite le code est masqué et « Recommencer » apparaît. Un autre navigateur qui ouvre l'adresse est invité à recommencer sur le téléphone. Cinq codes erronés arrêtent le transfert.
- Cela ne fonctionne que par Wi-Fi ou réseau câblé, et uniquement pour les appareils de ce même réseau. Jamais par les données mobiles ni dans un VPN.
- Cela ne fonctionne que tant que son écran est ouvert. Quitter l'écran, changer d'application, verrouiller, un autre écran qui le recouvre, éteindre l'écran ou lancer un enregistrement l'arrête. L'écran du téléphone reste allumé pendant ce temps.
- Il s'arrête aussi après dix minutes sans utilisation, ou quand le réseau est perdu ou change. Le téléphone dit pourquoi il s'est arrêté (pas de Wi-Fi, dix minutes d'inactivité, trop de codes erronés, ou impossible de démarrer), et propose de recommencer.
- L'écran indique s'il attend l'ordinateur, s'il est connecté, s'il envoie ou reçoit, et combien d'enregistrements ont été envoyés.
- L'écran précise que les enregistrements verrouillés ne sont pas affichés, que les passages masqués sont envoyés sous forme de tonalité, que les passages coupés voyagent aussi, et qu'il ne faut l'utiliser que sur un réseau de confiance.
- Sous Android 17, il demande l'autorisation d'accéder aux appareils du réseau local.
- La page sur l'ordinateur liste les enregistrements avec leurs noms et détails, sans ceux qui sont verrouillés. Elle signale ceux dont les passages coupés sont dans le fichier et ceux dont les passages masqués sont une tonalité. Elle est dans la langue de l'application, de droite à gauche quand il le faut.
- Vous pouvez télécharger un enregistrement, ou ceux que vous avez choisis (tous si aucun n'est choisi) en un seul fichier ZIP, `Hed.zip`, où les noms identiques sont numérotés. Chaque fichier contient son nom, ses repères, son texte et son résumé.
- Les fichiers sont envoyés au téléphone en les choisissant ou en les faisant glisser sur la page. Ils partent l'un après l'autre et attendent leur tour pendant qu'un autre transfert est en cours, et le navigateur avertit avant que vous quittiez la page en plein milieu.
- Les fichiers venant d'un ordinateur sont seulement ajoutés. Rien sur le téléphone n'est renommé ni supprimé.
- Pour chaque fichier, la page dit ce qu'il est devenu : ajouté, déjà sur le téléphone ou dans sa corbeille, sans son, illisible, pas de place, arrêté sur le téléphone, ou pas encore terminé (regardez alors sur le téléphone).
- Le téléphone prend les fichiers en charge dans une tâche en arrière-plan, qui se termine donc même après que vous avez quitté l'écran. Un fichier est refusé quand il n'y a pas assez de place, et de la place est toujours réservée pour un enregistrement en cours.

#### Partager avec tout à l'intérieur

- Un nouvel interrupteur dans la fenêtre d'exportation, « Avec tout à l’intérieur » : un seul fichier avec l'audio, le nom, le dossier, les étiquettes, les repères, les notes, la transcription, le résumé et les textes qui en sont tirés.
- Il est partagé par le menu de partage du téléphone, donc aussi par Bluetooth. Il n'y a ni format à choisir ni enregistrement dans un dossier.
- Le fichier n'est pas chiffré. La fenêtre le dit, et dit ce qu'il advient des passages coupés et masqués.
- Les passages que vous avez coupés sont dans le fichier, son et mots, et un lecteur ordinaire les lit.
- Avec des passages masqués, l'audio est refait avec une tonalité à leur place, leurs mots sont remplacés, leurs repères sont omis, et le résumé et les textes rédigés ne sont pas inclus. Un tel fichier reçoit un identifiant à lui, il n'est donc jamais pris pour l'original, et une deuxième importation du même fichier est détectée.
- Les enregistrements verrouillés, dans la corbeille ou inachevés, et ceux dont l'audio n'est pas sur le téléphone, ne sortent jamais de cette façon. Rien n'est remis si un enregistrement a été verrouillé, mis à la corbeille ou modifié pendant la création de son fichier.
- Seul ce qui est à jour voyage : ni les titres ou repères que vous avez remplacés ou supprimés, ni les tâches que vous avez rejetées.
- La progression s'affiche pendant la création des fichiers, et l'aperçu montre aussi le texte coupé.
- Hed importe un tel fichier avec ses détails, comme un nouvel enregistrement : non verrouillé, hors de la corbeille, et avec les tâches seulement comme suggestions. Ce qui ne peut pas y être lu est omis.
- Importer le fichier de Hed contenant exactement le même audio remet le son dans un enregistrement dont l'audio avait été retiré du téléphone, et sort cet enregistrement de la corbeille s'il s'y trouve. Un dossier surveillé y laisse un enregistrement mis à la corbeille, et n'exécute aucune règle sur l'audio qu'il a ramené.
- Si l'audio de l'enregistrement existant n'est pas sur le téléphone et que le fichier contient un autre audio sous le même identifiant, le fichier est importé comme un enregistrement distinct, sauf si l'enregistrement existant est verrouillé. Tant que l'audio est encore sur le téléphone, un tel fichier est signalé comme déjà présent.

#### Libérer de l'espace

- Une nouvelle page, ouverte depuis l'écran « Stockage », retire du téléphone l'audio des enregistrements que vous choisissez. Le nom, la transcription, le résumé, les notes et les repères restent.
- Elle ne propose que des enregistrements sauvegardés hors du téléphone : sur un ordinateur à la maison, un serveur ou un service cloud. Un dossier ne compte pas. Les plus gros viennent en premier, chacun avec l'endroit où il est sauvegardé, avec « Tout sélectionner » et un bouton qui indique combien d'espace sera libéré.
- Elle dit pourquoi rien ne peut être retiré, et combien d'enregistrements ont changé depuis la dernière sauvegarde, et propose « Sauvegarder maintenant ».
- Avant de retirer, elle dit que la seule copie sera dans la sauvegarde, combien de données seront téléchargées pour la vérifier, qu'il faut garder la clé de récupération, et combien des enregistrements choisis n'ont pas de transcription.
- Chaque description et chaque partie de l'audio sont relues depuis la sauvegarde et les empreintes sont comparées. L'audio n'est retiré que si l'enregistrement n'a pas changé depuis, n'est pas verrouillé et n'est pas dans la corbeille.
- La deuxième copie sur le téléphone part avec lui, ainsi qu'une plus ancienne laissée dans un autre dossier et une enregistrée via Downloads. La page signale si des copies restent sur le téléphone hors de l'application, Android vous demande de supprimer celles que vous seul pouvez supprimer, et une copie dont l'adresse est illisible est signalée.
- Le retrait et la récupération sont des tâches que l'on peut annuler. Chacune se termine par un message, par exemple combien d'enregistrements ont été retirés et combien d'espace a été libéré.
- Un enregistrement qui n'a pas été retiré est listé avec la raison : modifié depuis la sauvegarde, pas de réponse, la copie ne correspond pas, un autre téléphone gère la sauvegarde, en attente du Wi-Fi, fichier endommagé, les fichiers n'ont pas pu être modifiés, ou verrouillé, dans la corbeille ou en cours de transcription.
- L'audio revient depuis la même page, depuis le bouton dans la liste ou depuis le lecteur, avec un message clair quand il est introuvable, que la sauvegarde ne répond pas, que le Wi-Fi est nécessaire ou que la place manque. Il n'est accepté que si c'est le même fichier octet pour octet, et il est écrit à part avant de prendre sa place.
- Dans la liste, un tel enregistrement porte la mention « Audio seulement dans la sauvegarde », et son bouton de lecture devient « Récupérer l’audio ». L'ouvrir affiche un panneau à la place de l'onde, des commandes et du montage. La transcription, les notes et les repères restent.
- Exporter, partager, diviser, enregistrer comme nouveau, assembler, égaliser le volume, citer et transcrire demandent d'abord de récupérer l'audio. Il ne peut pas non plus être verrouillé avant cela.
- La transcription automatique, et la transcription d'une sélection, ignorent ces enregistrements (une sélection dit combien). Les règles qui ont besoin de l'audio les ignorent et écrivent pourquoi dans le journal.
- Dans la corbeille, un tel enregistrement n'est jamais effacé automatiquement après 30 jours, et les 30 jours recommencent quand l'audio revient. Le mettre à la corbeille l'explique, sa rangée dans la corbeille dit qu'il reste, et la question avant de le supprimer définitivement ajoute que l'audio qui n'existe que dans la sauvegarde y est aussi supprimé, et qu'il n'en restera rien. Vider la corbeille depuis l'écran « Stockage » demande la même chose.
- Les détails de l'enregistrement indiquent quand l'audio a été retiré, où il a été sauvegardé, et qu'il ne peut pas être vérifié tant qu'il n'est pas sur le téléphone.
- Une sauvegarde n'envoie, ne remplace ni ne supprime jamais l'audio conservé d'un tel enregistrement. Elle continue de mettre à jour sa description, et il est marqué comme détenant la seule copie.
- Chaque emplacement de sauvegarde signale quand un audio retiré ne s'y trouve plus (et demande de l'attention), combien d'enregistrements n'y ont pas été envoyés parce que leur audio n'est pas sur le téléphone, et combien de ceux que vous avez supprimés ici sont encore conservés pour un autre téléphone, avec « Supprimer aussi de cette sauvegarde ». Ce oui ne couvre que les enregistrements sur lesquels on vous a interrogé.
- Une restauration remet seulement l'audio dans les enregistrements qui sont sur le téléphone sans lui, et n'y change rien d'autre.
- Avant qu'un emplacement de sauvegarde ou la sauvegarde soit désactivé, que l'ordinateur soit déconnecté ou qu'un autre soit associé, ou qu'une nouvelle sauvegarde ou une sauvegarde chiffrée soit lancée, l'application dit combien d'enregistrements ont un audio qui n'existe que là.
- Une nouvelle sauvegarde, le chiffrement ou une nouvelle clé sont retenus tant qu'un audio retiré ne se trouve que dans la sauvegarde actuelle. « Lancer quand même » demande une seconde fois. La clé de la sauvegarde précédente est conservée, l'audio peut donc toujours en revenir, et la suppression d'un tel enregistrement indique qu'il n'y est pas supprimé.
- Un téléphone qui reprend une sauvegarde n'efface pas l'audio que l'autre téléphone a retiré de lui-même.
- Si deux téléphones utilisent une même sauvegarde, mettez d'abord les deux à jour : la version 0.12.0 ne sait pas que l'autre téléphone a retiré l'audio, et peut encore le supprimer de la sauvegarde.

#### Dossiers intelligents

- Un dossier intelligent est une recherche enregistrée dont le contenu se met à jour tout seul. On crée, renomme, modifie et supprime les dossiers intelligents sur la page « Dossiers et étiquettes ». En supprimer un ne retire que la recherche.
- Conditions : des mots (chacun doit figurer dans le nom, le type d'enregistrement, le dossier, les étiquettes, la date, le résumé ou la transcription), des étiquettes qui doivent toutes être présentes, l'un de plusieurs types d'enregistrement (aussi les enregistrements importés et modifiés), un dossier, les favoris uniquement, une date (n'importe quand, les 7, 30 ou 365 derniers jours, ou entre deux dates), et la durée minimale et maximale en minutes.
- Il n'est pas enregistré sans un nom et au moins une condition, avec un nom déjà utilisé, ou avec une plage de durées ou de dates à l'envers.
- La page indique combien d'enregistrements chacun trouve et leur durée totale. Chacun est aussi un bouton au-dessus de la liste des enregistrements qui se combine avec les autres filtres, et le toucher sur la page ouvre la liste filtrée par lui. La recherche par le sens reste à l'intérieur.
- « Les derniers jours » avance avec la date. Les enregistrements verrouillés et la corbeille n'apparaissent jamais.
- Renommer un dossier ou une étiquette met à jour les dossiers intelligents qui les cherchent (annuler les remet), et en retirer un avertit quels dossiers intelligents ne trouveront plus rien.
- Ils font partie de la sauvegarde et du fichier des paramètres, et reviennent des deux. Celui qui est illisible est ignoré.

#### Langues

- Les écrans sont désormais aussi en espagnol, arabe, russe, français, allemand et portugais du Brésil, huit langues en tout. La transcription reste pour l'hébreu.
- Une langue peut être choisie pour Hed seul dans les paramètres de langue par application d'Android.
- Les étiquettes d'une règle peuvent aussi être séparées par une virgule arabe.

#### Également nouveau

- Chacun des boutons de repère, de note, de nom, de texte en direct et de micro de l'écran d'enregistrement peut être masqué dans « Paramètres ». Pause et arrêt restent toujours, et un bouton de repère masqué laisse sa place vide, pour qu'ils ne bougent pas. Le choix fait partie du fichier des paramètres et de la sauvegarde.
- Une nouvelle alerte, « Pas d’enregistrement en Bluetooth », signale quand le micro Bluetooth choisi n'est pas utilisé, pendant que l'application continue de le solliciter.
- Les transcriptions, résumés et autres textes que vous avez demandés sont désormais placés dans une file d'attente enregistrée. Ils ne sont plus perdus quand l'application est fermée ou que le téléphone redémarre : ils reprennent à l'ouverture de l'application, et aussi pendant que le téléphone charge avec assez de batterie.
- Une demande que l'ordinateur à la maison n'a pas pu prendre parce qu'il était absent, occupé, plein ou défaillant est conservée et refaite plus tard. Une demande qu'il a tentée sans réussir est envoyée trois fois puis marquée comme échouée. Une demande lancée trois fois sans résultat attend « Réessayer ».
- Quand le temps quotidien qu'Android accorde aux tâches longues est épuisé, ce qui est terminé est conservé, le reste n'est pas annulé et reprend à l'ouverture de l'application, et un message le dit. « Réessayer » sur une notification, quand Android ne laisse pas le travail démarrer, conserve la demande jusqu'à l'ouverture de l'application.
- Un message vocal partagé ouvert dans « Transcrire sans conserver » passe en tête de la file.
- Avec un lecteur d'écran, la barre de progression du lecteur propose de sauter du nombre de secondes choisi et d'aller au repère ou à l'arrêt précédent ou suivant (nommé avec son heure), et dans les outils de montage aussi des pas d'une seconde et d'un dixième de seconde.
- Un lecteur d'écran lit le code de transfert chiffre par chiffre.

### Changements

- L'avertissement concernant un enregistrement en attente de finalisation dit de libérer de la place si le stockage est plein, et comporte un bouton qui ouvre le stockage du téléphone.
- L'explication du bouton de repère du casque dit qu'avec un micro Bluetooth le casque peut le traiter comme un bouton d'appel, et qu'aucun repère n'est alors ajouté.
- L'application garde 8 Mo en réserve, pour que la mise à la corbeille, l'effacement et l'actualisation de la liste fonctionnent encore sur un téléphone plein.
- Après un effacement, l'application signale quand une copie de l'enregistrement a pu rester hors d'elle.
- Vider la corbeille depuis l'écran « Stockage » pose la même question que la suppression depuis la corbeille, avec la taille.
- Les textes concernant la reprise d'une sauvegarde, le lancement d'une sauvegarde distincte et le chiffrement disent plus précisément ce qui est renvoyé et ce qui ne reste que dans l'ancienne sauvegarde, et qu'une ancienne sauvegarde non chiffrée le reste.
- Le message sur une clé de récupération perdue dit de commencer par récupérer l'audio qui n'est que dans la sauvegarde, avec la clé que vous avez notée.
- La page de la reconnaissance vocale dit que la transcription est conçue pour l'hébreu.
- Dans la fenêtre des locuteurs, déplacer un paragraphe vers un autre locuteur ressemble à une action et se lit comme telle, avec une flèche, et non comme une case à cocher.
- Supprimer une règle fait aussi oublier quels fichiers de son dossier surveillé elle avait vus ou essayés.
- La partie de l'onde sonore pas encore lue est plus facile à voir, aussi dans la barre de progression, et un silence sur l'onde de l'enregistrement a une ligne en dessous, pour ne pas dépendre de la seule couleur.

### Corrections

#### Enregistrement et finalisation

- Terminer une finalisation, activer ou désactiver l'enregistrement rétroactif, ou un démarrage raté ne retire plus la protection (la notification et le maintien du processeur éveillé) d'une autre finalisation encore en cours.
- Une finalisation va jusqu'au bout même quand Android ferme le service d'enregistrement.
- Un enregistrement lancé depuis le widget ou la tuile juste au moment où une finalisation s'achevait n'est plus arrêté par le nettoyage de celle-ci, et démarrer juste après un arrêt n'entre plus en collision avec l'arrêt.
- Un enregistrement qui n'a pas pu être transformé en fichier ne manque plus en silence. Les onglets d'enregistrement et de liste indiquent combien attendent d'être finalisés, avec un appui pour réessayer, et une notification le dit.
- Une finalisation qui a échoué faute de place est retentée après que de la place a été faite.
- L'application ne dit plus que tout est enregistré tant qu'une finalisation est en attente ou a échoué. Elle ne dit qu'un enregistrement interrompu a été conservé que s'il l'a vraiment été, et retire un avis antérieur « conservé jusqu'ici » quand la finalisation échoue.
- Appuyer sur « Enregistrer » avec un stockage complètement plein indique qu'il n'y a pas de place au lieu de faire planter l'enregistreur, et un enregistrement qui ne démarre pas ne laisse aucun dossier vide.
- Une erreur inattendue en terminant un enregistrement ne tue plus l'enregistreur, ce qui pouvait emporter un enregistrement en cours, et ne le refait plus à chaque démarrage de l'application.
- Les morceaux audio bruts ne sont supprimés qu'après lecture des détails de l'enregistrement terminé.
- La tâche en arrière-plan qui sauve les enregistrements inachevés n'attend plus indéfiniment quand l'un d'eux ne peut pas être enregistré.
- L'écriture d'un petit fichier qui échoue sur un disque plein ne laisse plus son fichier temporaire.
- Un enregistrement ou un enregistrement rétroactif demandé avant que le micro soit autorisé démarre quand même si l'écran a été reconstruit entre-temps, par exemple en tournant le téléphone.
- Avec une grande bibliothèque, appuyer sur « Enregistrer » n'attend plus la recherche d'enregistrements inachevés.
- L'alerte « rien n'a été entendu » ne se déclenche plus à l'instant où un long appel se termine.
- Un enregistrement en pause laisse le téléphone se mettre en veille, sauf si une heure d'arrêt est fixée, au lieu de vider la batterie.
- Un écran d'enregistrement réduit reste réduit quand on tourne le téléphone.

#### Micro et Bluetooth

- Choisir un micro Bluetooth ouvre désormais la liaison vocale Bluetooth, le son vient donc de lui et non du micro du téléphone.
- Un micro choisi qui se déconnecte puis revient, ou qui est pris par un appel, est redemandé.
- Les règles qui commencent par un appareil Bluetooth ne fonctionnaient pas sur un vrai téléphone, car l'application ne recevait pas les événements de connexion et de déconnexion. C'est désormais le cas, et un appareil avec deux types de liaison compte une seule fois.

#### Un téléphone plein

- Mettre à la corbeille, supprimer définitivement, renommer, marquer comme favori et modifier des repères sur un téléphone plein indiquent qu'il n'y a pas de place au lieu de planter.
- Ouvrir l'application avec un stockage plein ou endommagé ne la fait plus planter pendant qu'elle vide l'ancienne corbeille. Une liste illisible indique que le stockage est plein au lieu de paraître vide, et la liste ainsi que les autres vues en direct réessaient.
- La lecture ne fait plus planter l'application quand la position d'écoute ne peut pas être conservée.
- Enregistrer une règle, un paramètre, le modèle de nom de fichier ou un choix de son, et ajouter ou retirer un mot du dictionnaire, indiquent qu'il n'y a pas de place et laissent la page ouverte au lieu de planter. La page de la règle ne se ferme qu'une fois la règle écrite.
- La correction d'un mot est conservée même quand le dictionnaire ne peut pas l'apprendre.
- Quand plusieurs enregistrements sont mis à la corbeille, verrouillés ou effacés ensemble, l'échec de l'un n'arrête plus les autres. Une écriture ratée pendant le verrouillage ne laisse plus d'autres enregistrements non verrouillés ni leurs noms dans les notifications.
- Un enregistrement depuis le widget ou la tuile n'est plus refusé faute de place à cause de ce qu'a laissé une importation, une transcription ou un transfert de modèle interrompu : ces restes sont d'abord supprimés. Ils le sont aussi quand une finalisation ne trouve pas de place.

#### Fichiers de travail et tâches longues

- Les fichiers de travail de la restauration, du montage, de l'assemblage, de l'importation, de la transcription rapide, de la transcription sur le téléphone et de l'envoi du son à l'ordinateur à la maison ne sont plus dans le cache qu'Android vide quand la place manque. Un enregistrement ne peut donc plus sortir avec une partie de son son manquante, et une restauration ne peut plus annoncer une réussite pour un enregistrement qui a perdu son son.
- Lancer une autre tâche longue ne supprime plus le dossier dans lequel une importation en cours, ou une importation par une règle, écrit encore.
- La notification « en cours » ne reste plus bloquée après la fin du travail, avec un bouton « Annuler » qui ne la retire pas.
- Une deuxième tâche longue ne peut plus s'exécuter à côté de la première et partager sa barre de progression et son bouton « Annuler ».
- Les transcriptions que le téléphone avait mises lui-même en attente pour le temps de charge ne continuent plus à consommer la batterie après qu'il est débranché.
- Quand le temps quotidien qu'Android accorde aux tâches longues est épuisé, le service s'arrête de lui-même : Android ne ferme donc plus l'application pour l'avoir laissé tourner, et la notification de progression ne revient pas.

#### Corbeille, suppression et copies

- Une horloge de téléphone qui saute en avant ne vide plus la corbeille d'un coup. Un enregistrement n'est effacé qu'après avoir été trouvé expiré deux fois, à trois jours d'écart, il reste donc environ trois jours de plus.
- La suppression définitive d'un seul enregistrement est demandée avec des mots au singulier.
- Les questions de mise à la corbeille et de suppression ne promettent plus qu'une sauvegarde sera supprimée alors qu'elle est conservée parce qu'un autre téléphone la gère. Quand aucune sauvegarde n'est activée, elles ne disent pas qu'une sauvegarde sera supprimée, et avertissent que réactiver la même sauvegarde peut y supprimer ces enregistrements.
- « Chaque enregistrement a une copie » ne s'affiche que quand c'est vrai, en comptant les enregistrements verrouillés qui n'en ont pas.

#### Montage et repères

- Ajouter, supprimer ou modifier des repères rapidement, ou avant qu'ils soient chargés, n'efface plus d'autres repères et leurs notes.
- Plusieurs coupes, masquages ou annulations d'affilée sont tous conservés.
- Diviser, enregistrer comme nouveau et assembler utilisent les modifications telles qu'elles sont écrites, et signalent l'échec si elles sont illisibles, au lieu de créer un enregistrement sans les coupes ni les passages masqués.

#### Sauvegarde et restauration

- La sauvegarde automatique, et la transcription pendant la charge, continuent de fonctionner après un redémarrage du téléphone ou une mise à jour de l'application sans que l'application soit ouverte.
- Un enregistrement fait depuis le widget ou la tuile sans ouvrir l'application est sauvegardé peu après.
- Une restauration qui active la transcription pendant la charge la planifie immédiatement.
- Écouter un enregistrement ne le marque plus comme modifié, il n'est donc plus sauvegardé ni recopié pour cela.
- Restaurer une sauvegarde sur un téléphone qui a déjà ses propres enregistrements ne change plus le type d'enregistrement choisi.
- Une restauration qui manque de place laisse le téléphone poursuivre avec cette même sauvegarde, pour que les nouveaux enregistrements n'en soient pas privés, et le dit.
- L'explication sur l'ordinateur d'une autre personne n'apparaît dans la fenêtre de chiffrement que lorsqu'un tel emplacement a demandé le chiffrement.
- Un certificat modifié de l'ordinateur à la maison est signalé sur son emplacement de sauvegarde, avec un bouton pour se reconnecter. Une autorisation manquante pour le réseau domestique n'est plus signalée comme une absence de l'ordinateur.

#### Transcription et modèles

- Annuler une transcription ne fait plus échouer toutes les autres en attente.
- Une transcription dont le fichier son temporaire disparaît ne tourne plus en boucle indéfiniment. Elle échoue, et peut être retentée.
- L'annulation prend effet aussi pendant les longs passages où personne ne parle.
- Un morceau de son illisible n'est plus traité comme du silence, avec ses mots absents de la transcription.
- Une très longue transcription n'abandonne qu'après que le moteur est mort trois fois sans progrès entre-temps, et non trois fois au total.
- Redemander un texte pendant qu'il est encore en train de s'arrêter après « Annuler » n'est plus ignoré, et annuler juste au moment où une transcription se termine ne laisse plus son résumé automatique s'exécuter.
- Les enregistrements qui attendent que vous choisissiez un modèle sont quand même transcrits si l'écran a été reconstruit entre-temps.
- Un fichier de modèle à moitié téléchargé ou vide ne prend plus la place du modèle qui fonctionne, et un bon fichier n'est pas rejeté parce que son premier morceau arrive très petit.
- La fenêtre et la notification de téléchargement nomment le modèle en cours de récupération (texte en direct, recherche par le sens ou un fichier), et non toujours le modèle vocal.
- La fenêtre d'un message vocal partagé indique que la transcription a été arrêtée (aussi après « Annuler » sur la notification), et propose de réessayer, au lieu d'une barre de progression sans fin. Quand Android a fermé l'application et que la fenêtre revient, elle relit le message.

#### L'ordinateur à la maison

- Un ordinateur occupé, plein, en échec ou qui présente un certificat modifié (avec le conseil de se reconnecter, et l'avertissement que quelqu'un se fait peut-être passer pour lui) est signalé comme tel, et non comme absent. Un fichier son illisible sur le téléphone n'est plus imputé à l'ordinateur.
- L'association avec un code périmé, ou sans l'autorisation d'accéder aux appareils à proximité, dit lequel de ces deux problèmes se pose.
- La récupération du modèle vocal signale quand l'ordinateur ne connaît plus le téléphone, que son certificat a changé ou que l'autorisation manque.
- Sous Android 17, les écrans de transcription, de résumé, de question et de reconnaissance vocale, ainsi qu'un message vocal partagé, demandent l'autorisation d'atteindre l'ordinateur, au lieu de simplement échouer.
- Un locuteur sans nom est envoyé à l'ordinateur et écrit dans les résumés dans la langue de la demande, hébreu ou anglais, et non dans la langue de l'écran.

#### Règles et dossiers surveillés

- Un enregistrement ou une règle illisible n'arrête plus toutes les autres règles. Cela est noté une fois dans le journal des règles.
- Une exécution des règles qui échoue est retentée plus tard. Une étape qui échoue parce que le téléphone est plein est retentée et notée dans le journal, et une règle dont l'enregistrement a échoué à mi-chemin sur un disque plein ne peut pas s'exécuter ensuite sur tous les anciens enregistrements.
- Une règle qui transcrit ou résume attend jusqu'à trois jours un ordinateur à la maison qui ne peut pas prendre le travail, en demandant de moins en moins souvent, au lieu d'échouer après quelques essais rapprochés. Les étapes en attente sont aussi réexaminées après un redémarrage du téléphone.
- Les étapes qui ont besoin des mots, comme résumer, partager, exporter le texte ou l'envoyer à une adresse, attendent que les mots existent.
- Le journal des règles dit pourquoi l'ordinateur à la maison n'a pas effectué une étape.
- Un dossier surveillé brièvement indisponible ou qui ne montre qu'une partie de ses fichiers ne les fait plus tous compter comme nouveaux, être importés de nouveau et relancer la règle. Un fichier n'est pas importé une deuxième fois quand la règle échoue juste après son importation.
- Un fichier surveillé qui n'a pas pu être pris est retenté, à intervalles croissants, jusqu'à huit fois, au lieu d'être marqué comme vu. Celui qui n'a pas trouvé de place est importé dès qu'il y en a.
- Les mots d'une règle qui représentent la date ou l'heure sont toujours remplis après un changement de langue de l'application.

#### Widget

- Un widget ajouté ou redessiné pendant un enregistrement garde ses boutons d'arrêt, de pause et de repère au lieu de paraître inactif, et son compteur repart de la bonne durée, aussi en pause.
- Ouvrir l'application redessine le widget, ses mots suivent donc un changement de langue.
- Dans le widget à deux rangées, les mots sont sous les icônes et rétrécissent pour tenir au lieu d'être coupés sur un widget étroit : « Enregistrer » et les trois types d'enregistrement au repos, pause, reprise et repère pendant l'enregistrement.

#### Écrans, rotation du téléphone et langues

- Tourner le téléphone, changer la langue ou la reconstruction de l'écran par Android conserve la sélection (sans les enregistrements disparus entre-temps), le texte de recherche (sans que le clavier surgisse), les filtres, la place dans la liste, la proposition de nommer et classer un enregistrement qui vient d'être terminé, et un lecteur ouvert depuis une notification.
- Les fenêtres ouvertes et ce qui y a été saisi restent aussi : une question, les noms, dossiers, étiquettes et locuteurs, le texte d'un repère, l'accès à un moment précis, les mots choisis, la correction d'un mot avec ses cases, les menus de vitesse, de saut, de résumé et de rédaction, les confirmations de stockage et les questions de la page « Dossiers et étiquettes ».
- Une nouvelle clé de récupération ou un nouveau code de verrouillage affiché n'est plus remplacé par un autre quand on tourne le téléphone, et votre progression dans cette fenêtre reste.
- Un nom essentiellement en hébreu mais commençant par un mot anglais se lit de droite à gauche (et reste du même côté de l'écran), un nom sans lettres (une date, un numéro de téléphone) se lit de gauche à droite, et les noms de l'enregistrement en cours, de celui en lecture et de la liste de ce qui a été envoyé vont dans leur propre sens.
- Avec un grand texte, les noms des onglets et des enregistrements occupent deux lignes, et l'onde du lecteur prend moins de hauteur.
- Le bouton sous un message de problème se place sous les mots au lieu de les comprimer sur le côté.
- Le lien vers la politique de confidentialité dans « Paramètres » ouvre la politique dans la langue de l'application. En hébreu, il ouvrait la version anglaise.
- Nommer un locuteur met aussi à jour les résumés et les textes rédigés dans une autre langue que celle de l'écran.

#### Partage et fichiers

- Partager plus de 200 enregistrements à la fois ne ferme plus l'application. Elle dit qu'on peut en partager jusqu'à 200 et suggère de les enregistrer dans un dossier, et dans les fenêtres d'exportation de l'audio et de la transcription le bouton de partage est désactivé avec la raison au-dessus. L'enregistrement dans un dossier fonctionne toujours. Si Android refuse un partage, un message s'affiche.
- Quand vous partagez depuis Hed, la liste ne propose plus de réimporter le fichier dans Hed ni de le transcrire avec Hed.
- Un fichier Hed créé ou modifié par un autre programme ne peut plus arriver verrouillé, fermé ou déjà dans la corbeille.
- Importer une copie M4A ou WAV de Hed modifiée hors de l'application n'y laisse plus l'ancienne description, ce qui faisait échouer la vérification de chaque deuxième copie du nouvel enregistrement.
- Un MP3 créé par Hed et réétiqueté par un autre programme, aussi dans l'ancien format ID3 2.3, est reconnu et ses détails sont lus correctement.

#### Lecteurs d'écran

- Le compteur du lecteur lit la durée, et pas seulement qu'on peut le toucher pour aller à un moment. Le bouton de vitesse dit la vitesse actuelle.
- Sur l'écran principal, le bouton de retour à l'enregistrement lit la durée écoulée, la barre de l'enregistrement en cours lit ce qu'elle contient, les boutons ronds d'enregistrement sont annoncés comme des boutons, et le widget dit quand l'enregistrement est en pause.
- Les boutons qui se ressemblent disent sur quoi ils agissent : annuler une modification de montage, modifier ou supprimer un repère (avec son texte et son heure), annuler dans le journal des règles (avec la règle et l'heure), accepter ou rejeter une tâche, restaurer ou supprimer dans la corbeille. Les boutons de lecture des enregistrements sans nom disent leur date et leur heure.
- Chaque entrée du journal des règles est lue comme un seul élément, avec son bouton « Annuler » à part.
- Une nouvelle clé de récupération ou un nouveau code de verrouillage est lu lettre par lettre, avec une pause entre les groupes.
- Les rangées qui s'ouvrent disent si elles sont ouvertes, comme les licences, les options d'exportation supplémentaires et les mois, et les titres sont marqués comme des titres, parmi eux le type d'enregistrement sur l'écran d'enregistrement.
- Les choix uniques sont annoncés comme tels avec leur état : types d'enregistrement, ordre de tri, listes de dossiers, formats d'exportation de l'audio et des transcriptions, durées de l'enregistrement rétroactif, boutons de la page des tâches, et boutons, appareils et adresses de l'éditeur de règles. Le menu du micro dit lequel est utilisé, et les jours de la semaine sont lus avec leur nom complet.
- Les rangées sur lesquelles on peut appuyer sont annoncées comme des boutons : repères, enregistrements et leur fenêtre de tri, dossiers et étiquettes, noms des locuteurs, cartes de règles, rangées de stockage, textes rédigés et lignes de résumé, passages cités dans les réponses, et la ligne qui dit qu'un enregistrement a été conservé, qui est aussi plus haute.
- Les éléments du test préalable qui demandent votre attention ont un signe d'avertissement, et pas seulement une autre couleur, et sont lus comme demandant votre attention.
- Un paragraphe de transcription indique quand des mots y ont été coupés, sont masqués au partage ou peuvent être erronés. La barre d'actions pour les mots choisis est une zone distincte de l'écran.
- On est averti quand quelque chose apparaît de lui-même : la sauvegarde examinée avant une restauration, une clé ou un code erroné, un échec du texte en direct, le texte d'un message vocal partagé prêt, ou aucune parole trouvée.

### Vie privée et sécurité

- La bibliothèque d'IA intégrée à l'appareil est revenue d'ONNX Runtime 1.32.0 à 1.28.0, l'application ne contient donc plus le code de télémétrie de Microsoft. Dans la 0.12.0, la partie qui le démarre avait été retirée, et aucune connexion venant de lui n'avait été observée.
- L'application ne déclare aucune nouvelle autorisation. Les autorisations réseau servent désormais aussi au transfert, et l'application n'accepte de connexions que lorsque l'écran de transfert est ouvert.
- Les repères situés dans des passages masqués ne sont plus reportés dans un enregistrement créé en divisant, en assemblant ou en enregistrant comme nouveau.
- Un nouvel enregistrement créé à partir d'un autre comportant un passage masqué n'est plus nommé d'après le titre que le résumé lui avait donné.
- Un passage masqué qui atteint la fin d'un enregistrement couvre aussi les tout derniers sons et mots.
- La liste de ce qui a été envoyé n'enregistre un envoi qu'après que l'ordinateur a répondu comme étant celui qui est associé, et rien quand l'autorisation manque et que rien n'a quitté le téléphone. Chaque enregistrement qu'un ordinateur télécharge est inscrit avant le départ de son premier octet.
- La file d'attente des textes ne contient que des identifiants d'enregistrements et aucun mot, les messages de « Transcrire sans conserver » n'y sont jamais écrits, et une demande est abandonnée si son enregistrement a entre-temps été mis à la corbeille ou verrouillé.
- La politique de confidentialité, dans toutes ses langues, dit désormais que la deuxième copie dans `Recordings/Hed` contient le son d'origine et le texte entier : les passages que vous avez coupés ou masqués s'y entendent et s'y lisent encore.
- Elle décrit le transfert avec un ordinateur et le fichier avec tout à l'intérieur : non chiffré, avec les passages coupés et avec la date, l'heure, le fuseau horaire et les pauses, jamais avec les passages masqués ni les données vocales, et restant là où il a été enregistré même après que vous avez supprimé l'enregistrement.
- Elle décrit le retrait de l'audio après vérification d'une sauvegarde : la deuxième copie part avec lui, l'enregistrement reste dans la corbeille jusqu'à ce que vous le supprimiez, un petit fichier est ajouté à la sauvegarde, et les copies que Hed ne suit plus restent.
- Elle nomme les deux cas où une suppression sur le téléphone ne supprime pas dans une sauvegarde : un autre téléphone la gère (tant que vous n'avez pas choisi de poursuivre cette sauvegarde depuis ce téléphone), ou un autre téléphone a retiré cet audio de lui-même. Et que la corbeille garde un enregistrement au moins 30 jours.
- Elle explique désormais des autorisations que l'application avait déjà : l'état du réseau, le démarrage après un redémarrage ou une mise à jour, le travail en arrière-plan et la vibration.

### Sous le capot

- Le transfert est un petit serveur HTTPS à l'intérieur de l'application, dans le seul endroit qui ouvre des connexions réseau et qui est désormais aussi le seul à écouter. Il écoute sur le port 8765 ou un port aléatoire, limite le nombre de connexions ouvertes, la taille et la lenteur d'une requête et la durée pendant laquelle rien ne peut bouger, et envoie des en-têtes de sécurité stricts au navigateur ainsi qu'une politique de sécurité du contenu. Les téléchargements sont de simples liens qui s'ouvrent dans un nouvel onglet.
- Les noms des fichiers entrants sont nettoyés, et un seul transfert de données s'exécute à la fois.
- Une description dans un fichier entrant plus longue que 32 Mio ou que le fichier lui-même est refusée, les titres sont coupés à 200 caractères et débarrassés des caractères de contrôle, une description illisible d'un autre programme est retirée, et les fichiers reçus à moitié sont supprimés.
- L'enregistreur ne change d'état que sur un seul fil d'exécution, ce qui ferme les situations de concurrence entre la finalisation, le démarrage et l'arrêt. Une finalisation qui survit au service est affichée comme en cours et n'est pas reprise une deuxième fois.
- Les événements Bluetooth ont leur propre récepteur, les textes en attente ont leur propre tâche pour le temps de charge, et les restes sont supprimés au démarrage de l'application.
- La base de données de la bibliothèque est passée de la version 6 à la 7. Un enregistrement sans son audio est marqué dans `away.json`, avec l'empreinte de l'audio, sa taille et les emplacements de sauvegarde, et aucune deuxième copie n'en est refaite. Les dossiers intelligents sont conservés dans `smart.json`, où un fichier endommagé est mis de côté sans être écrasé, et les champs inconnus sont conservés.
- Les mentions de tiers correspondent à ce que contient ONNX Runtime 1.28.0.
- Les versions de publication sortent identiques d'une compilation à l'autre, en préparation de F-Droid. La version de publication est réduite mais n'est plus optimisée, et le paquet de l'application n'est pas découpé par langue.
- Les modules de code sont regroupés dans les dossiers `core/` et `features/`, avec les mêmes noms.

### Le serveur de l'ordinateur à la maison

- Après avoir répondu qu'il est occupé ou qu'il n'a pas de place, le serveur reçoit le reste de l'envoi, pour que le téléphone obtienne la réponse au lieu d'une connexion rompue.


Android 12 ou plus récent, ARM 64 bits. S'installe par-dessus la 0.12.0 et conserve vos enregistrements.

Connu, aussi dans la 0.12.0 : si le téléphone s'éteint brusquement, une copie en trop peut rester dans `Recordings/Hed`, et supprimer ou verrouiller l'enregistrement ne la retire pas. Après cela, regardez dans le dossier quand vous supprimez ou verrouillez quelque chose de privé.

Connu : quand un emplacement de sauvegarde est activé et qu'un autre est désactivé ou retiré, la question de suppression peut encore dire que la sauvegarde sera supprimée, alors que la copie dans cet autre emplacement reste.

Pas encore vérifié : la plupart des nouveautés n'ont été essayées que sur un émulateur (sur un vrai téléphone : la mise à jour depuis la 0.12.0, le transfert avec un ordinateur et le widget). Pas vérifiés non plus : les téléphones pliables, les micros Bluetooth et USB, les règles Bluetooth, l'envoi par Bluetooth, TalkBack, la restauration d'une sauvegarde sur un vrai téléphone, de vrais services Nextcloud et S3, et les nouvelles langues par des personnes qui les parlent. Ces corrections n'ont même pas été essayées sur un émulateur : Android qui vide son cache pendant une tâche longue, des repères touchés en succession rapide, et la corbeille après un saut de l'horloge. En cas de problème, ouvrez un [ticket](https://github.com/solvaris-studio/hed-recorder/issues), sans enregistrements ni transcriptions.

## 0.12.0

La première bêta publique.

**Gardez une autre copie des enregistrements que vous ne pouvez pas vous permettre de perdre.** Hed en fait une tout seul dans `Recordings/Hed`, et peut conserver une sauvegarde chiffrée.

- Android 12 ou plus récent, ARM 64 bits.
- Sauvegarde chiffrée vers un dossier, vers votre propre ordinateur, ou vers un stockage Nextcloud, WebDAV ou S3 de votre choix. Désactivée tant que vous ne l'activez pas.
- La transcription a besoin d'un modèle de 874 Mo. Hed le télécharge quand vous touchez le bouton, uniquement en Wi-Fi.
- La partie qui s'exécute sur un ordinateur à la maison est expérimentale.

Pas encore vérifié : les téléphones pliables, les micros Bluetooth et USB, et une passe d'écoute complète avec TalkBack. En cas de problème, ouvrez un [ticket](https://github.com/solvaris-studio/hed-recorder/issues), sans enregistrements ni transcriptions.
