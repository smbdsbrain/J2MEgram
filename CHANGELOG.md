# Changelog

## 1.7.0

### Added

- Open **MTProxy Provider** from the start or phone number screen to load a
  public or private proxy list. Choose a proxy or use **Find working** to try
  the entries in order. The list and selected route survive a restart. (#33)
- Operators can [host a provider](docs/mtproxy-provider.md) and issue private
  profiles. Official builds ship without a preset proxy or provider profile.

### Fixed

- HTTP connections use the selected Telegram data centre's IP address to
  avoid HTTP 302 redirects. Diagnostics shows the same endpoint. (#34, #36)
- If you close the app after entering a sign-in code, **Connect** can resume
  the pending two-step verification prompt. If the password prompt fails to
  load, **Connect** checks the saved session again. (#34, #36)

Thanks to @alexoley for testing on the Nokia 6303 classic and contributing
the original HTTP and two-step verification fixes.

### Known issue

- A Nokia Asha 501 signed in and loaded dialogs over HTTP. The same test
  recorded `CHANNEL_INVALID` errors and repeated disconnects during update
  sync. Recovery after the last disconnect remains unconfirmed.

## 1.6.1

### Changed

- Updated the Telegram API to layer 234 using the schema from Telegram Desktop 7.4.7.
- Adapted peer search and public and private community joins to the new API
  requests and responses.

### Testing

- Both production variants passed 32 MiB MicroEmulator smoke and two-account
  E2E, including slow-network reactions, folders, polls and private community
  joins.

## 1.6.0

### Added

- Bounded community administration: capability-driven chat info, participant
  paging, invitations, kick/ban/unban, join/leave, promote/demote, granular
  administrator rights and default group permissions.
- Invite-link and join-request management, including request-needed links,
  paged pending requests and single-user approve/reject flows.
- Forum topic administration: create, rename, close/reopen, pin/unpin,
  General-topic visibility and confirmed non-General history deletion.
- An account/environment-bound RMS dialog index with versioned CRC records,
  atomic replacement, bounded streaming queries, eviction and partial/exact
  generation tracking for offline custom folders.
- A reversible live community E2E harness covering the normal and minified
  packaged MIDlets while preserving the selected fixture's original state.

### Changed

- Custom folders now apply Telegram's include/exclude/pinned precedence,
  preserve explicit pin ordering, keep pin membership independent from
  explicit includes, and treat shared folders as explicit read-only lists.
- Dialog, participant, invite and topic invalidations are reconciled through
  the ordered update path, with dirty-index recovery when a live update cannot
  be represented exactly.
- Personal folders support create, edit, delete and reorder while cached
  offline folders remain read-only.

### Fixed

- `400 INVITE_REQUEST_SENT` is handled as successful request-needed invite
  submission instead of leaving a real pending request behind an error alert.

### Testing

- 68 desktop Java suites and 64 tooling tests cover wire shapes, rights
  round-trips, capability matrices, folder semantics, RMS corruption and
  bounded UI behaviour.
- Normal and minified production JARs passed CLDC/MIDP audits, 32 MiB packaged
  smoke and a reversible MicroEmulator community flow against a private forum.
  No new physical-device validation is claimed for these features.

## 1.5.0

### Added

- Personal dialog folders, explicit include/exclude/pinned peers, folder
  ordering, dialog pinning and main/archive management.
- Exact packaged normal/minified folder E2E with reversible server mutations.

### Changed

- Dialog paging and update reconciliation retain folder identity and pinned
  state across live refreshes and cached rows.

## 1.4.1

### Added

- Touchscreen navigation for every application Canvas used by the messenger.
  A short tap repeats the focused `FIRE` action, a live pixel-tracked drag moves
  lists/history or pans a photo while the finger is moving, and a long press
  opens a native action list for the touched chat, topic, message, poll answer,
  reaction or photo. D-pad/numeric handling is unchanged.

### Changed

- Live drag frames use non-blocking content-region repaint requests. MIDP can
  coalesce them and paint the newest finger position instead of synchronously
  rendering stale intermediate positions; chat viewport/paging callbacks stay
  deferred until release.

### Testing

- Deterministic pointer tests cover tap/hold/drag classification, suppression
  of activation after a swipe, live partial-pixel repaint before release,
  Canvas hit testing, message activation, picker selection, text scrolling,
  photo zoom and continued d-pad/FIRE behaviour.
- Basic tap, hold and swipe navigation was exercised on a Fly E190 Wi-Fi.
  Scrolling is functional there, though its vendor VM still renders live drags
  noticeably slower and less smoothly than desired.

## 1.4.0

### Added

- Incoming ordinary, multiple-choice, quiz and closed polls render inline and
  open into a keypad-driven radio/checkbox picker. `messages.sendVote` sends
  opaque option tokens, while `updateMessagePoll` supplies the authoritative
  choice, totals, quiz correctness and solution without a manual refresh.
- A two-session `tools/poll-e2e.ps1` scenario creates a uniquely marked poll in
  the prepared group, drives normal and minified packaged JARs through voting
  and an unsolicited revote, and retains screenshots plus the final test poll.

### Changed

- History cache v5 retains poll definitions, opaque answer tokens, choices,
  totals and quiz results. The reader accepts v1-v5; a downgrade may discard
  v5 history and fetch it again without touching auth, outbox or drafts.

### Testing

- Poll parsing, wire encoding, update sync, UI and cache coverage pass in the
  desktop suite. Normal and minified packaged JARs pass emulator smoke and the
  two-account live poll flow; voting was also verified on a Nokia E6-00.

## 1.3.0

### Changed

- The project and MIDlet suite are renamed from TelegramJ2ME to J2MEgram to
  comply with the [Telegram API Terms of Service](https://core.telegram.org/api/terms),
  which forbid the word "Telegram" in an app title. The JAD/manifest
  description becomes "Unofficial Telegram J2ME Client", release artifacts are
  now named `J2MEgram-<version>[-min]`, and the `initConnection` app_version
  shown in Telegram's "Active sessions" reads `J2MEgram <version>`.
- Because MIDlet suite identity is Name plus Vendor, a J2MEgram build installs
  alongside an existing TelegramJ2ME install instead of upgrading it in place:
  sign in again in the new install, then remove the old suite manually.
- The generated Telegram API schema now targets layer 225, pinned to the final
  official Telegram Desktop layer-225 TL commit and converted to JSON offline.
  The public JSON endpoint's exact older hash is monitored without allowing an
  unknown schema change to pass.
- Exact packaged E2E accepts current semantic-version artifact names. The live
  forum gate deletes and verifies both probe messages even after a failed run.

### Testing

- Live production config, dialogs, reactions and forum flows pass at layer 225.
  Normal and minified packaged JARs also pass the two-account flow under both
  ordinary and fragmented slow-network transport, with server cleanup
  confirmed after every run.

## 1.2.0

### Added

- Incoming message formatting (issue #18): bold, italic, underline,
  strikethrough, inline code, preformatted blocks and block quotes are laid
  out with bounded MIDP fonts while preserving UTF-16 and emoji boundaries.
- Lightweight spoilers use a static dotted bitmap mask with no animation or
  timer. A focused concealed message exposes a `Reveal spoiler` command, and
  revealing it changes paint state without reflowing the transcript.
- A live `forumspoiler` emulator scenario covers a spoiler containing an emoji
  and a link in a real forum topic, including the dialog list, topic list,
  concealed transcript, reveal action and post-reveal link action.

### Changed

- Visual entities may overlap each other and actionable entities; styles are
  combined, while only invalid UTF-16 ranges and exact duplicates are dropped.
  Entity retention remains bounded and fails closed by concealing the whole
  message if its spoiler count exceeds the cap.
- Links, mentions, email addresses and phone numbers overlapping a concealed
  spoiler are unavailable until the message is revealed.
- Dialog and topic previews, full-text views, replies, forwards and search
  representations redact concealed ranges before clipping or caching them.

### Fixed

- Spoiler text no longer leaks through the dialog list or forum topic list.
  Verified in a real topic and in the chat list on a physical Nokia E6-00.

### Compatibility notes

- Dialog cache is v3. Older v1/v2 dialog records stored only flattened preview
  text and are deliberately discarded because their missing entities make old
  spoiler previews impossible to conceal safely; dialogs are fetched again.
  History, auth keys, outbox, drafts and update cursors are unchanged.
- Formatting is incoming-only. LaTeX, custom emoji, animated spoiler particles,
  collapsed block quotes and formatted-message composition remain out of scope.

## 1.1.0

### Added

- Forum supergroups open as a topic list (issue #17): a bounded, windowed
  topic screen between the chat list and the transcript, per-topic history
  via `messages.getReplies`, sends that write `top_msg_id`, per-topic read
  cursors via `messages.readDiscussion`, unread badges, closed/hidden
  markers, live row updates, and in-topic message search.
- Channel comments: posts show their comment count, a `Comments` action opens
  the linked discussion thread, and replies can be sent into it.
- The open transcript's identity is `(peer, thread)` end to end: staleness
  guards, read marks, the acknowledgement queue, local read reconciliation,
  the composer, drafts, and the outbox all carry the thread beside the peer.
- Live per-thread read sync from other devices
  (`updateReadChannelDiscussionInbox`), and channel pts seeding from thread
  responses so discussion groups outside the dialog window do not loop on
  snapshot recovery.
- A `forum` live scenario (`./tools/live.ps1 forum`) driving the whole
  feature end to end against a prepared account.

### Changed

- Outbox records are v3 (the thread survives a power cut before the first
  send; `random_id` is still never regenerated), drafts are envelope v2
  (keyed by peer and thread), history cache is v4 (keyed by peer and thread,
  carrying the reply-header thread facts), and the dialog cache is v2
  (carrying the forum flag so an offline forum opens as its topic list).
  Every legacy format is still read as thread 0.
- The navigation stack floor is five screens: chat list, topic list,
  transcript, photo, over the root.

### Fixed

- Sending a reply in a forum no longer lands outside every topic: the topic
  root travels in `inputReplyToMessage.top_msg_id`.
- Plain topic messages no longer carry a "Reply to" caption naming the
  topic's root service message; the caption stays on real replies. Verified
  on a physical Nokia E6-00.

### Compatibility notes

- Downgrading discards history-cache v4 and dialog-cache v2 records; they are
  refetched. Auth keys, outbox, drafts, and update cursors are unaffected.
- Topic management (create/close/pin) is out of scope; forwarding into a
  forum lands in General.

## 1.0.1

### Added

- Live foreground updates for open chats and the dialog list, backed by
  `updates.getDifference` recovery and a 30-second safety audit.
- Compact `online/live`, degraded retry, and `+N new` status indicators that
  preserve the reader's viewport and current dialog selection.
- Update diagnostics with the last delivery source, update age, next retry or
  audit, and bounded queue size.

### Fixed

- A temporary common or channel recovery failure no longer silently disables
  the MTProto push loop; retries are isolated and use bounded backoff.
- Optimised builds no longer let ProGuard synthesize CLDC-incompatible
  `Integer.valueOf(int)` and `Long.valueOf(long)` calls. The packaged class tree
  is now API-checked after optimisation as well as before it.

### Verified

- Foreground live delivery, dialog updates, pause/resume catch-up, and recovery
  from degraded state on a physical Nokia E6-00.
- The CLDC incompatibility was reproduced from a physical Nokia C3-00 failure;
  the corrected packaged class tree passes the post-optimisation API gate.

## 1.0.0-rc1

Release candidate; not tagged or published until the Nokia C3-00 upgrade run.

### Added

- Bounded in-chat server-side message search with paged results and
  history-around opening.
- Full-message text view and bounded parsing/detection of URL, text URL,
  username, mention-name, phone, and email entities.
- Bounded URL, email, phone, and username entities are also attached to new
  and edited outgoing text so Telegram preserves the same safe actions.
- Confirmed, validated external actions with explicit platform-launch outcomes.
- Editing of eligible own outgoing text, live edit updates, an `edited` label,
  and history-cache v3.
- Deterministic 1.0 failure matrix, stability gate, and evidence template.

### Changed

- History cache reads v1/v2/v3 and writes v3; dialog cache remains v1.
- Release metadata is `MIDlet-Version: 1.0.0` while preserving the existing
  production suite name and vendor for an in-place 0.8.1 upgrade.
- Public-looking `TelegramJ2ME-*` builds refuse embedded development report or
  proxy secrets.

### Compatibility notes

- Downgrading to 0.8.1 may discard history cache v3.
- Telegram's live config reports layer 225 while the pinned public JSON schema
  remains layer 223; the client intentionally continues to advertise 223.
- New emulator and Nokia C3-00 rows remain `NOT RUN` until their exact RC gates
  complete.

## 0.8.1

Baseline production release for the 1.0 upgrade path. See the Git history and
GitHub release notes for earlier changes.
