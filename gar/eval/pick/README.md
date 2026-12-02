# Pick-one eval: website step repair and shortcut pick

Can the on-device model choose one item from a short list, or say none? Two jobs:

- `web.json`: 20 page snapshots (time clock with three redesigns, bank login/menu, cookie
  banners, store cart/checkout, settings, pharmacy, utility, school portal) and 76 goals, 20 of
  them with no right element.
- `shortcuts.json`: one phone's 38 app shortcuts (FordPass, Duolingo, Play Store, Brave, ...)
  and 64 spoken phrases, 19 with no right shortcut. Every case sees the whole list.

Cases alternate dev/test in file order. Prompt shapes and thresholds were chosen on dev only;
test was run once with them.

    gar/eval/pick/run-pick.py ~/.cache/gar/models/Qwen3-0.6B-Q4_K_M.gguf --split dev --mode label,verify
    gar/eval/pick/run-pick.py <model> --split test --job web --mode verify --threshold 0.93

The script starts one llama-server, stops it on exit, and writes per-case JSON to `build/`.

## Results, 2026-12-02 (Mac, 4 threads; phone is roughly 1.5 s per call)

Qwen3-0.6B Q4_K_M, output constrained by GBNF:

| job / prompt | split | right picks | wrong item | "none" when it should pick | correct none | false picks on none-cases | median latency |
|---|---|---|---|---|---|---|---|
| web / index (0 = none) | dev | 3/34 | 2 | 29 | 3/4 | 1 | 0.4 s |
| web / label (copy the text, or none) | dev | 13/34 | 2 | 19 | 4/4 | 0 | 0.4 s |
| web / label | test | 12/22 | 0 | 10 | 15/16 | 1 | 0.3 s |
| web / verify (forced pick, then P(yes) >= 0.93) | dev | 29/34 forced, see note | 5 | 0* | 0/4* | 4* | 0.5 s |
| web / verify @0.93 | test | 19/22 | 0 | 3 | 8/16 | 8 | 0.5 s |
| shortcuts / index | dev | 14/22 | 7 | 1 | 2/10 | 8 | 0.8 s |
| shortcuts / label | dev | 17/22 | 2 | 3 | 3/10 | 7 | 0.7 s |
| shortcuts / label | test | 17/23 | 3 | 3 | 4/9 | 5 | 0.7 s |
| shortcuts / verify @0.85 | test | 17/23 | 3 | 3 | 3/9 | 6 | 0.8 s |

\* dev verify row is the forced pick before a threshold was set (threshold 0).

FunctionGemma 270M (it, q8_0): unusable for both. Web at best 4/56 right picks; shortcuts 2/45;
its verifier says no to everything.

## Findings

- The 0.6B ranks well when forced to pick: on web it picks the right element for about 85-88% of
  goals that have one, including redesigns ("Clock In" -> "Start shift", "Begin work day" inside
  a "More actions" menu, "Sign On" -> "Continue").
- It can't tell when nothing fits. Offering "none" as a choice makes it say none to half the
  answerable goals; a yes/no check of its own pick says yes to nearly everything (P(yes) of wrong
  picks 0.88-0.98, same as right ones). On test, 8 of 16 no-answer goals still got a pick, e.g.
  "choose Clock In" on an already-clocked-in page -> "Start break", "apply the promo code" ->
  "Street address".
- Index output is worse than copying the label: with numbers the model fixates on 0/none (web) or
  on wrong numbers (shortcuts).
- Shortcuts are harder: same-app confusions ("practice my spanish" -> Practice speaking,
  "check my email" -> Gmail Compose, "order food delivery" -> Starbucks Order) and lookalikes
  out of scope ("lock the front door" -> FordPass Lock, "call mom" -> WhatsApp Mom). About 65%
  overall on held-out, 5-6 false picks out of 9 none-cases.

## So

- Web repair: the 0.6B is good enough as the picker, not as the judge. Ship a forced label pick
  (GBNF alternation of the element texts) and decide "it worked" outside the model: check that
  the page then shows what the recording showed after that step (next element present, URL,
  heading). If it doesn't, undo/stop and ask, or use the bigger-model setting.
- Shortcut pick: the 0.6B alone is not enough (too many false picks on a voice command that runs
  something). Match shortcuts with keywords/synonyms first (app name, verbs like
  start/lock/unlock), and use the model only to break a tie between a few candidates the matcher
  already found, or send it to the bigger model.
