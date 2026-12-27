Minot 0.10.1 corrige les plantages du mode 128k.

- **Minot ne se ferme plus** — Le moteur 128k tourne maintenant dans un processus séparé. S’il s’arrête, Minot reste ouvert, relance le moteur autrement et reprend la réponse là où elle en était.
- **Beaucoup moins de mémoire** — 128 000 tokens demandent environ 1,3 Go en mode économe, contre 5 à 6 Go estimés sur GPU dans la bêta précédente. C’était la cause la plus probable des plantages.
- **Choix prudent** — Minot regarde la mémoire libre avant de charger le modèle, puis prend le mode le plus rapide qui tient. Un mode qui a échoué n’est pas retenté en boucle.
- **Moteur bloqué** — Un calcul qui ne répond plus est arrêté et repris automatiquement.
- **Lecture en arrière-plan** — Une longue lecture continue si tu changes d’application, avec une notification.
- **Rapport utile** — Réglages, Moteur, Performances, « Partager un rapport technique » indique pourquoi le moteur s’est arrêté, sans aucune discussion.

**À savoir** — Sur la plupart des téléphones de 12 Go, le mode 128k utilise le processeur : c’est sûr mais plus lent. La première lecture d’un document d’une centaine de pages peut prendre de longues minutes. Les plantages ont été simulés, pas encore reproduits sur un vrai téléphone.
