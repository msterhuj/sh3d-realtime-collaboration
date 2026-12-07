# 22: Publication

**What to build:** n'importe qui peut installer le plugin par double-clic depuis les releases GitHub, et chaque changement est vérifié par la CI. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), « Cible et build », « Testing Decisions » ; [ticket 17 de la carte](../../sync-temps-reel/issues/17-ux-session.md) (distribution, tas).

**Blocked by:** 01

**Status:** resolved

- [x] CI GitHub Actions : build et tests à chaque push et pull request
- [x] Une release GitHub publie le `.sh3p`
- [x] README : installation, ouvrir et rejoindre, Tailscale pour le travail à distance, pare-feu, comment donner plus de mémoire à Sweet Home 3D, licence GPL-3.0-or-later
- [x] Checklist manuelle de l'interface dans le dépôt, couvrant deux instances, deux machines réelles et Windows avec Java 8, à compléter au fil des tickets

## Comments

- À vérifier une fois le dépôt sur GitHub : un push et une pull request lancent `.github/workflows/ci.yml` ; un tag `v<version>` lance `.github/workflows/release.yml`, qui refuse un tag différent de la `version` du `.sh3p` et publie `RealTimeCollaboration-<version>.sh3p`. Validés localement par `actionlint` seulement ; la CI sous Linux n'a jamais tourné.
- Le README renvoie à « la page des releases GitHub du projet » sans URL : la remplacer par l'URL réelle une fois le dépôt créé.
