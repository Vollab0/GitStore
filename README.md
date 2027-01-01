# GitStore: my Android apps in one place

A small Android app store for the apps published on [my GitHub](https://github.com/Vollab0): see what exists, what is installed, and
what has a newer version, then install or update in one tap. Android 12 or later. The app is in **French**.

**[⬇ Download the APK](https://github.com/Vollab0/GitStore/releases/latest/download/GitStore.apk)**

<p>
  <img src="docs/screenshots/home.png" alt="The list of apps, two of them with an update" width="260">
  <img src="docs/screenshots/app.png" alt="The page of an app: version, screenshots, what is new" width="260">
  <img src="docs/screenshots/light.png" alt="The same list with the light theme" width="260">
</p>

*The screenshots show made-up versions.*

> **Built with an AI coding agent.** I chose the features and test the app on my own phone; the code was written by **Claude** (Anthropic).

## How it works

- **Nothing to register.** Any repository whose latest release holds an `.apk` appears by itself. Name, icon, version and minimum Android come from the APK, the screenshots from the README, and what is new from the release notes.
- **Updates**: looked for when the app opens and about four times a day, with a notification. "Tout mettre à jour" does them all.
- **Checks**: the file must match the SHA-256 given by GitHub, and the key must be the one of the installed version.
- **Private repositories**: optional, with a GitHub key limited to reading. It is encrypted on the phone and only sent to `api.github.com`.
- **New app**: creates a GitHub repository (name, description, private or public) without leaving the store, with the secrets its releases are signed with.
- **The store updates itself** the same way, from the releases of this repository.

## Building

No Gradle and no library: a JDK (17 or later) and the Android SDK (build-tools and platform 36).

    bash test/run.sh
    ANDROID_HOME=/path/sdk KEYSTORE=/path/gitstore.jks KEYPASS=password bash build.sh

Font: Google Sans Flex, under the [SIL Open Font License](OFL-font.txt).
