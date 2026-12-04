# Local session-lifecycle corrections

Upstream project: https://github.com/RetroAchievements/rcheevos

License remains MIT; see `LICENSE`. Original attribution is unchanged. These are local changes, not a claim of upstream acceptance.

Reference snapshot: public repository commit `7741a542dd5e8d0f6e38e0fe8d422353b12ea01a`, file `third_party/rcheevos/src/rc_client.c`, original Git blob `7a7399580ebe48fd92b84d3a198f51b6675a23fd`. The upstream commit for that vendored snapshot is not recorded here; the blob identifies the exact source used.

Changes in `src/rc_client.c`:

- Achievement requests retain their own copy of the game hash, because the reply can arrive after the game is unloaded.
- A late award response updates mastery only for a matching game that is still loaded. The response is not converted into a new achievement or a successful local notification.
- Pending mastery events use the game being drained, rather than dereferencing `client->game`, which is already null during unload.

The Brum wrapper separately serializes client operations and keeps a retired client alive, without host userdata, until outstanding transport replies can release their official request context. No additional emulated frame, synthetic unlock, external request or RAM mutation is introduced.

`include/rc_client.h` and `src/rc_client.c` also provide the explicitly local `brum_rc_client_response_is_retryable` helper. It delegates to the unchanged upstream retry decision. The host uses it with the official response parser to retain each award's original session across retries and remove request metadata only when the vendor finishes that request. This is a Brum fork extension, not an upstream API claim; existing API signatures and structure layouts are unchanged.

Regression evidence is produced by `shared/brum-core/run_ra_tests.ps1`: the original lock ordering is tested with the fixed baseline snapshot and a bounded child-process timeout. The corrected target tests real rcheevos callbacks, late replies, concurrent unload/destruction, callback reentry, callback exceptions and duplicate transport completions. Builds are local; device gameplay and independent review remain separate requirements.
