#!/bin/bash
# Construit Paraf.exe + Java embarqué -> dist/Paraf-<version>.zip
# À lancer sur une machine Linux avec Docker, depuis le dossier du projet
# (le dépôt dss-demonstrations 6.5.1 doit être cloné à côté : ../dss-demonstrations)
set -euo pipefail
cd "$(dirname "$0")"
VERSION=$(grep -m2 -oP '(?<=<version>)[^<]+' pom.xml | sed -n 1p || true)
VERSION=${VERSION:-0.1.0}
CACHE=../cache
mkdir -p src/main/resources "$CACHE" "$HOME/.m2" dist

# Certificats du Journal officiel de l'UE (vérification de la liste de confiance européenne)
cp ../dss-demonstrations/dss-standalone-app/src/main/resources/keystore.p12 src/main/resources/keystore.p12

# 1. Compilation (jar + Paraf.exe)
docker run --rm -u "$(id -u):$(id -g)" \
  -e MAVEN_CONFIG=/var/maven/.m2 -v "$HOME/.m2:/var/maven/.m2" \
  -v "$PWD:/src" -w /src maven:3.9-eclipse-temurin-21 \
  mvn -B -ntp -Duser.home=/var/maven package

# 2. Java 21 pour Windows (Temurin), mis en cache
JRE_ZIP="$CACHE/jre21-windows-x64.zip"
if [ ! -s "$JRE_ZIP" ]; then
  curl -fsSL -o "$JRE_ZIP" "https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jre/hotspot/normal/eclipse"
fi

# 3. Assemblage du dossier Paraf/ et du zip
rm -rf target/dist && mkdir -p target/dist/Paraf
cp target/Paraf.exe target/dist/Paraf/
cp -r src/main/resources/aide target/dist/Paraf/aide
docker run --rm -u "$(id -u):$(id -g)" -v "$PWD:/src" -v "$(cd "$CACHE" && pwd):/cache" -w /src/target/dist/Paraf \
  maven:3.9-eclipse-temurin-21 bash -c 'jar xf /cache/jre21-windows-x64.zip && mv jdk-*-jre jre'
docker run --rm -u "$(id -u):$(id -g)" -v "$PWD:/src" -w /src/target/dist \
  maven:3.9-eclipse-temurin-21 jar cfM "/src/dist/Paraf-$VERSION.zip" Paraf
ls -lh dist/
