# Roadmap

## Next

1. **Updater follow-ups on the device**: the automatic check after 24 hours, and the first real update from a published release to the next one.
2. **Separate device check of the deck functions** (released with 0.4.0, lab-tested): deck takeover, missing cards, locks during duels, in the deck editor, in the shop and while saving.
3. Obtainium: confirm that update detection works with the release tags and APK names.
4. Run the manual unsigned APK workflow once to confirm the public source builds on GitHub runners.

## Open questions (need evidence first)

- **Unlock all partners**: no independent unlock flag found; needs a copy of a later save with a chosen partner to compare before and after the partner event.
- **More boosters**: 22 of 48 packs stay "sold out" by the shop's own chapter rules; would need a patch of the shop code, not of the save.
- **Automatic save backups**: the emulator now knows when no save is being written; restoring over a running game is not proven safe yet.

## Not planned

- Distributing any game data (ISOs, card images, card texts, saves).
- 120 FPS or frame interpolation.
- A deck builder inside the companion (the game's own deck editor stays the place for that).
- Revealing hidden information of the opponent during a duel.
