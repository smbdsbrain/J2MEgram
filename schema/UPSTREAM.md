# Telegram TL schema

The API schema is pinned from Telegram Desktop's official TL source and
converted to JSON locally. The MTProto schema remains a verbatim copy of
Telegram's public JSON endpoint. Ordinary builds use only these committed files.

| | `api.json` | `mtproto.json` |
|---|---|---|
| Source | derived from committed `api.tl` by `tools/import-tl-schema.py` | https://core.telegram.org/schema/mtproto-json |
| Retrieved | 2026-11-30 | 2026-07-27 |
| SHA-256 | `9adf4ee112ee6661423344e0343e130ca615ec7a272d7f3b0bf71d53e47b261b` | `0d01d96b7df87fe76ea6d034380644ce138e8ba092d4ad2a00e041ff89509b59` |
| Contents | 1757 constructors, 878 methods | 38 constructors, 10 methods |

Pinned API TL commit: `cfcbbde709c87f4043b2cd12c4a758b592bb801e`

Pinned API TL SHA-256: `4f9282f98a5c4044abcbec290143e62ba744a0dcb48b2f5d2f37f7af15b7d454`

Pinned API TL contents: 1757 constructors, 878 methods

Known lagging API config layer: `225`

Known lagging API endpoint SHA-256: `41184a3013dc6494beced0b5e033fa5bf43a149047dca362b9af51606254f46e`

The verbatim source is
[`Telegram/SourceFiles/mtproto/scheme/api.tl`](https://github.com/telegramdesktop/tdesktop/blob/cfcbbde709c87f4043b2cd12c4a758b592bb801e/Telegram/SourceFiles/mtproto/scheme/api.tl)
as shipped in [Telegram Desktop 7.4.7](https://github.com/telegramdesktop/tdesktop/releases/tag/v7.4.7).

## Layer 234

The drift check verifies that the `// LAYER 234` source marker matches
`Layer.LAYER`. `tools/generate-tl.py` copies the layer into `Api.LAYER`.
On 2026-11-30 the public API config reported layer 225 and `/schema/json`
returned the hash above. [Public API config](https://core.telegram.org/api/config.json)

## Re-verifying

All ordinary checks are offline:

```powershell
python tools/import-tl-schema.py --check schema/api.tl schema/api.json
python tools/check-schema-drift.py
python tools/verify-tl-ids.py
```

`tools/check-schema-drift.py --online` additionally asks Telegram's official
`config.json`, API JSON and MTProto JSON endpoints. It accepts the pinned layer
and API hash or the exact documented pair of public config layer and API hash.
Changes to that pair or the MTProto schema are reported as drift.

The monitor exits `0` when the pin is internally consistent and current, `10`
on drift, `20` when upstream could not be reached, `30` for an unreadable
response and `40` when the repository disagrees with its provenance record.
The online check runs only in `.github/workflows/schema-drift.yml`; it never
rewrites protocol files.

## Layer-234 validation

On 2026-11-30 the normal production candidate was 753213 bytes and the minified
candidate was 528236 bytes. Both passed the CLDC audit and packaged MicroEmulator
smoke at 32 MiB. Production DC checks covered config, saved sessions, dialogs,
reaction policies and forum topics. Both packaged variants passed normal and
slow-network two-account messaging, plus folders, polls and private community
administration. Test messages and polls were deleted, and the community fixture's
membership and temporary invite links were verified after cleanup.

## Layer-225 validation

On 2026-08-20 the production normal JAR was 583026 bytes, 191 bytes above the
layer-223 baseline; the minified JAR was 415208 bytes, 178 bytes above its
baseline. Both passed the 32 MiB packaged smoke test, CLDC audit, production
config/dialogs/reactions/forum checks, ordinary two-account packaged E2E and
the fragmented slow-network variant. Every remote probe cleanup was confirmed.

## Upgrading the layer

A layer upgrade is reviewed rather than fetched by a build:

1. Compare the official public `config.json` with the current stable Telegram
   Desktop schema.
2. Pin the official Telegram Desktop schema commit and verify its full commit
   id, TL marker and SHA-256.
3. Convert the committed TL file to JSON offline and update this record and
   `Layer.java` together.
4. Regenerate, verify hand-written TL ids, run the complete test/build/audit
   gate, measure both JAR variants and run production live/e2e scenarios.

## What is generated from this

`tools/generate-tl.py` reads `api.json`, `mtproto.json` and
`config/tl-whitelist.txt`, then emits `generated/tg/api/{Api,TlSchema}.java`.
The whitelist currently exposes 70 methods and pulls 1052 of the 1793 unique
constructors into the transitive closure. Generated field constants protect
the application from field-index shifts in constructors such as `user`,
`message`, `dialog`, `forumTopic` and `userFull`.

`tools/verify-tl-ids.py` separately checks the hand-written MTProto constructor
ids in `src/tg/tl/Tl.java`; application-layer ids remain generated.
