# AstroDock — NeoForge 1.21.1

Minecraft 1.21.1 / NeoForge 21.1.268 向けの、Sableを使った単体ブロック物理化MODです。追加の依存MODは **Sable 2.0.6 以上（2.x）だけ**です。Create / Create Aeronautics は不要です。

## Physics Assembler

- どの面にも設置できます。後ろ側の吸盤が、設置先のブロックに向きます。
- 吸盤に接しているブロック **1個だけ** を対象にします。隣接ブロックは自動でまとめません。
- 右クリック長押しで表示されるレバーを **上にドラッグ** すると物理化、**下にドラッグ** すると通常のブロックに戻します。ホイールでも操作できます。短い右クリックは切り替えのショートカットです。
- サバイバルでも、物理化したブロックを殴って動かせます（Sableの標準動作）。
- 解除先に別のブロックがある場合は、物理ブロックを残して解除を中止します。複数ブロックの接着・増築・分割は今回の対象外です。
- アセンブラを破壊した場合は、対象が現在いる空き位置、または元の位置に安全に戻せるときだけ自動で戻します。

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

生成物: `build/libs/astrodock-1.1.0.jar`

通常のプレイでは、[Sable（NeoForge 1.21.1版）](https://modrinth.com/project/T9PomCSv) を `mods` フォルダーに入れてください。開発用の `runClient` / `runServer` では、SableのNeoForge版をランタイム依存として取得する設定です。

## GitHub Actions / Release

`push`、Pull Request、または `workflow_dispatch` でビルドします。成功後、Actions の実行画面から `astrodock-neoforge-1.21.1` アーティファクトをダウンロードできます。GitHub Release を公開すると、ビルドした JAR をそのリリースへ自動添付します。
