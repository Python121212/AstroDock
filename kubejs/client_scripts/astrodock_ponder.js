// AstroDock + Ponder for KubeJS
//
// 必要なMOD: KubeJS と Ponder for KubeJS のみ（Create は不要）
//   - Ponder for KubeJS は 1.21.1 では Ponder ライブラリを内包しているため、Create なしで動作します
//   - 動作確認対象: ponderjs 1.21.1-2.4.0+neoforge
//
// 導入方法:
//   1. mods に KubeJS と Ponder for KubeJS を入れる
//   2. このファイルを <インスタンス>/kubejs/client_scripts/ にコピーする
//   3. ゲーム内で /kubejs reload client_scripts を実行する
//   4. インベントリで対象ブロックにカーソルを合わせ、W 長押しで Ponder を開く
//
// このスクリプトは Create 固有のAPI（PonderPalette / Facing / Direction など）を
// 使っていないため、KubeJS + Ponder for KubeJS だけで読み込めます。
//
// AstroDock のブロックは Sable のサブレベルを使うため、Ponder のシーン内では
// 実際の物理・回転は動きません。ここではブロックの置き換えとテキストで
// 「何が起きるか」を説明しています。

const ASSEMBLER = "astrodock:physics_assembler";
const BEARING = "astrodock:mechanical_bearing";
const MAGNET = "astrodock:magnet";
const COIL = "astrodock:coil";

Ponder.tags((event) => {
    event.createTag(
        "astrodock:astrodock",
        ASSEMBLER,
        "AstroDock",
        "物理化・回転・磁石・コイルの使い方",
        [ASSEMBLER, BEARING, MAGNET, COIL]
    );
});

Ponder.registry((event) => {
    // ------------------------------------------------------------------
    // Physics Assembler
    // ------------------------------------------------------------------
    event.create(ASSEMBLER).scene("astrodock_physics_assembler", "Physics Assembler: ブロックを物理化する", (scene, util) => {
        scene.showBasePlate();
        scene.world.setBlock([2, 1, 2], "minecraft:stone", false);
        scene.idle(10);
        scene.world.setBlock([2, 2, 2], Block.id(ASSEMBLER).with("facing", "up"), true);
        scene.idle(20);

        scene
            .text(80, "レバーを下げると、アセンブラーと\n取り付け先のブロック1個が物理化されます。", [2.5, 3.1, 2.5])
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(30);

        scene.showControls(40, [2.5, 3.1, 2.5], "down").rightClick().withItem(ASSEMBLER);
        scene.idle(10);
        scene.world.modifyBlock([2, 2, 2], (state) => state.with("raised", false), true);
        scene.idle(30);

        scene
            .text(80, "物理化したブロックは Sable の物理ボディになり、\nパンチで押したり動かしたりできます。", [2.5, 2.3, 2.5])
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(40);

        scene
            .text(100, "取り付け先が Mechanical Bearing のときは、\n向いている面のブロックも一緒に取り込みます。", [2.5, 4.2, 2.5])
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(50);
    });

    // ------------------------------------------------------------------
    // Mechanical Bearing
    // ------------------------------------------------------------------
    event.create(BEARING).scene("astrodock_mechanical_bearing", "Mechanical Bearing: ブロックを回す", (scene, util) => {
        scene.showBasePlate();
        scene.world.setBlock([2, 1, 2], "minecraft:stone", false);
        scene.world.setBlock([2, 2, 2], Block.id(BEARING).with("facing", "up"), true);
        scene.idle(15);
        // 回転が分かるように、色の付いた磁石を回転対象として使う
        scene.world.setBlock([2, 3, 2], Block.id(MAGNET).with("facing", "north"), true);
        scene.idle(20);

        scene
            .text(90, "ベアリングは向いている面のブロック1個を\n回転ジョイントでつないで回します（毎分4回転）。", [2.5, 4.2, 2.5])
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(20);

        scene.showControls(40, [2.5, 3.1, 2.5], "down").rightClick();
        scene.idle(15);

        // 回転の表現: ブロックの向きを順番に変える
        let directions = ["east", "south", "west", "north", "east", "south", "west", "north"];
        for (let i = 0; i < directions.length; i++) {
            scene.world.modifyBlock([2, 3, 2], (state) => state.with("facing", directions[i]), false);
            scene.idle(4);
        }

        scene
            .text(90, "回転しているブロックは物理ボディなので、\nパンチで揺らすこともできます。", [2.5, 4.2, 2.5])
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(40);

        scene
            .text(100, "もう一度空手で右クリックすると、\n回転を止めて元の位置に戻します。", [2.5, 4.2, 2.5])
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(50);
    });

    // ------------------------------------------------------------------
    // Magnet
    // ------------------------------------------------------------------
    event.create(MAGNET).scene("astrodock_magnet", "Magnet: N/S極と鉄の吸引", (scene, util) => {
        scene.showBasePlate();
        scene.world.setBlock([2, 1, 2], Block.id(MAGNET).with("facing", "up"), false);
        scene.idle(20);

        scene
            .text(80, "上の面がN極（赤）、反対の面がS極（青）です。\n設置時にクリックした面側がN極になります。", [2.5, 2.1, 2.5])
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(30);

        scene.world.createItemEntity([2.5, 3.6, 2.5], [0, 0, 0], "minecraft:iron_ingot");
        scene.idle(5);
        scene
            .text(90, "近くに落ちている鉄系アイテムを、近い方の極へ引き寄せます。\n設置済みの鉄ブロックなどは動きません。", [2.5, 3.4, 2.5])
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(40);

        scene.world.setBlock([1, 1, 2], Block.id(MAGNET).with("facing", "up"), true);
        scene.idle(10);
        scene
            .text(100, "面でつなげた磁石は1つの磁石として扱われ、\n1個増えるごとに到達距離と吸引力が上がります。", [2.5, 2.6, 2.5])
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(50);
    });

    // ------------------------------------------------------------------
    // Coil
    // ------------------------------------------------------------------
    event.create(COIL).scene("astrodock_coil", "Coil: 磁石を回して発電する", (scene, util) => {
        scene.showBasePlate();
        scene.world.setBlock([1, 1, 2], Block.id(COIL).with("facing", "east"), false);
        scene.world.setBlock([3, 1, 2], Block.id(COIL).with("facing", "west"), false);
        scene.world.setBlock([2, 1, 1], Block.id(COIL).with("facing", "south"), false);
        scene.world.setBlock([2, 1, 3], Block.id(COIL).with("facing", "north"), false);
        scene.world.setBlock([2, 1, 2], Block.id(MAGNET).with("facing", "north"), true);
        scene.idle(25);

        scene
            .text(90, "コイルは磁束の『変化』で発電します。\n磁石が止まっていると発電しません。", [2.5, 2.5, 2.5])
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(30);

        let directions = ["east", "south", "west", "north", "east", "south", "west", "north"];
        for (let i = 0; i < directions.length; i++) {
            scene.world.modifyBlock([2, 1, 2], (state) => state.with("facing", directions[i]), false);
            scene.idle(5);
        }

        scene
            .text(100, "ベアリングで磁石を回すと磁束が変化し、\n蓄電が進みます。", [2.5, 2.6, 2.5])
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(30);

        scene
            .text(110, "蓄電量はコンパレーターで読み出せます（0〜15）。\nコイルを面でつなげると巻き数が増えて強くなります。", [2.5, 3.5, 2.5])
            .placeNearTarget()
            .attachKeyFrame();
        scene.idle(50);

        scene
            .text(90, "空手で右クリックすると、巻き数・磁場・磁束・\n蓄電量をアクションバーで確認できます。", [2.5, 2.5, 2.5])
            .placeNearTarget();
        scene.idle(40);
    });
});
