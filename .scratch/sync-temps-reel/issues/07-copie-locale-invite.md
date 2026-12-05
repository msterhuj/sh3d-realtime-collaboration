# Copie locale de l'invité

Type: grilling
Status: resolved
Blocked by:

## Question

Où et sous quel nom l'invité enregistre-t-il sa copie locale (toutes les 5 minutes et à la déconnexion), qu'écrase-t-on d'une session à l'autre, comment cela se combine-t-il avec la récupération automatique de Sweet Home 3D et avec un « Enregistrer sous » manuel de l'invité ?

## Answer

Faits : [docs/research/sh3d-enregistrement-recuperation.md](../../../docs/research/sh3d-enregistrement-recuperation.md).

- **Modèle** : la copie locale est le fichier de la fenêtre de l'invité. À l'arrivée, une fois l'état complet reçu, le plugin fait trois choses :
  - il nomme la maison de la fenêtre avec le chemin de la copie locale (`setName`) ;
  - il l'écrit une première fois ;
  - il l'ajoute aux maisons récentes.

  Après la session, la fenêtre est une maison ordinaire.
- **Emplacement** : sous-dossier `Sweet Home 3D Realtime` du dossier Documents, sans question à l'arrivée.
  - Windows : `FileSystemView.getDefaultDirectory()` ;
  - macOS et Linux : `~/Documents`, sinon `~`.

  Le chemin s'affiche dans l'état de connexion.
- **Nom** : `<nom du fichier de l'hôte sans extension> <AAAA-MM-JJ HHhMM>.sh3d`, avec ` (2)`, ` (3)`… en cas de collision. On n'écrase jamais rien d'une session à l'autre. L'hôte envoie le nom de son fichier à l'arrivée, ou « Maison partagée » s'il n'a pas encore enregistré ([ticket 09](09-arrivee-et-reconnexion.md)).
- **Contenu** : l'état de la fenêtre tel quel, écritures en attente et état de vue compris.
- **Ctrl+S et « Enregistrer sous » de l'invité** : rien n'est intercepté.
  - Ctrl+S écrit la copie locale.
  - « Enregistrer sous » la déplace : les écritures suivantes vont au nouveau chemin.
- **Opérations distantes** : chez l'hôte comme chez l'invité, toute opération distante appliquée fait `setModified(true)`. SH3D propose ainsi d'enregistrer à la fermeture, et sa récupération automatique couvre le travail des autres.
- **Écriture périodique** : toutes les 5 min, si la maison est modifiée.
  1. Dans l'EDT : clone de la maison, puis `setModified(false)`.
  2. Hors de l'EDT : `HomeRecorder.writeHome` dans un fichier temporaire du même dossier.
  3. Renommage atomique en copie locale.
  4. En cas d'échec : `modified` est remis à true, l'échec s'affiche dans l'état de connexion, et l'écriture est retentée au tick suivant.

  Ni barre de progression ni dialogue. La session continue.
- **À la déconnexion** : écriture immédiate quand la session se termine sans fermer la fenêtre (départ de l'hôte, perte du réseau, sortie de session). Si la fenêtre se ferme ou que SH3D quitte, l'écriture se fait de façon synchrone dans `destroy()`, quelle que soit la réponse à « Enregistrer ? ». Le plugin ne peut pas distinguer ce cas de « Quitter », qui ne propose jamais d'enregistrer.
- **Récupération automatique de SH3D** : on n'y touche pas. Après un crash, SH3D rouvre la maison au nom de la copie locale avec la mention « [Récupéré] », hors session.
- **Limite connue** : une annulation locale recalcule `modified` à partir de champs privés et peut le remettre à false alors que des opérations distantes restent non enregistrées. Point à traiter dans la spec.
- **Version Mac App Store** : hors cible. On ne vise que les livrables SourceForge.
