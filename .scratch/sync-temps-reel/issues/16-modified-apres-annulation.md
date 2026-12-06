# Indicateur « modifié » remis à faux par une annulation

Type: research
Status: resolved
Blocked by:

## Question

Une annulation locale recalcule `Home.modified` à partir de champs privés de SH3D et peut le remettre à false alors que des opérations distantes ne sont pas enregistrées ([ticket 07](07-copie-locale-invite.md)). Dans SH3D 7.5/7.6.1 : quels chemins (annuler, refaire, enregistrer, écriture de la copie locale) écrivent `modified`, et à partir de quel état ? Le plugin, qui marque la maison modifiée à chaque opération distante appliquée, peut-il garantir qu'elle reste modifiée tant qu'une opération distante n'est pas enregistrée, sans réflexion, chez l'hôte comme chez l'invité ? Avec quel mécanisme, et quel effet sur « Enregistrer ? » à la fermeture et sur la récupération automatique ?

## Answer

Voir [docs/research/modified-apres-annulation.md](../../../docs/research/modified-apres-annulation.md).

- **Cause** (mesuré) : `undo()` et `redo()` recalculent `modified = saveUndoLevel != 0 || notUndoableModifications`, deux champs privés de `HomeController` que `setModified(true)` ne touche pas. Maison enregistrée, opération distante, modification locale, Ctrl+Z : `modified` vaut false.
- **Mécanisme retenu** : l'opération distante passe pour une modification non annulable de SH3D. Au premier lot distant appliqué après chaque passage de `modified` à false, le plugin bascule `HomeEnvironment.VIDEO_QUALITY` aller-retour sous le drapeau « application distante », puis fait `setModified(true)`. SH3D met lui-même `notUndoableModifications` à true : annuler et rétablir laissent la maison modifiée, et l'enregistrement nettoie par son chemin normal. Un booléen remis à faux à chaque passage à false suffit. Même code chez l'hôte et l'invité, sans réflexion ni interception d'action. Seul `HomeController` écoute cette propriété, et la valeur finale ne change pas, donc la comparaison (ADR 0005) n'envoie rien.
- **Copie locale** (ticket 07) : en cas d'échec d'écriture, refaire la bascule, pas seulement `setModified(true)`.
- **Écarté** : un écouteur `MODIFIED` qui remet true, car il bloque aussi l'enregistrement et il est réentrant.
- **Limite** : un enregistrement clone la maison, écrit hors EDT, puis met `modified` à false. Une opération distante appliquée entre-temps manque au fichier, mais la maison redevient « non modifiée ». C'est une limite connue de la v1, sauf si l'interception des actions `SAVE*` est possible ([ticket 19](19-interception-actions.md)).
- **Test d'intégration** : scénarios S1 et S3 à chaque version de SH3D visée, car la bascule repose sur un détail interne de `HomeController`.
