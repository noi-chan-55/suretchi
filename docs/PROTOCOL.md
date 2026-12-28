# すれちがい 通信プロトコル（v1）

実装: `app/src/main/java/io/github/surechigai/protocol/` と `.../ble/`

## 1. アドバタイズ（看板）

| 項目 | 内容 |
|---|---|
| メインパケット | Flags + 128bit Service UUID `7d2c6a40-58b1-4f0e-9a63-5c1e0b5e2a01`（計21バイト） |
| スキャンレスポンス | 同UUIDの Service Data（6バイト）: `[format=1][token:4][flags:1]` |
| token | 4バイトのランダム値。30分ごと・BLE再起動ごとに作り直す（端末の追跡防止） |
| flags | 予約（将来の「短文」「長文あり」の印に使う） |

- 端末名・送信電力は載せない。
- アドバタイズ非対応端末（`isMultipleAdvertisementSupported == false`）は受信専用。スキャンして見つけた相手には GATT クライアントとして接続し、**双方向**に交換する。

## 2. GATT（電話）

| UUID | 種別 | 用途 |
|---|---|---|
| `...2a01` | Service | |
| `...2a02` INBOX | Write (with response) | クライアント → サーバーの要求パケット |
| `...2a03` OUTBOX | Read | サーバー → クライアントの応答パケット |

クライアントは MTU 517 を要求し、`CONNECTION_PRIORITY_HIGH` を設定してから Service Discovery を行う。

### 2.1 パケット

```
開始パケット: [flags:1][payloadLength:4 BE][mtuHint:2 BE][data...]
継続パケット: [flags:1][data...]
状態パケット: [flags:1]   ※サーバー → クライアントのみ
```

| flag | 値 | 意味 |
|---|---|---|
| START | 0x01 | フレームの最初 |
| END | 0x02 | フレームの最後 |
| DEFLATE | 0x04 | payload は deflate 圧縮された JSON（256バイト超のとき） |
| PENDING | 0x10 | 応答を作成中。少し待って再読込 |
| EMPTY | 0x20 | 応答なし |

- クライアントは 1 パケット ≤ `MTU - 3` で書き込む（Prepared Write は使わない）。
- `mtuHint` によりサーバーは `min(512, MTU - 1)` で応答を分割する（Android 5.0 のサーバーは MTU 変更通知を受け取れないため）。
- オフセット付き Read（Read Blob）にも対応。
- フレーム上限 512KB（伸長後も同じ）。違反したらセッションを破棄。

### 2.2 フレーム（JSON）

すべて `SyncFrame` 1種類で表す。未知のフィールドは無視する（前方互換）。

```json
{"t":"hello","ver":1,"tok":"0a1b2c3d","ids":["<uuid>",...],"ackIds":["<uuid>",...]}
{"t":"hello_ok","ver":1,"ids":[...],"ackIds":[...],"want":[...],"wantAcks":[...]}
{"t":"push","ver":1,"messages":[...],"acks":[...],"want":[...],"wantAcks":[...]}
{"t":"push_ok","ver":1,"messages":[...],"acks":[...]}
{"t":"error","ver":1}
```

### 2.3 同期の流れ（仕様 3.3）

1. **hello**: クライアントが中継対象の ID 一覧（新しい順・最大1000件、ack も同様）を送る。サーバーは自分の一覧と、クライアントにあって自分にない ID (`want`) を返す。
2. **push**（必要な回数だけ繰り返す）: クライアントはサーバーが欲しがった本文を最大25件／ack 最大200件ずつ送り、自分が欲しい ID を `want` で要求する。サーバーは受け取ったものを保存し、要求された本文と ack を返す。
3. 受け取った側は `hops + 1` で保存し、新しく受け取ったメッセージごとに ack を作る。**作った ack は同じセッション内で相手に返す**（直接すれ違っただけでも投稿者に「届いた」が伝わる）。
4. クライアントが切断する。

1回のセッションは 45 秒でタイムアウトする。

## 3. メッセージ

```json
{"ver":1,"id":"<uuid>","type":0,"parentId":null,"authorId":"<16 hex>","nick":"...","body":"...","createdAt":1760000000,"sig":"","hops":3}
```

受信時の検証（`MessageRules.normalizeIncoming`）:

- `ver` が 1〜対応版でない → 破棄（未知の版は忠実に中継できないため）
- `id`/`parentId` は UUID、`authorId` は16桁の16進数（小文字に正規化）
- `type=0` なら `parentId` は null に、`type=1` なら `parentId` 必須
- `nick` ≤ 20文字、制御文字なし / `body` 1〜140文字（コードポイント）・600バイト以内、改行以外の制御文字なし
- `createdAt` が受信時刻 + 10分より未来なら受信時刻に置き換える
- `hops` は +1 して保存

署名（将来）: `MessageRules.signingPayload` が `ver, id, type, parentId, authorId, nick, body, createdAt` を `U+001F` で連結した UTF-8 バイト列を返す。`hops` と `sig` は対象外。

## 4. ack

```json
{"ver":1,"ackId":"<uuid>","messageId":"<uuid>","receiverId":"<16 hex>","ackedAt":1760000000}
```

- `ackId = UUIDv3("<messageId>:<receiverId>")`。同じ人の ack は常に同じ ID になり、データ全削除後に再受信しても重複しない。
- `(messageId, receiverId)` で一意。1投稿あたり 1000 件を超えた ack は無視する。
- `ackedAt` が 7 日以内のものを中継する。

## 5. 接続ポリシー

- 初対面: token の小さい側が接続する。30秒たっても相手から来なければ大きい側も接続する。
- 受信専用端末（token なし）は常に自分から接続する。
- 2回目以降: 自分の手元の内容が変わっていれば 20 秒後から、変わっていなければ 10 分ごとに再同期。
- 失敗したら 5秒 → 10秒 → … 最大5分のバックオフ。
- 「近くに○人」= 直近60秒に見えた token の数（＋接続してきた受信専用端末）。

## 6. 将来の拡張

- `ver: 2` でバイナリ形式（CBOR 等）に移行できるよう、すべてのフレームとメッセージに `ver` を持たせている。
- アドバタイズの flags で短文機能を追加できる。
- iOS は GATT 中心で対応可能（アドバタイズの Service Data 制約のため、token は GATT 経由で渡す形にする想定）。
