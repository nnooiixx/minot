Minot 0.10.0 passe à 128 000 tokens de contexte : environ un livre entier en mémoire.

- **Nouveaux modèles 128k** — « Gemma 4 E4B 128k » (4,6 Go, pour 12 Go de mémoire) et « Gemma 4 E2B 128k » (2,8 Go, pour 8 Go). Ils utilisent un second moteur, llama.cpp, qui demande bien moins de mémoire pour les longs contextes.
- **Documents entiers** — Avec un modèle 128k, un document d’une centaine de pages est donné en une fois au modèle. Les questions suivantes répondent sans le relire.
- **Lecture visible** — Minot affiche sa progression quand il lit un long texte. Tu peux l’arrêter sans perdre la discussion.
- **Taille au choix** — 16k, 32k, 64k ou 128k dans la fiche du modèle. Si le téléphone n’y arrive pas, Minot réduit tout seul.

**À savoir** — Ces modèles ne voient pas les images : garde Gemma 4 E4B pour les photos. Lire 100 000 tokens prend plusieurs minutes et chauffe le téléphone. Le moteur 128k n’a pas encore été essayé sur un vrai téléphone.
