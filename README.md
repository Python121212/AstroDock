# AstroDock

AstroDock は、**Minecraft 1.21.1**（Java 21）向けの NeoForge MOD です。Physics Assembler、Mechanical Bearing、磁石、および AstroDock 専用のクリエイティブタブを追加します。

## 現在の機能

- Physics Assembler はブロックの全6面に設置できます。
- 右クリックでレバーの上下表示を切り替えます。下げたレバーはフレームの開口部から前方へ倒れ、横・下面設置時はブロックの向きに合わせて回転します。
- レバーを下げると、アセンブラー本体と取り付けられているブロック一つをSableの物理サブレベルへ移します。通常は周囲の他のブロックは一緒に動きません。取り付け先が Mechanical Bearing の場合は、その向いている面のブロック1個も取り込み、自動で回転させます。
- 物理化したブロックには `data/astrodock/physics_block_properties/physicalizable.json` でSableの質量・体積・反発・摩擦を明示設定しています（対象は通常の採掘対象ブロック等）。Sableのパンチ物理で叩いて動かせます。通常のMinecraft採掘処理を使うため、サバイバルではブロックの硬さ・ツールに応じた時間がかかり、クリエイティブでは即時破壊されます。打撃音と破壊音もブロック固有の音を再生します。
- Mechanical Bearing は全6面に設置でき、空手で右クリックすると向いている面の隣のブロック1個をSableの回転ジョイントに接続して毎分4回転で回します。もう一度空手で右クリックすると、そのブロックを元の位置へ戻します（戻り先が空いている場合）。Create依存は追加していません。
- Mechanical Bearing 自体が物理化されている場合も、同じ物理サブレベル内の向いている面のブロック1個を接続できます。Bearing に対して相対的に回転し、再度操作するとその位置に戻します。
- 磁石は全6面に設置でき、設置時にクリックした面側がN極（`FACING`）、反対側がS極です。N極=赤、S極=青のテクスチャで、側面はスチール調です。
- 磁石は半径6ブロック以内に落ちている鉄系アイテム（`#astrodock:magnet_attractable`、およびレジストリ名に `iron` を含むアイテム）を、近い方の極へ引き寄せます。ブロックとしての鉄（鉄ブロックなど）ではなく、ドロップアイテム状態のものだけが対象です。
- 磁石も物理アセンブラーで物理化できます。物理化中も（サブレベル上でも）鉄アイテムを引き寄せ続けます。落下中のアイテムに対する簡易的な実装で、壁越しでも引き寄せます。
- 今後、コイルと組み合わせて発電できるようにする予定です。


## ビルド方法

1. Java 21 の JDK をインストールします。
2. `./gradlew build` を実行します（Windows の場合は `gradlew.bat build`）。
3. MOD の JAR は `build/libs/astrodock-1.2.5.jar` に生成されます。
4. Sable 2.0.6 以降を導入し、生成された AstroDock JAR と同じ `mods` フォルダーに配置します。Sable は必須依存です。

## GitHub Actions とリリース

- `.github/workflows/build.yml` は、`main` を対象とする push と pull request でビルド・検証を行います。
- `.github/workflows/release.yml` は、バージョン付き JAR をビルドし、GitHub Release に添付します。`v1.2.5` のようなタグを作成して push するか、Actions タブから **Build and release** を手動実行し、バージョン `1.2.5` を入力してください。JAR は `astrodock-<version>.jar` という名前でリリースされます。

リリースワークフローが `GITHUB_TOKEN` を使って Release を作成できるように、リポジトリの Actions 設定で **Workflow permissions: Read and write permissions** を有効にしてください。

## MOD 情報

- Minecraft: `1.21.1`
- NeoForge: `21.1.235`
- MOD ID: `astrodock`
