# Interface de session

Type: grilling
Status: resolved
Blocked by:

## Question

Que voit et que fait l'utilisateur pour mener une session ? Points d'entrée « Ouvrir au réseau » et « Rejoindre » (menus, saisie `IP:port` et mot de passe), liste des participants (nommage, couleur, qui est l'hôte), état de connexion (progression de l'arrivée, « Reconnexion… », abandon au bout de 2 min, échec d'écriture de la copie locale), fin de session, messages d'erreur (version de plugin ou format de fichier différent, mot de passe faux, hôte injoignable). L'hôte peut-il exclure un participant (vandalisme, budget de contenus de la maison épuisé par un seul), et qu'est-ce que cela change au protocole ? Comment les participants obtiennent-ils et installent-ils le `.sh3p` de la même version ? Faut-il prévenir un invité dont le tas risque de ne pas suffire pour la maison ([ticket 15](15-grandes-maisons.md)) ?

## Answer

Faits sur l'interface de SH3D 7.5/7.6.1 (lus dans les sources) : une action de plugin dont `MENU` nomme un menu absent crée un menu de premier niveau juste avant Aide, avec un séparateur entre chaque action ; nom, état actif et icône se mettent à jour en direct ; la barre d'outils n'affiche que des icônes ; le titre de la fenêtre est réécrit par SH3D ; `HomeView` n'offre que des dialogues modaux ; le `BorderLayout.SOUTH` du panneau de contenu du `HomePane` est libre sur tous les systèmes.

- **Menu « Session »** (avant Aide), trois actions : « Ouvrir au réseau… » / « Fermer au réseau » (une action, libellé qui change), « Rejoindre… », « Quitter la session » (actif seulement chez un invité). Rien dans la barre d'outils.
- **Nom affiché** : champ des deux dialogues, prérempli du dernier nom utilisé, sinon `user.name` (comme SH3D pour l'auteur des PDF/SVG), mémorisé dans les préférences du plugin. Pas d'unicité : les doublons s'affichent « Alice (2) » d'après l'identifiant de participant. Pas de couleur en v1 (la présence est hors périmètre).
- **Ouvrir au réseau** : dialogue nom, port (7654, mémorisé), mot de passe optionnel (jamais mémorisé). Puis contrôle des contenus de la maison (ticket 13) avec progression, qui peut refuser l'ouverture. Puis ouverture du port ; « port occupé » renvoie au dialogue. Ensuite, un dialogue liste les adresses à communiquer : chaque IPv4 non locale en `IP:port` avec « Copier », celle de Tailscale (100.64/10) étiquetée, et un avertissement sur la demande du pare-feu. La maison n'a pas besoin d'être enregistrée.
- **Rejoindre** : dialogue nom, `IP:port` (liste des 5 dernières adresses, port 7654 si absent), mot de passe (jamais mémorisé). Connexion abandonnée au bout de 10 s.
  - Hôte injoignable : message avec l'adresse et quoi vérifier (même réseau ou Tailscale, pare-feu de l'hôte, port), puis le dialogue se rouvre prérempli.
  - Mot de passe faux : le dialogue se rouvre avec le message. Chez l'hôte, un `AUTH` raté attend 1 s avant de répondre.
  - Version différente : les deux versions et l'URL de la page des releases, en texte copiable.
  - Puis l'arrivée du ticket 09 (nouvelle fenêtre, dialogue de progression avec « Annuler »).
- **Barre de session** : bande en bas de chaque fenêtre en session (`BorderLayout.SOUTH` du panneau de contenu du `HomePane`, jamais un `JToolBar`), absente hors session.
  - À gauche : rôle et état (« Hôte · 3 participants », « Invité chez Alice · connecté », « Reconnexion… 1:12 »).
  - Au centre, chez l'invité : chemin de la copie locale, cliquable pour ouvrir le dossier, en rouge sur échec d'écriture.
  - À droite : bouton « Session ».
- **Fenêtre « Session »** : non modale, une par fenêtre en session. En haut, les participants (hôte marqué, « vous », bouton « Exclure » chez l'hôte) ; en dessous, le journal de session.
- **Journal de session** : uniquement les événements de session (arrivées, départs, exclusions, connexion, reconnexion, abandon, écritures et échecs de la copie locale, contenus et opérations refusés, empreinte divergente, ouverture et fermeture au réseau), jamais chaque opération. Une ligne horodatée par événement, niveaux info/avertissement/erreur, pas de mode verbeux.
  - 1 000 dernières lignes en mémoire ; chaque ligne est aussi ajoutée à `Documents/Sweet Home 3D Realtime/Journaux/<nom de la maison> <AAAA-MM-JJ HHhMM>.log` (même nom que la copie locale), jamais supprimé automatiquement. C'est là que l'invité « journalise » une empreinte divergente (ticket 03).
  - Boutons « Copier » et « Ouvrir le dossier ».
  - Le journal reçoit tout ; ce qui s'affiche aussi dans la barre ou en dialogue relève du [ticket 18](18-signalements.md).
- **Exclusion** : par l'hôte, depuis la fenêtre « Session », après confirmation. Protocole : `BYE` motif `EXCLU` ; l'invité ne se reconnecte pas, garde sa fenêtre et sa copie locale, et un message l'en informe. Pas de bannissement (aucune identité stable) : pour tenir quelqu'un dehors, l'hôte ferme au réseau et rouvre avec un autre mot de passe (nouvel identifiant de maison partagée). L'exclusion ne rend pas de budget de contenus ; un budget épuisé se remet à la taille réelle de la maison par enregistrement, fermeture et réouverture.
- **Fin de session** :
  - Hôte : « Fermer au réseau » demande confirmation si des invités sont connectés, puis `BYE` à tous. Fermer la fenêtre ou quitter SH3D fait de même sans autre confirmation.
  - Invité : « Quitter la session » demande confirmation, écrit la copie locale, la fenêtre devient une maison ordinaire.
  - Fins subies chez l'invité (départ de l'hôte, abandon de la reconnexion, exclusion, refus de contenu) : dialogue modal qui nomme la cause et le chemin de la copie locale.
- **Plusieurs sessions** : une par fenêtre. « Rejoindre » toujours actif ; « Ouvrir au réseau » inactif dans une fenêtre déjà en session ; deux maisons ouvertes exigent deux ports. Rejoindre sa propre maison (127.0.0.1) fonctionne.
- **Distribution** : `.sh3p` publié dans les GitHub Releases, installé par double-clic. Ni mise à jour automatique, ni transfert du plugin par l'hôte (ce serait exécuter du code reçu).
- **Tas** : aucun avertissement préventif (pas de seuil fiable, ticket 15) ; le README explique comment donner plus de mémoire à SH3D.
- **Langues** : français et anglais dès la v1, en `ResourceBundle` suivant `UserPreferences.getLanguage()`, anglais par défaut. Les motifs de refus restent des codes dans le protocole et sont traduits à l'affichage.
- Glossaire : **Exclusion**, **Barre de session**, **Journal de session**. Pas d'ADR.
