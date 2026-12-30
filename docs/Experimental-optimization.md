# NeoForge 1.21.1 / RTMU 1.1.0 実験版

RTMU Async Rail α6 のクライアント用処理を本体に収録。通常版の RTMU と入れ替え、単体版 Async Rail は外してください。重複を防ぐため rtmu_rail_test は非互換として宣言しています。Fabric 版は対象外です。

車両・レール・設置物の読み込みとレール描画キューは本体から呼び出します。モデル構築・固定レール・GPU リソースの処理には同梱のクライアント用 Mixin も使用します。モデルの読み込み、法線計算、固定メッシュの構築、PNG 展開を条件に応じてワーカーへ渡し、描画スレッドでの転送量と時間を制御します。VBO とテクスチャは分割転送し、使用可能な場合にプールで再利用します。

距離による形状簡略化は含みません。パックの書き換えは不要です。区画描画、インスタンシング、インデックス化、先読み、スクリプト結果再利用、空処理の省略、PBO は初期状態で無効です。個別に JVM 引数で試す場合はそれぞれ `-Dasyncrail.regions=true`, `-Dasyncrail.instances=true`, `-Dasyncrail.indexed=true`, `-Dasyncrail.prefetch=true`, `-Dasyncrail.periodic=true`, `-Dasyncrail.skipEmpty=true`, `-Dasyncrail.pbo=true` を指定します。プールの切り分けには `-Dasyncrail.disableVboPool=true` と `-Dasyncrail.disableTexturePool=true` を使用できます。

## 再検証

Java 21 を使用。legacyInventoryRegression はリポジトリの隣の reference/KaizPatchX-master に KaizPatchX のモデル JSON が必要です。確認時のコミットは 27c0295107da5a16bc0d87319d3542f1f7f64698 です。

```sh
./gradlew :build :legacyModelCorpus :legacyScriptRegression :legacyInventoryRegression :legacyPackGeometryRegression -PlegacyPackZip="$PACK"
python3 verification/asyncrail/tests.py --jdk "$JAVA_HOME" --libraries "$PRISM_LIBRARIES" --rtmu build/libs/realtrainmodunofficial-neoforge-1.1.0.jar --pack "$PACK" --egl
```

PACK は手元の MQO/MQOZ 入りパック ZIP、PRISM_LIBRARIES は PrismLauncher の libraries ディレクトリです。--pack は複数指定できます。追加試験の依存環境は NeoForge 21.1.267、Linux の --egl は GCC と Mesa EGL 開発環境を使います。ソフトウェア描画と一部代替クラスによる比較で、実際のワールドや実 GPU での性能を保証する試験ではありません。

出典・変更履歴は src/main/resources/META-INF/asyncrail/ を参照してください。
