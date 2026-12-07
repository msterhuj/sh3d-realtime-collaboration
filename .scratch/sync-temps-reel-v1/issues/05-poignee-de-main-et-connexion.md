# 05: Poignée de main complète et santé de la connexion

**What to build:** une session protégée et robuste : mot de passe optionnel, refus explicite d'une version différente, réseau non authentifié tenu à distance, connexions mortes ou lentes détectées. Spec : [../../sync-temps-reel/spec.md](../../sync-temps-reel/spec.md), module 7, « Modèle de menace » ; [ADR 0004](../../../docs/adr/0004-tcp-direct-sans-chiffrement.md) ; [ticket 03 de la carte](../../sync-temps-reel/issues/03-protocole.md).

**Blocked by:** 03, 04

**Status:** ready-for-agent

- [x] `HELLO` (identifiant fixe du protocole, version du plugin, `Home.CURRENT_VERSION`, nom affiché) ; `HELLO` et le refus de version ont une forme figée pour toujours
- [x] `CHALLENGE` (nonce, envoyé même sans mot de passe), `AUTH` = HMAC-SHA256(mot de passe, nonce), comparé en temps constant ; un `AUTH` raté attend 1 s avant de répondre
- [x] Avant `AUTH`, seules des trames `HELLO`/`AUTH` bornées sont acceptées ; rien sur la maison avant `WELCOME` ; une trame de plus de 64 Mio coupe la connexion
- [x] Ping toutes les 5 s si rien ne circule ; connexion morte après 15 s sans rien recevoir
- [x] Toute fermeture volontaire passe par `BYE` avec un motif
- [x] File d'écriture bornée ; si elle déborde, l'hôte coupe l'invité avec `BYE` `LENT`
- [x] Mot de passe optionnel dans les dialogues, jamais mémorisé
- [x] Interface : hôte injoignable (adresse et quoi vérifier, dialogue rouvert prérempli), mot de passe faux (dialogue rouvert avec le message), version différente (les deux versions et l'URL des releases, en texte copiable)
- [x] Tests dans le harnais : mauvais mot de passe, version différente, trame trop grande avant `AUTH`, silence de 15 s, invité lent coupé

## Comments

- URL des releases (`Dialogs.RELEASES`) supposée : `https://github.com/msterhuj/sweet-home-3d-realtime/releases` ; le dépôt n'a pas de remote. À confirmer.
- Le nom affiché de l'hôte n'est pas transmis : le `WELCOME` de la spec ne le porte pas, et la liste des participants (tickets 20, 21) demandera un message pour tous les noms.
- `LENT` ne coupe qu'un invité dont le réseau ne suit pas (l'hôte écrit plus vite que la connexion n'emporte) ; un invité dont l'EDT est lente ne remplit jamais la file de l'hôte (voir ticket 11).
- Le `BYE` de l'hôte qui ferme est écrit par des fils démons : `Host.close()` attend jusqu'à 2 s qu'il soit parti vers chaque invité, pour qu'il parte même si Sweet Home 3D quitte juste après.
- Au plus 2 poignées de main en cours par adresse distante et 64 en tout : au-delà, la connexion est fermée aussitôt, sans qu'un seul pair puisse fermer la porte aux autres.
- Vérifications de l'interface à faire à la main : `docs/checklist-manuelle.md`, section « Dialogues ».
