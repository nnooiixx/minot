**Le 128k passe sur le GPU, et changer de modèle ne bloque plus.**

- **Gemma 4 128k sur GPU** — Avant, Groak voulait réserver la mémoire des 128 000 jetons d’un coup : il n’y avait jamais assez de place et le modèle restait sur le processeur. Il démarre maintenant avec une petite fenêtre qui grandit avec la discussion, sans rien relire.
- **Quand le GPU est plein** — La discussion passe toute seule sur le processeur, là aussi sans tout relire. La suivante repart sur GPU.
- **Changer de modèle** — Le nouveau se prépare dès que tu le choisis, avec « Préparation… » sous son nom. Changer d’avis pendant l’ouverture d’un modèle 128k l’arrête tout de suite.
- **Affichage plus fluide** — Sur les puces Snapdragon, le modèle 128k laisse la priorité à l’écran. Le menu des discussions n’est plus recalculé à chaque mot, et la grenouille ralentit pendant les gros calculs.

**À savoir** — La toute première ouverture sur GPU est plus longue : Groak prépare le GPU et vérifie qu’il recopie bien les chiffres. Si le 128k affiche encore CPU, regarde dans Réglages, Performances : le moteur doit être sur Auto ou GPU. Pour comparer les deux, lance le test de vitesse.
