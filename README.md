# AstroDock

AstroDock は、**Minecraft 1.21.1**（Java 21）向けの NeoForge MOD です。Physics Assembler と AstroDock 専用のクリエイティブタブを追加します。

## 現在の機能

- Physics Assembler はブロックの全6面に設置できます。
- 設置時はレバーが上がった状態で、右クリックすると下がります。以後、右クリックするたびに上下が切り替わります。
- この段階ではブロックの物理化と超粘着剤は未実装です。

## ビルド方法

1. Java 21 の JDK をインストールします。
2. `./gradlew build` を実行します（Windows の場合は `gradlew.bat build`）。
3. MOD の JAR は `build/libs/astrodock-1.1.2.jar` に生成されます。
4. 生成された JAR を、Minecraft 1.21.1 と NeoForge を導入した環境の `mods` フォルダーに配置します。

## GitHub Actions とリリース

- `.github/workflows/build.yml` は、`main` を対象とする push と pull request でビルド・検証を行います。
- `.github/workflows/release.yml` は、バージョン付き JAR をビルドし、GitHub Release に添付します。`v1.1.2` のようなタグを作成して push するか、Actions タブから **Build and release** を手動実行し、バージョン `1.1.2` を入力してください。JAR は `astrodock-<version>.jar` という名前でリリースされます。

リリースワークフローが `GITHUB_TOKEN` を使って Release を作成できるように、リポジトリの Actions 設定で **Workflow permissions: Read and write permissions** を有効にしてください。

## MOD 情報

- Minecraft: `1.21.1`
- NeoForge: `21.1.235`
- MOD ID: `astrodock`
