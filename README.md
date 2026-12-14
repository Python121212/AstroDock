# AstroDock — NeoForge 1.21.1

Minecraft 1.21.1 / NeoForge 21.1.268 向けの、Sableを使った単体ブロック物理化MODです。追加の依存MODは **Sable 2.0.6 以上（2.x）だけ**です。Create / Create Aeronautics は不要です。

## Physics Assembler

- どの面にも設置できます。床・天井でも本体は直立したまま、吸盤だけが設置した面へ向きます。壁に設置すると吸盤は壁側を向きます。
- 吸盤に接しているブロック **1個だけ** を対象にし、Physics Assembler 本体も一緒に物理化します。隣接ブロックは自動でまとめません。
- 右クリック長押しで表示されるレバーを **上にドラッグ** すると物理化、**下にドラッグ** すると本体と対象を通常のブロックに戻します。ホイールでも操作できます。短い右クリックは切り替えのショートカットです。
- 物理化した本体・対象を左クリック（パンチ）すると動かせます。クリエイティブでは通常の左クリックは破壊せず、Shift＋左クリックで破壊できます。サバイバルではSableのパンチ操作と共通のクールダウンを使用します。
- 解除先が塞がっているか、本体がグリッドに整列していない場合は物理状態を維持します。追加されたブロックは削除せず、複数ブロックの接着・増築・分割は今回の対象外です。
- アセンブラを破壊した場合は、対象を現在いる空き位置、または元の位置に安全に戻せるときだけ自動で戻します。追加ブロックは保持します。

レシピ（バニラ素材のみ）:

```text
  L
IRI
ISI

L = レバー / I = 鉄インゴット / R = レッドストーン / S = スライムボール
```

クリエイティブでは専用の「AstroDock」タブと「レッドストーン」タブ、または `/give @s astrodock:physics_assembler` で入手できます。

## ビルド

Java 21 が必要です。

```sh
./gradlew build
```

生成物: `build/libs/astrodock-1.2.0.jar`

通常のプレイでは、[Sable（NeoForge 1.21.1版）](https://modrinth.com/project/T9PomCSv) を `mods` フォルダーに入れてください。開発用の `runClient` / `runServer` では、SableのNeoForge版をランタイム依存として取得する設定です。

## GitHub Actions / Release

`push`、Pull Request、または `workflow_dispatch` でビルドします。成功後、Actions の実行画面から `astrodock-neoforge-1.21.1` アーティファクトをダウンロードできます。GitHub Release を公開すると、ビルドした JAR をそのリリースへ自動添付します。
