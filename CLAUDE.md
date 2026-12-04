# Garble: Aaron's standing decisions

Read this before changing any skill. These are settled; do not reopen them.

## Clocking in (work_clock skill)

- "Clock in" alone clocks in as **Unallocated**, right away. No question first, no "are you sure",
  no list of choices.
- Only add what Aaron says on top: "clock me in as driver, 600" sends Driver and 600. If he
  says nothing more, send nothing more.
- Do not remember past clock-ins and reuse them, and do not use Paylocity's own defaults.
- Clocking out also just happens, with no question.
- The one time Garble may ask: what he said fits several options equally ("dispatcher" when
  there are two dispatcher roles). Then the bare answer ("car") clocks him in.

Code: `app/src/main/kotlin/org/stypox/dicio/skills/work_clock/WorkClockChoice.kt`.
