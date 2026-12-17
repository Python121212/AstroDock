# AstroDock

AstroDock is a minimal NeoForge mod project for **Minecraft 1.21.1** (Java 21). The starter mod registers an Astro Shard, an Astro Crystal Block, and an AstroDock creative tab.

## Build

1. Install a Java 21 JDK.
2. Run `./gradlew build` (Windows: `gradlew.bat build`).
3. The mod JAR is written to `build/libs/astrodock-1.0.0.jar`.
4. Put the JAR in the `mods` folder of a Minecraft 1.21.1 + NeoForge installation.

## GitHub Actions and releases

- `.github/workflows/build.yml` builds and validates pushes and pull requests targeting `main`.
- `.github/workflows/release.yml` builds a versioned JAR and attaches it to a GitHub Release. Create and push a tag such as `v1.0.0`, or run **Build and release** from the Actions tab and enter `1.0.0`. Releases use the format `astrodock-<version>.jar`.

The release workflow needs the repository Actions setting **Workflow permissions: Read and write permissions** so its `GITHUB_TOKEN` can create Releases.

## Mod metadata

- Minecraft: `1.21.1`
- NeoForge: `21.1.235`
- Mod ID: `astrodock`
