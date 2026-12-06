# Indicateur « modifié » remis à faux par une annulation

Type: research
Status: claimed
Blocked by:

## Question

Une annulation locale recalcule `Home.modified` à partir de champs privés de SH3D et peut le remettre à false alors que des opérations distantes ne sont pas enregistrées ([ticket 07](07-copie-locale-invite.md)). Dans SH3D 7.5/7.6.1 : quels chemins (annuler, refaire, enregistrer, écriture de la copie locale) écrivent `modified`, et à partir de quel état ? Le plugin, qui marque la maison modifiée à chaque opération distante appliquée, peut-il garantir qu'elle reste modifiée tant qu'une opération distante n'est pas enregistrée, sans réflexion, chez l'hôte comme chez l'invité ? Avec quel mécanisme, et quel effet sur « Enregistrer ? » à la fermeture et sur la récupération automatique ?
