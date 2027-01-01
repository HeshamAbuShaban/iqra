# Contributing

The gate decides what is true here:

```bash
python3 engine/replay/run_checks.py     # must exit 0
python3 -m engine.replay.demo           # must finish the sample session
```

Non-negotiable rules, because they are why this repository exists:

1. **No fake data.** Unmeasured things stay SKIPs with a reason. A test that passes because its input
   was generated from its expected output teaches nothing.
2. **Synthetic data is labelled.** Any fixture says `SYNTHETIC` in its content and name.
3. **No accusation.** No event, field or string may imply the person was wrong or missed something.
   `SKIPPED` means "we did not hear it", never "you did not say it".
4. **One alphabet.** Text reaches the aligner only through `to_units()`.
5. **Thresholds are claims.** Changing `advance_score`, `consecutive`, `cooldown_windows` or
   `jump_dominance` requires a measurement or a stated reason. Reviewers will ask which.
6. **Audio and personal recordings never enter Git.**
