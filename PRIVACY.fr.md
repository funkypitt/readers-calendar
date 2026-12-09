# Politique de confidentialité — Reader's Calendar

*Dernière mise à jour : 9 décembre 2026*

Reader's Calendar (`com.freedomfighter.readerscalendar`) est publiée par Pierre Gallaz. Elle affiche, en texte simple, les agendas que votre téléphone tient déjà, et permet d'y ajouter, modifier, déplacer et supprimer des événements. Elle est gratuite, sans publicité, sans compte et sans pistage.

## Données collectées par l'application

Aucune. L'application ne collecte, ne conserve ni ne transmet aucune donnée personnelle à son éditeur, et ne contient aucune bibliothèque d'analyse d'audience, de publicité ou de rapport de plantage. Une fonction facultative, l'assistant, envoie des données à un tiers quand vous l'utilisez : voir plus bas.

## Usage du réseau

Aucun, sauf si vous utilisez l'assistant. Vos événements vivent dans le magasin d'agendas du téléphone et sont synchronisés par les comptes que vous y avez configurés (Google, Infomaniak, DAVx5, Nextcloud…), selon leurs propres conditions ; l'application ne fait que lire et écrire dans ce magasin.

## L'assistant (facultatif)

L'assistant exécute une instruction tapée ou dictée (« dentiste jeudi à 14 h », « qu'ai-je la semaine prochaine ? »). Il est désactivé par défaut : il ne fait rien tant que vous ne l'avez pas activé dans les réglages, saisi votre propre clé d'API Anthropic et envoyé une instruction. Alors, et alors seulement :

- le texte de votre instruction, et les événements que l'assistant lit pour y répondre (titres, dates, lieux, notes, noms d'agendas), partent vers l'API d'Anthropic (api.anthropic.com), sous votre propre clé et aux conditions d'Anthropic. Rien ne va à l'éditeur de l'application ;
- une instruction dictée est mise par écrit sur le téléphone même (Whisper) ; le son n'est jamais envoyé nulle part et n'est pas conservé. La première dictée demande avant de télécharger le modèle de parole (environ 190 Mo, depuis huggingface.co), une seule fois ;
- chaque modification ou suppression proposée par l'assistant vous est montrée et n'est écrite que si vous dites oui.

## Données conservées sur le téléphone

L'espace propre de l'application ne contient que vos réglages (la vue d'ouverture, les agendas masqués, la taille du texte, les couleurs) et, si vous utilisez l'assistant, votre clé d'API et le modèle de parole. La clé est tenue hors des sauvegardes Android. Tout le reste, chaque événement, reste dans le magasin d'agendas du téléphone, où l'application l'a lu. La sauvegarde Android peut copier les réglages vers le compte Google configuré sur le téléphone ; cela dépend des réglages de sauvegarde du téléphone, pas de l'application.

## Autorisations

L'application ne demande que ce qu'il faut à sa tâche : lire et écrire l'agenda, pour afficher et modifier vos événements ; les alarmes exactes, pour que le widget de l'écran d'accueil se redessine quand un événement commence ou finit (une alarme discrète qui ne réveille jamais le téléphone) ; le réseau et le micro pour l'assistant seulement — le micro est demandé la première fois que vous dictez, jamais avant. Elle peut ouvrir un numéro dans le téléphone, une adresse dans une carte et un lien dans le navigateur quand vous les touchez dans un événement, et n'en fait rien d'elle-même.

## Enfants

L'application ne s'adresse pas aux enfants et ne collecte de données de personne.

## Contact

Pierre Gallaz — pierregallaz@gmail.com

Code source : https://github.com/funkypitt/readers-calendar
