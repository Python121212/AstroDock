# AstroDock

Minecraft **1.21.1** 用の **NeoForge** モッドです。

- Minecraft: 1.21.1
- NeoForge: 21.1.268
- Mod ID: `astrodock`
- Java: 21
- ビルドツール: Gradle (ModDevGradle)

## 使い方（プレイヤー向け）

1. [Releases](https://github.com/Python121212/AstroDock/releases) から最新の jar をダウンロードします。
2. Minecraft 1.21.1 + NeoForge 21.1 系をインストールします。
3. ダウンロードした jar を `.minecraft/mods` フォルダに入れます。
4. ゲームを起動すると、モッド一覧に「AstroDock」が表示されます。

## 開発者向け

### ローカルでビルド

```bash
./gradlew build
```

できあがった jar は `build/libs/astrodock-<version>.jar` に出力されます。

### GitHub Actions と Release

- `main` などへの push / pull request で、GitHub Actions が自動でビルドし、jar を artifact としてアップロードします。
- タグ `v*`（例: `v0.1.0`）を push すると、Actions が jar を GitHub **Release** に添付して公開します。
- コードを変更したら、その変更は push して `main` に反映し、必要に応じて新しいタグで Release を出し直します。

### 構成

- `src/main/java/com/python121212/astrodock/` — モッド本体の Java コード
  - `AstroDock.java` — メインクラス（`@Mod("astrodock")`）
  - `AstroDockClient.java` — クライアント専用クラス
  - `Config.java` — 設定
- `src/main/templates/META-INF/neoforge.mods.toml` — モッド情報（ビルド時に生成・展開されます）
- `gradle.properties` — Minecraft / NeoForge / モッドのバージョン設定
- `.github/workflows/build.yml` — GitHub Actions（ビルド・artifact・Release 公開）

ライセンス: MIT（`LICENSE` 参照）
