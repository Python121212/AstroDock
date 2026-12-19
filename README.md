# AstroDock

AstroDock は、**Minecraft 1.21.1**（Java 21）向けの NeoForge MOD です。Physics Assembler、Mechanical Bearing、磁石、コイル、および AstroDock 専用のクリエイティブタブを追加します。

## 現在の機能

- Physics Assembler はブロックの全6面に設置できます。
- 右クリックでレバーの上下表示を切り替えます。下げたレバーはフレームの開口部から前方へ倒れ、横・下面設置時はブロックの向きに合わせて回転します。
- レバーを下げると、アセンブラー本体と取り付けられているブロック一つをSableの物理サブレベルへ移します。通常は周囲の他のブロックは一緒に動きません。取り付け先が Mechanical Bearing の場合は、その向いている面のブロック1個も取り込み、自動で回転させます。
- 物理化したブロックには `data/astrodock/physics_block_properties/physicalizable.json` でSableの質量・体積・反発・摩擦を明示設定しています（対象は通常の採掘対象ブロック等）。Sableのパンチ物理で叩いて動かせます。通常のMinecraft採掘処理を使うため、サバイバルではブロックの硬さ・ツールに応じた時間がかかり、クリエイティブでは即時破壊されます。打撃音と破壊音もブロック固有の音を再生します。
- Mechanical Bearing は全6面に設置でき、空手で右クリックすると向いている面の隣のブロック1個をSableの回転ジョイントに接続して毎分4回転で回します。もう一度空手で右クリックすると、そのブロックを元の位置へ戻します（戻り先が空いている場合）。Create依存は追加していません。
- Mechanical Bearing 自体が物理化されている場合も、同じ物理サブレベル内の向いている面のブロック1個を接続できます。Bearing に対して相対的に回転し、再度操作するとその位置に戻します。
- 磁石は全6面に設置でき、設置時にクリックした面側がN極（`FACING`）、反対側がS極です。N極=赤、S極=青のテクスチャで、側面はスチール調です。
- 磁石は半径6ブロック以内に落ちている鉄系アイテム（`#astrodock:magnet_attractable`、およびレジストリ名に `iron` を含むアイテム）を、近い方の極へ引き寄せます。ブロックとしての鉄（鉄ブロックなど）ではなく、ドロップアイテム状態のものだけが対象です。吸引はバネ・ダンパー方式で、極の目標点は2つの極の間を連続的に移動するため、磁石が回転・移動していてもアイテムは滑らかに追従します。
- 面で接する磁石はひとつの磁石として扱われ、1個増えるごとに到達距離 +2ブロック、吸引力 +35%（最大16個まで）になります。
- 磁石も物理アセンブラーで物理化できます。物理化中も（サブレベル上でも）鉄アイテムを引き寄せ続けます。落下中のアイテムに対する簡易的な実装で、壁越しでも引き寄せます。
- コイルは全6面に設置でき、`FACING` が巻き軸です。面で接するコイルはひとつのコイルとして扱われ、巻き数（最大32）が増えます。
- コイルは半径4ブロック以内の磁石の磁束を測り、**磁束の変化量**を電力に変換します（電磁誘導）。静止した磁石では発電せず、ベアリングなどで磁石を回す・動かすと発電します。発生量は `|磁束の変化| × 巻き数`。
- 磁束は「磁石のN極の向き × 磁石からコイルへの方向 ÷ 距離²」に、コイルの向き（`FACING`が磁石を向くほど強い）を掛けた値で、回転中は正弦波状に変化します。
- 蓄電量はコンパレーターで読み出せます（0〜15）。空手で右クリックするとアクションバーに巻き数・磁場・磁束・蓄電量を表示します（蓄電はNBTに保存）。
- コイルも物理アセンブラーで物理化できます（物理化中も磁場計測と蓄電を継続）。
- 今後、この蓄電を使って電気（動力）を取り出せるようにする予定です。


## 使い方の表示（ツールチップ / Ponder for KubeJS）

- 各ブロックのアイテムには、使用手順をツールチップで表示します（`tooltip.astrodock.*`、日英対応）。
- **Ponder for KubeJS 連携**: `kubejs/client_scripts/astrodock_ponder.js` に、全4ブロックのPonderシーンを用意しています。
  - 必要なのは **KubeJS** と **Ponder for KubeJS** の2つだけです（**Create は不要**）。1.21.1 では Create から切り出された単体の Ponder ライブラリを内包しているため、KubeJS 系の依存（Rhino など）以外は追加導入なしで動きます。動作確認対象は `ponderjs 1.21.1-2.4.0+neoforge` です。
  - Ponder はクライアント側の機能なので、スクリプトは `client_scripts` に置きます（サーバーには不要）。
  1. `mods` に KubeJS と Ponder for KubeJS を入れる
  2. `kubejs/client_scripts/astrodock_ponder.js` をインスタンスの `kubejs/client_scripts/` にコピー
  3. ゲーム内で `/kubejs reload client_scripts` を実行
  4. インベントリでブロックにカーソルを合わせ、`W` 長押しでPonderを開く
  - Ponder for KubeJS を入れない構成では、このスクリプトは配置しないでください（`Ponder` が未定義になりKubeJSがエラーを出します）。
- シーン内容: Physics Assembler（レバーで物理化・パンチで移動）、Mechanical Bearing（毎分4回転・戻し方・物理化時）、磁石（N/S極・鉄アイテム吸引・連結強化）、コイル（磁束変化による発電・コンパレーター・連結で巻き数増）。
- AstroDock のブロックは Sable のサブレベルを使うため、Ponder のシーン内では実際の物理・回転は動きません。スクリプト内ではブロックの置き換えとテキストで挙動を説明しています（1.19以降の `Ponder.tags` / `Ponder.registry` 記法）。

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
