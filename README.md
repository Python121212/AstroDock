# AstroDock Minimal — NeoForge 1.21.1

Minecraft 1.21.1 / NeoForge 21.1 向けの最小構成MODです。MOD本体は空のエントリーポイントだけで、起動時に `astrodock` として読み込まれます。

## ビルド

Java 21 が必要です。

```sh
./gradlew build
```

生成物: `build/libs/astrodock-1.0.0.jar`

## GitHub Actions / Release

`push`、Pull Request、または `workflow_dispatch` でビルドします。成功後、Actions の実行画面から `astrodock-neoforge-1.21.1` アーティファクトをダウンロードできます。GitHub Release を公開すると、ビルドした JAR をそのリリースへ自動添付します。
