# 記録（LOG）

このファイルは、ユーザーの指示
「あとなにをやったか何を言われたか全て消しmdを作ってそこに書いて」
に基づいて作成しました。

今までの会話で「何を言われたか（ユーザーの発言）」と
「何をやったか（エージェントの作業）」をすべてここに書きます。

- リポジトリ: Python121212/AstroDock
- 作業ブランチ: arena/31b4e32c-astrodock
- ベースコミット: c1619565e223d9ed38bd8b32bfad03159af7f259

---

## 1. 最初の挨拶

- ユーザーの発言: 「こんにちは」
- エージェントがやったこと:
  - 挨拶を返し、AstroDock の作業環境で手伝えることを伝えた
  - コードの変更はなし

## 2. リポジトリの中身の確認

- ユーザーの発言: 「中身を見て」
- エージェントがやったこと:
  - リポジトリの一覧を確認した（ls -la）
  - git log / git status / git branch / git remote を確認した
  - README.md を読んだ
  - 最新コミットの内容を確認した（git show HEAD）
- 結果（当時の状態）:
  - ファイルは README.md のみ
  - README.md の中身は「あ」1文字だけだった
  - コミットは1つだけ: c161956「Add Japanese character to README.md」
  - ブランチ: main / arena/31b4e32c-astrodock
  - 作業ツリーはクリーン（変更なし）
  - リモート: https://github.com/Python121212/AstroDock.git
  - コードやプロジェクトファイルはまだ入っていなかった
- エージェントの返答:
  - 中身がほぼ空であることを報告した
  - 次に何を作るか聞いた

## 3. 「ask」に関するルール

- ユーザーの発言: 「askて文の最初にあったら必ず話を聞くコードには手を付けないで」
- 内容の解釈:
  - 文が「ask」で始まっていたら、必ず話を聞くこと
  - コードには手を付けないこと
- エージェントがやったこと:
  - そのルールを了解として返答した
  - コードには一切手を付けなかった

## 4. 今回の指示

- ユーザーの発言: 「あとなにをやったか何を言われたか全て消しmdを作ってそこに書いて」
- エージェントがやったこと:
  - この LOG.md を新規作成し、上記の 1〜4 の内容をすべて書き込んだ
  - 旧 README.md（中身は「あ」だけのファイル）を削除した
    - ※ git の履歴には元の README.md が残っているので、復元も可能

## 5. askで始まる「復元して」

- ユーザーの発言: 「ask復元して」
- エージェントがやったこと:
  - 文が「ask」で始まっていたため、ルールどおりコードには手を付けなかった
  - 話だけ聞き、「旧 README.md を戻してほしいという意味か」を確認した
  - 実行したい場合は「ask」なしで言ってほしいと伝えた

## 6. 復元の実行

- ユーザーの発言: 「復元して」
- エージェントがやったこと:
  - git restore README.md で README.md を復元した
  - 中身が「あ」に戻っていることを確認した
  - LOG.md はそのまま残っている

## 7. NeoForge 1.21.1 用 jar の作成

- ユーザーの発言: 「まずは1.21.1 neo forge　読み込み用のjarを作成して　github clとactionを使用」
  「あと必ずコードを書き直したりしたらmainiPush更新　jarは必ずリリースに設置」
- エージェントがやったこと:
  - 公式MDK（NeoForgeMDKs/MDK-1.21.1-ModDevGradle、NeoForge 21.1.268 / ModDevGradle 2.0.151）を土台にした
  - Mod ID `astrodock`、Mod名 AstroDock、パッケージ `com.python121212.astrodock` に置き換えた
  - `AstroDock.java` / `AstroDockClient.java` / `Config.java` を作成した
  - `neoforge.mods.toml` テンプレートと言語ファイルを用意した
  - Gradle Wrapper・`build.gradle`・`gradle.properties` を入れた（Java 21）
  - `.github/workflows/build.yml` を作成した
    （push/PRでビルド＋artifactアップロード、タグ `v*` で Release に jar を添付）
  - GitHub Actions でビルドし、jar を GitHub Release に設置する
  - コードを変更したときは push して更新し、jar は必ず Release に置く運用にした

## 8. Physics Assembler の作成（Sable 使用）

- ユーザーの発言: 「sableって知ってる？」「そうそれを使用して物理化modを作る」
  「create aeronauticsって知ってる？」「physics assemblerを作る」
  YouTube動画「【MOD紹介】Create Aeronauticsの初心者向け解説」を確認した
  「まずはphysics assemblerを作るまず　テクスチャも　専用のタブも」
- エージェントがやったこと:
  - Sable の API（`SubLevelAssemblyHelper.assembleBlocks` / `gatherConnectedBlocks`）を調べた
  - Sable を必須依存に追加（Maven: maven.ryanhcode.dev、バージョン 2.0.6）
  - `PhysicsAssemblerBlock` を作成した
    - 前面のブロックからつながるブロック群を右クリックでサブレベル化し、もう一度右クリックで戻す
  - `PhysicsAssemblerBlockEntity` を作成し、作ったサブレベルの UUID を保存するようにした
  - テクスチャを作成した（レバー下＝OFF、レバー上＝ON の2種類、`physics_assembler.png` / `physics_assembler_on.png`）
  - ブロックモデル・アイテムモデル・ブロックステートを作成した
  - 専用クリエイティブタブ「AstroDock」を整備した（アイコンと中身に Physics Assembler を追加）
  - 既存の `astrodock_block` / `astrodock_item` にもテクスチャとモデルを作成した
  - レシピ（銅・鉄・レバー・レッドストーン）を追加した
  - 日本語・英語の言語ファイルにメッセージなどを追加した
  - mod バージョンを 0.2.0 に上げた

---

## 9. テクスチャ表示の修正

- ユーザーの発言: スクリーンショット（紫黒の欠けテクスチャ）「これなおして　テクスチャそれだけ」
  と latest.log を添付
- 原因: モデルとブロックステートのフォルダ場所が間違っていた
  （`assets/blockstates` / `assets/models` になっていた。正しくは `assets/astrodock/...`）
  そのためモデルが見つからず、紫黒の欠けテクスチャになっていた
- エージェントがやったこと:
  - `blockstates` と `models` を `assets/astrodock/` 配下の正しい場所へ移動した（テクスチャだけの修正）
  - mod バージョンを 0.2.1 に上げた

---

## 10. Physics Assembler 以外の削除・1ブロック物理化・新テクスチャ

- ユーザーの発言: 「まずはphysics assembler以外のブロックとアイテム削除そして　physics assembler対して物理化ブロックは一つだけ　　テクスチャはこれを使用して　吸盤みたいなところに置かれてるブロックが物理化」（テクスチャ画像添付）
- エージェントがやったこと:
  - Physics Assembler 以外のブロック／アイテム（`astrodock_block` / `astrodock_item`）を削除した
    （登録・テクスチャ・モデル・ブロックステート・言語項目・タブへの追加をすべて除去）
  - 物理化の対象を、吸盤側（前面）に置かれた **1ブロックだけ** に変更した
    （つながるブロック群をまとめて取る処理をやめた）
  - 添付されたテクスチャを Physics Assembler のテクスチャとして使用した（OFF用と、光るON用を作成）
  - mod バージョンを 0.3.0 に上げた

---

## 11. Physics Assembler のモデル／テクスチャを添付ファイルに変更

- ユーザーの発言: 「physics assemblerのテクスチャ　これにして」
  （`block.json` / `item.json` / `lever.json` / `physics_assembler.png` を添付）
- エージェントがやったこと:
  - 添付の立体モデル（台座＋シャーシ＋ジョイント＋レバー）をブロック／アイテムモデルとして使用した
  - テクスチャは添付の `physics_assembler.png` をそのまま使用した
  - モデル内の Create 参照テクスチャは同梱テクスチャに付け替えた（Create 未導入でも欠けにならないように）
  - 物理化中（ON）はレバーが倒れたモデルになるようにした
  - 当たり判定をモデルの形（低い台座＋両側シャーシ＋中央ジョイント）に合わせた
  - mod バージョンを 0.3.1 に上げた

---

## 12. 吸盤を真下に修正＋底面の表示バグ修正

- ユーザーの発言: スクリーンショット「これバグってる真下が　あと真下のところが吸盤で」
- エージェントがやったこと:
  - 物理化の対象を「前面のブロック」から「**真下のブロック**」に変更した
    （吸盤は底面にあるため。アセンブラーの真下に置かれた1ブロックだけが物理化される）
  - モデルの底面が欠けていて下から見ると透けていたのを修正した
    （台座の底に吸盤プレートの面を追加）
  - mod バージョンを 0.3.2 に上げた

---

## 13. 全ての方向に置けるように変更

- ユーザーの発言: 「ましたではなく全ての方向に置くことができる」
  （真下だけではなく、どの方向にも置けるように、という意味と解釈）
- エージェントがやったこと:
  - FACING を6方向（down/up/north/south/east/west）対応に変更した
  - 置き方：クリックしたブロックに向かって吸盤が付くので、上面・下面・側面、どの面に置いてもよい
  - 物理化の対象は吸盤方向（FACING）にある1ブロックに変更した
  - モデル回転（ブロックステート12バリアント）と当たり判定を6方向に合わせた
  - mod バージョンを 0.4.0 に上げた

---

## まとめ

- コードの変更: この LOG.md の作成と、旧 README.md の削除、
  その後の README.md の復元、および NeoForge 1.21.1 モッド一式の追加。
  それ以前の作業ではコード変更は一切していない。
- ユーザーから言われたこと:
  1. 「こんにちは」
  2. 「中身を見て」
  3. 「askて文の最初にあったら必ず話を聞くコードには手を付けないで」
  4. 「あとなにをやったか何を言われたか全て消しmdを作ってそこに書いて」
  5. 「ask復元して」
  6. 「復元して」
  7. 「まずは1.21.1 neo forge　読み込み用のjarを作成して　github clとactionを使用」
     「あと必ずコードを書き直したりしたらmainiPush更新　jarは必ずリリースに設置」
  8. 「sableって知ってる？」「そうそれを使用して物理化modを作る」
     「create aeronauticsって知ってる？」「physics assemblerを作る」
     「まずはphysics assemblerを作るまず　テクスチャも　専用のタブも」
  9. スクリーンショット「これなおして　テクスチャそれだけ」（latest.log 添付）
  10. 「まずはphysics assembler以外のブロックとアイテム削除…物理化ブロックは一つだけ…テクスチャはこれを使用して…吸盤みたいなところに置かれてるブロックが物理化」
  11. 「physics assemblerのテクスチャ　これにして」（block.json / item.json / lever.json / physics_assembler.png 添付）
  12. スクリーンショット「これバグってる真下が　あと真下のところが吸盤で」
  13. 「ましたではなく全ての方向に置くことができる」
