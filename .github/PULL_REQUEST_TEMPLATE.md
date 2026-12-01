## Summary

<!-- One or two sentences: what does this PR change and why. -->

## Type of change

- [ ] Bug fix (broken behaviour, crash, wrong API usage)
- [ ] Refactor / cleanup (no behaviour change)
- [ ] Documentation / repository tooling
- [ ] Feature (new or restored behaviour)

## Affected areas

<!-- e.g. entity/verity, event/ModEvents, AI tools, mixins, datapack, build scripts -->

## How it was tested

<!--
Required for behaviour changes. State the exact setup, e.g.
"gradlew build + runServer, spawned Verity, opened the box, waited 5 days,
killed the demon" and paste the relevant log lines.
-->

- [ ] `./gradlew build` passes
- [ ] `./gradlew runServer` boots without errors
- [ ] Exercised the changed behaviour in-game (describe above)

## Porting checklist

- [ ] No leftover `1.12.2` / `1.20.1` API usage (old registry names, `f_`/`m_` members, `isClientSide` field, etc.)
- [ ] Client-only code is behind `Dist.CLIENT` / only touched on the client
- [ ] Server-side code never reads a CLIENT config value
- [ ] No `System.out` / `printStackTrace` left behind
- [ ] New/changed public behaviour is documented with a comment or README line

## Legal

- [ ] I have the right to submit this code and understand this repository is
      **All Rights Reserved** — no compiled artifact will be redistributed.
