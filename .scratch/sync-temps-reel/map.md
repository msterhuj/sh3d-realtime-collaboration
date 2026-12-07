# Carte : édition temps réel d'un plan Sweet Home 3D

Label : wayfinder:map

## Destination

Une spec v1 implémentable (modèle de synchro, protocole, couverture du modèle, assets, stack), adossée au verdict du prototype de risque « déplacement de meuble synchronisé sans écho ». La suite part sur `/to-spec`.

## Notes

- Lire `GLOSSARY.md`, `docs/adr/` et `docs/research/` avant chaque ticket ; parler le vocabulaire du glossaire.
- Tickets grilling : appeler les skills `grilling` et `domain-modeling` (ADR et glossaire au fil de l'eau). Tickets research : skill `research`, résultat dans `docs/research/`.
- Cible : plugin Java (bytecode Java 8, sans dépendance) pour Sweet Home 3D 7.5/7.6.1 ; participants compatibles s'ils ont la même version du plugin et le même format de fichier SH3D (ticket 02).
- Décisions de cadrage : hôte qui ouvre au réseau local, pas de serveur central ([ADR 0001](../../docs/adr/0001-hote-ouvre-au-reseau.md)) ; l'hôte ordonne, dernière écriture gagnante par groupe de propriétés, suppression gagnante ([ADR 0002](../../docs/adr/0002-hote-ordonne-derniere-ecriture-gagne.md)) ; TCP direct sans chiffrement ([ADR 0004](../../docs/adr/0004-tcp-direct-sans-chiffrement.md)).
- Cadrage validé en grilling : 2–5 participants ; annuler/refaire n'annule que ses propres actions et se diffuse ; on synchronise tout ce que le `.sh3d` persiste, pas l'état de vue (sélection, niveau affiché, zoom, caméra courante) ; mouvements diffusés en continu (façon Figma) ; seul l'hôte enregistre le `.sh3d` ; la session s'arrête au départ de l'hôte, les invités gardent leur fenêtre ; adresse `IP:port` saisie à la main, mot de passe optionnel ; l'invité garde une copie locale (toutes les 5 min et à la déconnexion).
- Préférences : robustesse et simplicité avant coût de dev. Pas de code de production avant validation de la carte.

## Decisions so far

- [Prototype : synchroniser le déplacement d'un meuble sans écho](issues/01-prototype-deplacement-meuble.md) : validé. L'hôte numérote et rediffuse, l'invité ignore les valeurs distantes de ses écritures non acquittées, les opérations reçues passent hors annulation. Les fenêtres de modification réécrivent des valeurs périmées (ticket 10).
- [Inventaire du modèle à synchroniser](issues/04-inventaire-modele.md) : 15 classes + Home, changements silencieux détectables, état de vue mêlé au modèle, réactions locales de SH3D à ne pas rediffuser.
- [Transfert des assets ajoutés en cours de session](issues/06-assets-en-session.md) : unité de transfert selon les règles de SH3D, identité par SHA-1 SH3D, recréation via `TemporaryURLContent`, catalogue par défaut par id + digest.
- [Stack technique du plugin](issues/02-stack-technique.md) : Java 8 sans dépendance, compilé contre le jar officiel 7.5, Gradle, JUnit 5 + tests sans interface, CI GitHub Actions à la publication, GPL-3.0-or-later ([ADR 0003](../../docs/adr/0003-licence-gpl3.md)).
- [Protocole hôte–invités](issues/03-protocole.md) : TCP direct, pas de chiffrement et mot de passe par défi-réponse HMAC ([ADR 0004](../../docs/adr/0004-tcp-direct-sans-chiffrement.md)). Versions de plugin identiques, sans évolution de schéma. Codec binaire unique piloté par la table de propriétés. Acquittement par rediffusion, écritures en attente, refus explicites. Empreinte périodique pour détecter une divergence, salves atomiques de 30 ms, invité lent coupé.
- [Durcir le parseur XML contre les modèles reçus](issues/11-xxe-modeles-recus.md) : `javax.xml.accessExternalDTD=""` posée par le plugin bloque XXE dans SH3D (lue à chaque création de parseur) ; en plus, refus de tout modèle reçu contenant un DOCTYPE.
- [URL absolues dans les modèles reçus](issues/12-url-absolues-modeles-recus.md) : tout modèle reçu est réécrit dans un zip, puis chaque référence est vérifiée par le JDK (elle doit rester dans le zip) avec les règles des quatre chargeurs ; refus de LWS. Environ 80 lignes, quelques ms par modèle.
- [Granularité des opérations et groupes de propriétés](issues/05-granularite-operations.md) : [table de propriétés](table-proprietes.md) ; un groupe correspond à une intention, alternatives exclusives et éléments géométriques regroupés, un groupe par extrémité de mur ; détection par comparaison au dernier état connu ([ADR 0005](../../docs/adr/0005-detection-par-comparaison.md)) ; réglages photo/vidéo et caméras courantes en vue ; enfants source de vérité des groupes de meubles.
- [Bornes de ressources des contenus reçus](issues/14-bornes-ressources.md) : SH3D ne borne rien ; 64 Mio, 256 entrées et 2²⁶ px par contenu, 1 Gio et 4 096 contenus par session, contrôlés à l'annonce, à la réception et dans la passe par entrée ; OOM transitoire possible sur petit tas.
- [Cas limites d'annuler/refaire](issues/08-annuler-cas-limites.md) : SH3D annule tel quel, puis le plugin ne garde que les groupes dont le participant est le dernier écrivain, l'existence comprise ; un conteneur est protégé par son contenu ; références disparues nettoyées localement ; annulation partielle ou sans effet acceptée ([ADR 0006](../../docs/adr/0006-annulation-filtree-par-dernier-ecrivain.md)).
- [Copie locale de l'invité](issues/07-copie-locale-invite.md) : fichier de la fenêtre de l'invité (`setName` à l'arrivée), dans `Documents/Sweet Home 3D Realtime`, nommé d'après le fichier de l'hôte et horodaté, jamais écrasé ; écriture atomique toutes les 5 min si modifié et à toute déconnexion, fermeture comprise ; Ctrl+S et « Enregistrer sous » inchangés ; les opérations distantes marquent la maison modifiée ; récupération automatique de SH3D laissée telle quelle.
- [Sort d'un asset refusé](issues/13-asset-refuse.md) : seuls l'émetteur (qui annule son propre ajout) et l'hôte filtrent ; un refus par l'hôte devient un refus de chaque opération concernée ; l'hôte contrôle toute sa maison avant de l'ouvrir au réseau et tient un budget unique pour la maison ; un invité qui refuse quitte la session ; 9 motifs en liste fermée ([ADR 0007](../../docs/adr/0007-filtrage-des-contenus-a-l-emission-et-chez-l-hote.md)).
- [Fenêtres de modification et valeurs périmées](issues/10-fenetres-modification-valeurs-perimees.md) : fusion à trois à la fermeture de toute fenêtre modale. Un groupe que la fenêtre remet à sa valeur d'ouverture après une écriture distante reprend la valeur distante. Ni réflexion dans les contrôleurs, ni verrou ([ADR 0008](../../docs/adr/0008-fusion-a-trois-a-la-fermeture-des-fenetres.md)).
- [Arrivée en cours de session et reconnexion](issues/09-arrivee-et-reconnexion.md) : l'état complet passe par le codec des opérations au `seq` S, les salves suivantes derrière lui, et l'invité ne demande que les contenus qui lui manquent ; l'arrivée se fait dans une nouvelle fenêtre ; la reconnexion reçoit un nouvel état complet et réémet ce que l'hôte n'avait pas reçu. La fenêtre reste éditable, et l'invité abandonne au bout de 2 min ([ADR 0009](../../docs/adr/0009-etat-complet-par-le-codec-et-reconnexion-par-fusion.md)).
- [Indicateur « modifié » remis à faux par une annulation](issues/16-modified-apres-annulation.md) : une opération distante passe pour une modification non annulable (bascule aller-retour de `VIDEO_QUALITY`), ce qui garde la maison modifiée malgré annuler/rétablir, sans réflexion. Course à l'enregistrement : limite connue, sauf interception de `SAVE*` (ticket 19).
- [Intercepter les actions d'annulation et d'enregistrement](issues/19-interception-actions.md) : après la construction de la fenêtre, le plugin remplace les actions dans l'`ActionMap` et rebranche menus, barre d'outils et menus contextuels, sans réflexion. Cela accroche le filtre de l'[ADR 0006](../../docs/adr/0006-annulation-filtree-par-dernier-ecrivain.md) et ferme la course à l'enregistrement, sauf pour la case de fermeture et « Quitter » de macOS.
- [Tenue des grandes maisons](issues/15-grandes-maisons.md) : SH3D cède avant la synchronisation, vers 7 000 à 9 000 objets à 640 Mio (la galerie en compte 1 332 au plus), et le plugin y pèse peu. La conception ne change pas ; trois précisions d'implémentation : table d'index du conteneur par passe, application groupée des salves en attente chez le récepteur, arrivée sur un `Home` construit avant d'être montré (option).
- [Interface de session](issues/17-ux-session.md) : menu « Session », barre de session en bas de la fenêtre, fenêtre « Session » non modale (participants et journal de session, aussi écrit dans un fichier). Exclusion par `BYE` `EXCLU` sans bannissement, nom affiché libre, une session par fenêtre, `.sh3p` sur GitHub Releases, français et anglais, pas d'avertissement sur le tas.
- [Signalements pendant l'édition](issues/18-signalements.md) : modal seulement en fin de session ou quand l'action de l'utilisateur est défaite (contenu refusé, refus d'ouverture) ; barre de session pour ce qui change sous ses yeux (annulation sans effet ou partielle, objet modifié ou supprimé pendant une fenêtre de modification, refus de conflit, arrivées et départs, resynchronisation), avec compteur des non lus ; le reste au journal seul. L'auteur est toujours nommé.

## Not yet specified

## Out of scope

- Serveur central auto-hébergé (Docker) : remplacé par l'hôte en v1 ([ADR 0001](../../docs/adr/0001-hote-ouvre-au-reseau.md)). Visé pour une v2, une fois la v1 complète : un serveur qui héberge plusieurs maisons, liste celles qu'on peut rejoindre avec les participants déjà présents, et permet le travail à distance.
- Édition hors ligne longue et fusion ultérieure ; migration d'hôte.
- Participants avec des versions différentes de Sweet Home 3D ou du plugin.
- Accès par Internet intégré au produit (VPN maillé type Tailscale à la charge des participants).
- Verrou d'objet à la sélection et présence des autres (sélection, curseurs) : amélioration après v1.
- Découverte automatique de l'hôte sur le réseau local.
- Version Mac App Store de Sweet Home 3D (bac à sable) : seuls les livrables SourceForge sont visés ([ticket 07](issues/07-copie-locale-invite.md)).
- Tests automatisés de l'interface sur deux instances réelles : en v1, intégration sans interface dans une JVM et checklist manuelle ([ticket 02](issues/02-stack-technique.md)).
- Garde de géométrie (compter sommets et faces) contre l'`OutOfMemoryError` des modèles denses sur petit tas : l'OOM transitoire est une limite assumée de la v1 ([ticket 14](issues/14-bornes-ressources.md)).
