# GitStore : mémoire du projet

App Android (Java, sans Gradle ni bibliothèque) qui sert de magasin aux apps du propriétaire, publiées dans les releases de ses dépôts GitHub (`Vollab0`). Le propriétaire parle français et teste lui-même sur son Pixel : ne pas utiliser d'émulateur. Interface en français, README et commits en anglais.

## Règles

- Rien à déclarer : une app apparaît dès que la dernière release de son dépôt a un `.apk`. Ne pas ajouter de liste à tenir à jour.
- Sans clé, GitHub n'accepte que 60 demandes par heure. `Catalog` ne redemande donc que les dépôts dont `pushed_at` a changé, ou après 24 h.
- La clé GitHub ne part que vers `api.github.com` : `GitHub.open` suit les redirections lui-même pour ça. Ne jamais l'écrire dans le journal.
- Le dépôt est public. Les captures peuvent montrer Band 10 (accord du propriétaire), mais pas de code ni de clé venant d'un dépôt privé.
- Pas de `QUERY_ALL_PACKAGES` : les `<queries>` du manifeste suffisent (apps avec une icône ou un widget).

## Où est quoi (`src/io/github/vollab0/store`)

- Sans Android, testé par `test/run.sh` : `GitHub` (réseau), `Catalog` (cherche, garde dans `catalog.json`, télécharge chaque dernier APK pour le lire), `Notes` (notes de version en texte), `Pictures` (captures du README), `Model` (ce que montrent les écrans, et l'état de chaque app).
- Android : `Store` relie tout (un fil pour GitHub, un pour installer, le modèle sur le fil principal), `Phone` (apps installées, contenu d'un APK), `Installer` (sessions `PackageInstaller`), `Vault` (clé chiffrée), `CheckJob` (toutes les 6 h, et la notification).
- Interface : `Screens` construit les pages sans connaître ni réseau ni installation, `MainActivity` les affiche, `Pill` est le bouton qui se remplit, `Pull` le geste « tirer vers le bas pour vérifier » (les scènes `pull` et `pulled` des aperçus le testent avec un vrai toucher), `Selector` le choix dont la pastille glisse.
- Mouvement : une page est toujours reconstruite en entier. `Motion.swap` reconnaît ses blocs par leur étiquette (`Screens.key`, unique dans la page) et les fait glisser, apparaître ou disparaître. **Une animation ne change jamais l'écran final**, et tout s'arrête si Android a « Supprimer les animations ». Les scènes `film…` des aperçus montrent une animation à six moments.
- Nouvelle app : `Screens.create` et `GitHub.create`. La clé a besoin du droit « Repository creation », qui ne permet pas de supprimer ; sans lui, on ouvre la page de GitHub déjà remplie. Ne pas demander « Administration ».
- Secrets des nouveaux dépôts : `SigningKey` (fichier du propriétaire, importé une fois, gardé par `Vault`), `Seal` (boîte scellée de libsodium, écrite à la main et vérifiée contre elle), `GitHub.addSecrets`. Seulement pour un dépôt que GitStore vient de créer : les apps déjà publiées ont leur propre clé, la remplacer casserait leurs mises à jour. Empreinte publique de la clé commune des nouvelles apps (à vérifier dans leur `release.yml`) : `60478a079f64ee157a8b5344ea43510dad15f4ff44cffbc1c8b38f4dbcacc495`.
- `tools/preview.sh` dessine les vraies pages sur ordinateur avec layoutlib, la bibliothèque de rendu d'Android.

## Installation, à savoir

- Android demande une confirmation la première fois. Ensuite, une app installée par ce magasin se met à jour sans question, sauf si elle vise un Android trop ancien (`targetSdk`).
- Le magasin se met à jour en dernier : Android le ferme à ce moment-là.
- Une app installée avec une autre clé ne peut pas être mise à jour (`OTHER_KEY`) : il faut la désinstaller.

## Publier une version

1. `bash test/run.sh`, puis les aperçus si l'interface a changé.
2. Augmenter `versionCode` et `versionName` dans `AndroidManifest.xml`.
3. Pousser sur `main` : l'action teste, construit, signe et publie. Les messages de commit servent de liste des nouveautés.
4. La clé de signature est dans les secrets `KEYSTORE_BASE64` et `KEYPASS`. Ne jamais les afficher ni les mettre dans le dépôt.
