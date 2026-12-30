# RTMU Async Rail 1.1.0-alpha6 改変記録

## NeoForge 本体統合版（2026年12月30日）

以下は元のアドオンの履歴です。本体統合版は単体で動作します。車両・レール・設置物の読み込みと描画キューを本体に統合し、遠距離で形状を簡略化する処理と設定を削除しました。


## 2026年12月30日 — LGPL v3 での配布準備

- MOD メタデータのライセンス表記を LGPL-3.0-only に変更しました。
- LGPL v3（LICENSE）と GPL v3（COPYING）の全文、著作権表示・出典（NOTICE.md）、各ソースファイルのライセンス表示、および本改変記録を追加しました。
- ビルド時にこれらの文書を JAR 内の META-INF に収録するよう build.py を変更しました。
- alpha6 の実行時の処理とバージョン番号を維持しています。
- MOD の全ソースコード、オフライン試験用ソースコード、ビルド手順を対応するソース ZIP に収録しています。

## RTMU 由来のコードと改変・互換性対応

以下は、alpha シリーズの開発中に行い、2026年12月30日時点の alpha6 に含まれている改変です。各コード断片の初回改変日は特定できていないため、元のコードの出典と改変内容を記録しています。

照合に使用した RTMU 本体のソースは、コミット [6ec1bd8f73c397ea415e8216a89e33a9219645b0](https://github.com/325-Sunnygo/RealTrainModUnofficial/tree/6ec1bd8f73c397ea415e8216a89e33a9219645b0) です。

| 本アドオンのファイル・メソッド | RTMU 本体のファイル・メソッド | 改変内容 |
| --- | --- | --- |
| asyncrail/Packing.java — pack | client/render/MeshCapture.java — Source.upload | 記録済みの頂点配列と頂点ごとの属性情報を BufferBuilder に変換する処理を改変しました。ワーカースレッドで頂点データを生成し、その場で GPU に転送せず、バイト列と描画状態を返すようにしました。 |
| asyncrail/Replay.java — emit | client/model/MqoModelLoader.java — MqoModel.emitBatch、normalizeNormal | 頂点の出力、座標・法線の変換および法線の正規化処理を改変しました。法線計算の再利用機能と、ワーカースレッドに対応した頂点出力を追加しました。 |
| asyncrail/Replay.java — compile | client/render/VehicleScriptRenderers.java — replay | 記録された描画命令を処理する仕組みを改変し、対応可能な命令を後から実行できる計画に変換するようにしました。非対応の命令が含まれる場合は既存の処理に戻ります。 |
| asyncrail/mixin/Models.java — registerExact | client/model/MqoModelLoader.java — register | 座標インデックスへの登録処理と連続する重複の除去処理を改変しました。法線の平滑化が無効な場合に不要な登録処理を省略します。 |
| asyncrail/Lights.java — resample | jp/ngt/rtm/render/RailPartsRenderer.java — sampleBrightness | RTMU の光量取得時の座標計算規則を維持し、実際の光量取得は RTMU 本体に委譲しています。同一呼び出し内で光量取得結果を再利用する処理を追加しました。 |
| asyncrail/Lookahead.java — scan | client/renderer/RailCoreBlockEntityRenderer.java、client/model/MqoModelLoader.java | 既存のレール定義とリソース検索のインターフェースを利用し、上限を設けた先行読み込み処理を追加しました。 |

上表の client/... は、RTMU 本体の src/main/java/com/portofino/realtrainmodunofficial からの相対パスです。

## RTMU 本体に対するその他の追加・変更機能

本アドオンでは、以下の機能を追加しています。

- クライアント側のワーカースレッドによる処理
- アセットの非同期準備と描画命令の再生
- 頂点のインデックス化とオプションの一括描画
- GPU 転送予算の制御
- 頂点バッファ・テクスチャのメモリプール
- キャッシュの無効化制御
- Mixin による処理への介入と内部データへのアクセス
- 特定パックとの互換性を保つ実行時キャッシュ

本アドオンは、別途入手した RTMU 1.1.0 の JAR と組み合わせて使用します。RTMU 本体のソースツリーやバイナリは同梱していません。

Patterns.java のパック互換性処理では、BarusPlatform、600VsRailPack2、Advanced Rails の8種類の既知スクリプトをハッシュ値で識別します。実行時に元のスクリプト関数から結果を取得して使用しており、パックのスクリプト本文やアセットは収録していません。各パックの出典と利用規約は NOTICE.md を参照してください。

実装内容と alpha6 の試験範囲についてはソースコードおよび付属文書を、導入・再ビルド方法については README.md を参照してください。
