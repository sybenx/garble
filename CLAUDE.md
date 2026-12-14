# Garble: Aaron's standing decisions

Read this before changing any skill. These are settled; do not reopen them.

## Clocking in (work_clock skill)

- "Clock in" alone clocks in as **Unallocated** (role) and **Flex** (code), right away. No
  question first, no "are you sure", no list of choices.
- Aaron does not know the codes by heart: never ask him for one. Flex is always the code
  unless he names another.
- Only what he says on top replaces those: "clock me in as driver" sends Driver (with Flex).
- Do not remember past clock-ins and reuse them, and do not use Paylocity's own defaults.
- Clocking in only works at work: the phone must be near the work place saved in Garble
  ("this is my work"). Otherwise Garble says why and does not clock in (`AtWorkCheck.kt`).
  Clocking out is never checked.
- That refusal has one button, "Clock in anyway" (or say it): it clocks in right away with no
  location check and no question, for that one clock-in only. It keeps the role he named.
- Clocking out also just happens, with no question.
- Paylocity sign-in: Aaron signs in once; after that Garble signs in by itself in the hidden
  browser. Never make a design that shows him the sign-in page on every clock-in.
- The one time Garble may ask: what he said fits several options equally ("dispatcher" when
  there are two dispatcher roles). Then the bare answer ("car") clocks him in.

Code: `app/src/main/kotlin/org/stypox/dicio/skills/work_clock/WorkClockChoice.kt`.
