# RealTimeCollaboration

[English](README.md) | Français

Plugin Sweet Home 3D pour éditer à plusieurs, en même temps, le même plan, chacun depuis son propre Sweet Home 3D. Un meuble qu'un participant glisse bouge chez les autres pendant le geste.

Pas de serveur à installer : le participant qui possède le `.sh3d` (l'**hôte**) ouvre sa maison au réseau, les autres (les **invités**) la rejoignent.

## Prérequis

- Sweet Home 3D 7.5 ou 7.6.1, Java 8 ou plus récent. La version Mac App Store n'est pas prise en charge.
- Tous les participants utilisent la même version du plugin. Une version de plugin ou un format de fichier Sweet Home 3D différent est refusé à la connexion, avec les deux versions et l'adresse de la page des releases.

## Installation

1. Télécharger le fichier `.sh3p` depuis la [page des releases](https://github.com/msterhuj/sh3d-realtime-collaboration/releases).
2. Double-cliquer dessus : Sweet Home 3D installe le plugin.

Chaque participant installe la même version. Le plugin ne se met jamais à jour tout seul, et l'hôte ne le transmet pas aux invités.

## Ouvrir une maison au réseau (hôte)

1. Ouvrir la maison, enregistrée ou non, puis **Session > Ouvrir au réseau…**.
2. Saisir son nom affiché, le port (7654 par défaut) et, si on le souhaite, un mot de passe. Le mot de passe n'est jamais mémorisé.
3. Le plugin contrôle les modèles, textures et images de la maison. Si l'un d'eux serait refusé par les invités, l'ouverture est refusée avec la liste des objets en cause.
4. Un dialogue liste les adresses `IP:port` à communiquer aux invités, avec un bouton « Copier ». L'adresse Tailscale est étiquetée.

Seul l'hôte enregistre le `.sh3d`, avec Ctrl+S comme d'habitude. **Session > Fermer au réseau** termine la session pour tous ; fermer la fenêtre ou quitter Sweet Home 3D aussi.

## Rejoindre une maison (invité)

1. **Session > Rejoindre…**.
2. Saisir son nom affiché, l'adresse `IP:port` donnée par l'hôte (port 7654 si absent) et le mot de passe éventuel.
3. La maison s'ouvre dans une nouvelle fenêtre ; la maison ouverte dans la fenêtre actuelle n'est pas touchée.

Pendant la session, l'invité garde une copie locale de la maison dans `Documents/Sweet Home 3D Realtime`. **Session > Quitter la session** la termine ; la fenêtre devient alors une maison ordinaire.

## Pendant la session

- Tout ce que le `.sh3d` enregistre est synchronisé. La sélection, le niveau affiché, le zoom et la caméra restent propres à chacun.
- Deux modifications concurrentes d'une même propriété d'un objet (sa position, sa couleur…) se tranchent en bloc : la dernière reçue par l'hôte l'emporte, et une suppression l'emporte sur une modification.
- Ctrl+Z n'annule que ses propres modifications.
- La barre en bas de la fenêtre montre son rôle et l'état de la connexion. Le bouton « Session » ouvre la liste des participants et le journal de session, aussi conservé dans `Documents/Sweet Home 3D Realtime/Journaux`.

## Travail à distance : Tailscale

Le plugin ne gère pas Internet : l'invité doit pouvoir joindre directement l'adresse de l'hôte, comme sur un même réseau local. Pour travailler à distance, les participants passent par un VPN maillé comme [Tailscale](https://tailscale.com) : chacun l'installe et rejoint le même réseau Tailscale, puis l'invité saisit l'adresse Tailscale de l'hôte (`100.x.y.z:port`), étiquetée dans le dialogue des adresses.

Le plugin ne chiffre pas le trafic : sur un réseau local, une personne qui écoute le trafic voit la maison. Tailscale chiffre la connexion.

## Pare-feu

À l'ouverture au réseau, le pare-feu du système de l'hôte peut demander d'autoriser Sweet Home 3D (ou Java) à accepter les connexions entrantes : il faut accepter, sinon les invités ne peuvent pas se connecter.

Si un invité n'arrive pas à se connecter, vérifier que les deux machines sont sur le même réseau (ou sur Tailscale), que le pare-feu de l'hôte autorise Sweet Home 3D et que le port est le bon.

## Donner plus de mémoire à Sweet Home 3D

Une grande maison peut dépasser la mémoire allouée à Sweet Home 3D, avec ou sans plugin. La mémoire maximale par défaut dépend de l'installation : 640 Mio sous Windows 32 bits, 1 Gio sous Linux 32 bits et en version portable, jusqu'à 2 Gio environ ailleurs. Pour l'augmenter, fermer Sweet Home 3D, puis :

- **Windows** : créer un fichier texte `SweetHome3D.l4j.ini` dans le dossier de `SweetHome3D.exe`, contenant par exemple `-Xmx1g` pour 1 Gio. Sous Windows 32 bits, Java ne peut guère dépasser 1 Gio : une valeur trop grande l'empêche de démarrer.
- **macOS** : ouvrir le fichier `Contents/app/SweetHome3D.cfg` de l'application Sweet Home 3D (clic droit > Afficher le contenu du paquet) et modifier, sous `[JavaOptions]`, la ligne `java-options=-Xmx2000m`, par exemple en `java-options=-Xmx6g` pour 6 Gio.
- **Linux** : dans le script `SweetHome3D`, remplacer l'option `-Xmx1024m` (ou `-Xmx2g`), par exemple par `-Xmx4g` pour 4 Gio.

Ne pas dépasser la mémoire physique de la machine. Ces réglages viennent de la [FAQ de Sweet Home 3D](https://www.sweethome3d.com/faq.jsp).

## Développement

- `./gradlew build` compile, teste et produit `build/libs/RealTimeCollaboration-<version>.sh3p`. Certains tests ouvrent une fenêtre Sweet Home 3D : il faut un écran (`xvfb-run` sous Linux sans écran), sinon ils sont ignorés.
- `./gradlew test -Psh3dJars=<dossier> --tests sh3drealtime.ActionRewiringTest` rejoue le test d'intégration contre les jars d'un Sweet Home 3D installé, par exemple la 7.6.1 (`Contents/app` de l'application sous macOS), dont aucun jar n'est publié.
- `./gradlew runTwoInstances` lance deux Sweet Home 3D isolés avec le plugin ; `-Psh3d=<exécutable>` pour un Sweet Home 3D installé.
- Publier une release : pousser un tag `v<version>`, où `<version>` est celle de `src/main/resources/ApplicationPlugin.properties`.
- [Checklist manuelle de l'interface](docs/checklist-manuelle.md), à passer avant une release.

## FAQ

### Ce plugin a-t-il été écrit avec une IA ?

Oui. Je l'ai créé pour un besoin personnel : travailler à plusieurs sur le même plan Sweet Home 3D.

- **De moi** : l'idée, l'architecture et les choix de conception (l'hôte fait foi, la dernière écriture gagne par groupe de propriétés, Ctrl+Z n'annule que ses propres actions, les contenus reçus sont contrôlés…). Ils sont consignés dans la [spec](.scratch/sync-temps-reel/spec.md), les [décisions d'architecture](docs/adr/) et le [glossaire](GLOSSARY.md).
- **De l'IA** : la mise en œuvre, c'est-à-dire le code et les tests, écrits par Claude (Anthropic) avec Claude Code, à partir de cette spec et de ses [tickets](.scratch/sync-temps-reel-v1/issues/).

Je relis le code et j'en assume la responsabilité.

### Les contributions sont-elles acceptées ?

Oui : rapports de bug (joindre le journal de session aide beaucoup), propositions et pull requests. Une contribution faite avec l'aide d'une IA est la bienvenue, à condition de le signaler dans la pull request et d'avoir relu et compris ce qu'elle propose.

### Ce plugin est-il lié au projet Sweet Home 3D ?

Non. C'est un plugin indépendant, sans lien avec les éditeurs de Sweet Home 3D.

## Licence

GPL-3.0-or-later, voir [LICENSE](LICENSE).
