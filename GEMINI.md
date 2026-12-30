# Règles du projet zikPR Android

- Toujours répondre à l'utilisateur en français.
- À chaque mise à jour de `/home/pat/dev/zikpr-android` (hors modifications uniquement de `GEMINI.md` / documentation) :
  1. Incrémenter `versionCode` et `versionName` dans `app/build.gradle.kts` avant de compiler l'APK release.
  2. Vérifier avec `JAVA_HOME=/home/pat/Android/jdk-21 ANDROID_HOME=/home/pat/Android/sdk ./gradlew testDebugUnitTest assembleRelease --no-daemon` (la signature *release* utilise `~/.android/zikpr-signing.properties` et `~/.android/zikpr-release.jks`, à ne jamais commiter).
  3. Exécuter séparément `git add`, `git commit` et `git push origin main` dans `/home/pat/dev/zikpr-android`.
  4. Copier le nouvel `app/build/outputs/apk/release/app-release.apk` et mettre à jour `zikpr-app.json` dans `peher:/home/Pat/.local/share/smart-playlist/android_app/` (`chmod 644`) afin que les téléphones reçoivent immédiatement la mise à jour depuis `https://music.peher.fr`.
- Format des commandes : pour préserver l'auto-approbation par préfixe (*Always allow*), exécuter chaque commande `git`, `scp` et `ssh` séparément et sous forme simple (sans `&&`, `;`, `|`, `$(...)` ni variables d'environnement inline inutiles).
