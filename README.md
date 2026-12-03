# Paraf

Petit programme Windows pour **signer des PDF avec la carte d'identité belge (eID)**.
La signature est **qualifiée** (règlement européen eIDAS) : même valeur qu'une signature manuscrite.

Construit sur [EU DSS](https://github.com/esig/dss) (Digital Signature Service, Commission européenne).

## Ce que fait Paraf

- **Signer** un ou plusieurs PDF avec la carte eID (un code PIN par document), format PAdES-BASELINE-LT, horodaté.
- **Choisir où placer le cachet**, et ajouter des copies du cachet sur d'autres pages (un seul PIN).
  Sur un document déjà signé, les copies sont ajoutées en annotations : les signatures précédentes restent valables.
- **Vérifier** les signatures d'un PDF (listes de confiance européennes).
- **Historique** des documents signés, rangés par société et par année.
- **Signature manuscrite (image)** : dans le cachet, ou à coller dans Word et Excel.
- **Aide intégrée** (Paraf Doc), livrée dans le dossier `aide/` à côté de `Paraf.exe`.
- Installation du **logiciel eID** proposée s'il manque (winget).

Aucun serveur, aucun mot de passe, aucune clé : tout passe par la carte eID et des services publics
(horodatage, listes de confiance européennes, contrôle de révocation des certificats).

## Structure

| Fichier | Rôle |
|---|---|
| `src/main/java/signer/Engine.java` | Signature, cachet, copies du cachet, vérification (DSS) |
| `src/main/java/signer/SignerApp.java` | Fenêtre principale (Swing + FlatLaf), modes de test |
| `src/main/java/signer/PlacementDialog.java` | Choix des emplacements du cachet |
| `src/main/java/signer/Stamp.java` | Dessin du cachet visible |
| `src/main/java/signer/Archive.java` | Réglages et historique |
| `src/main/java/signer/SignaturePad.java` | Signature manuscrite (image) |
| `src/main/resources/aide/` | Paraf Doc (aide HTML + captures) |
| `build.sh` | Compilation → `dist/Paraf-<version>.zip` |

## Compiler

Sur une machine Linux avec Docker :

```bash
# le dépôt DSS doit être cloné à côté (il fournit les certificats du Journal officiel de l'UE)
git clone --depth 1 --branch 6.5.1 https://github.com/esig/dss-demonstrations.git ../dss-demonstrations
./build.sh
```

Le script compile avec Maven (image `maven:3.9-eclipse-temurin-21`), crée `Paraf.exe` (launch4j),
ajoute Java 21 pour Windows (Temurin) et l'aide, puis produit `dist/Paraf-<version>.zip`.

## Modes de test (sans carte)

```text
Paraf.exe --test-signature <clé.p12> <mot de passe> entrée.pdf sortie.pdf [page x y largeur]...
Paraf.exe --apercu-page fichier.pdf <page> image.png
Paraf.exe --captures <dossier>        (captures de l'aide, données fictives)
```

À lancer avec le Java fourni : `jre\bin\java.exe -jar Paraf.exe …`.
