# AstroDock

Minecraft **1.21.1** 用の **NeoForge** モッドです。

- Minecraft: 1.21.1
- NeoForge: 21.1.268
- Mod ID: `astrodock`
- Java: 21
- ビルドツール: Gradle (ModDevGradle)

## 使い方（プレイヤー向け）

1. [Releases](https://github.com/Python121212/AstroDock/releases) から最新の jar をダウンロードします。
2. Minecraft 1.21.1 + NeoForge 21.1 系と、**Sable**（NeoForge 1.21.1 向け、`[2.0.6,3.0)`）をインストールします。AstroDock は物理化に **Sable が必須** です。
3. ダウンロードした jar を `.minecraft/mods` フォルダに入れます。
4. ゲームを起動すると、モッド一覧に「AstroDock」が表示されます。

## フィジクス・アセンブラー（Physics Assembler）

この mod のブロックは **フィジクス・アセンブラー**、アイテムはアセンブラーと **スーパーグルー** です（専用タブ「AstroDock」に入っています）。

1. 物理化したいブロックを置き、**どの面からでも**（上・下・横）フィジクス・アセンブラーをそのブロックに付くように置きます。吸盤が向いた面のブロックが対象になります。
2. （複数まとめて物理化したいとき）**スーパーグルー** を持って右クリックで範囲の1角を選び、反対側の角を右クリックすると、その範囲が接着されます（太い緑枠でプレビュー表示され、1角目を選ぶと「もう一度右クリックで確定」と案内が出ます。角同士24ブロック未満・最大7000ブロックまで、1回の接着で耐久1消費）。Super Glueを持っていると接着済みの範囲が緑の枠で見え、範囲を左クリックすると接着を剥がせます。
3. アセンブラーを右クリックすると、吸盤側のブロック（接着されていればそのグループ全体）と **アセンブラー自身が一緒に** **Sable のサブレベル（物理オブジェクト）** になります。重力で落ちたり、押されたりします。
4. 物理化したブロック（アセンブラー含む）を **左クリックで叩く** と、破片が飛んでそのブロックの音が鳴り、ブロックが動きます。物理化ブロックが落ちて地面などにぶつかると、速さ・倒れ方（回転）・重さで音量と音程が変わる衝突音が鳴ります。
5. 左クリックを **長押し** するとブロックが壊れます。クリエイティブでは5フレーム（0.25秒）の長押しで一瞬で壊れ（ヒビは出ません）、サバイバルでは5フレーム ＋ そのブロックの通常の破壊時間（持っている道具で計算）かかります。長押し中は破片が出て、サバイバルではヒビ（クラック）も入ります。壊すと破片と壊れる音が出て、サバイバルではドロップも出ます。
6. 物理化されたアセンブラーをもう一度右クリックすると、アセンブラーとブロックをワールドに戻します（速く動きすぎているときは止まってから試してください）。接着範囲も一緒に戻ります。

> 物理化されるのは吸盤側のブロック（＋アセンブラー自身）です。複数ブロックをまとめたいときは、先にスーパーグルーで接着してください。
> アセンブラーだけを壊してしまうと、残ったブロックは右クリックでは戻せなくなります（長押しで壊すことはできます）。

## 開発者向け

### ローカルでビルド

```bash
./gradlew build
```

できあがった jar は `build/libs/astrodock-<version>.jar` に出力されます。

### GitHub Actions と Release

- `main` などへの push / pull request で、GitHub Actions が自動でビルドし、jar を artifact としてアップロードします。
- タグ `v*`（例: `v0.0.1`）を push すると、Actions が jar を GitHub **Release** に添付して公開します。
- コードを変更したら、その変更は push して `main` に反映し、必要に応じて新しいタグで Release を出し直します。

### 構成

- `src/main/java/com/python121212/astrodock/` — モッド本体の Java コード
  - `AstroDock.java` — メインクラス（`@Mod("astrodock")`）・各ブロック/アイテム/タブの登録
  - `block/PhysicsAssemblerBlock.java` — フィジクス・アセンブラー本体（Sable で組み立て/分解）
  - `block/entity/PhysicsAssemblerBlockEntity.java` — 組み立てたサブレベルの記録
  - `AstroDockClient.java` — クライアント専用クラス
  - `Config.java` — 設定
- `src/main/templates/META-INF/neoforge.mods.toml` — モッド情報（ビルド時に生成・展開されます）
- `gradle.properties` — Minecraft / NeoForge / モッドのバージョン設定
- `.github/workflows/build.yml` — GitHub Actions（ビルド・artifact・Release 公開）

ライセンス: MIT（`LICENSE` 参照）
