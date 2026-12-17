# AstroDock

A minimal NeoForge mod project targeting Minecraft 1.21.1 (NeoForge 21.1.172).

## Build

Requires JDK 21 and Gradle 8.10.2:

```sh
gradle --no-daemon --parallel --build-cache build
```

The mod JAR is written to `build/libs/AstroDock-1.0.0-mc1.21.1-neoforge.jar`.

## GitHub Actions release

Push a version tag such as `v1.0.0` to build the JAR and attach it to a GitHub Release:

```sh
git tag v1.0.0
git push origin v1.0.0
```

The workflow also supports manual runs and exposes the JAR as a downloadable Actions artifact. Releases are created automatically for pushed `v*` tags.
