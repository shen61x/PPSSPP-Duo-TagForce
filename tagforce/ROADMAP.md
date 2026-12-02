# Roadmap

## Next

1. **Device test of 0.3.2** on the AYN Thor (deck takeover, missing cards, locks during duel, deck editor, shop and saving). Release only after the maintainer's explicit approval.
2. Obtainium: confirm that update detection works with the release tags and APK names.
3. Run the manual unsigned APK workflow once to confirm the public source builds on GitHub runners.

## Open questions (need evidence first)

- **Unlock all partners**: no independent unlock flag found; needs a copy of a later save with a chosen partner to compare before and after the partner event.
- **More boosters**: 22 of 48 packs stay "sold out" by the shop's own chapter rules; would need a patch of the shop code, not of the save.
- **Automatic save backups**: the emulator now knows when no save is being written; restoring over a running game is not proven safe yet.

## Not planned

- Distributing any game data (ISOs, card images, card texts, saves).
- 120 FPS or frame interpolation.
- A deck builder inside the companion (the game's own deck editor stays the place for that).
- Revealing hidden information of the opponent during a duel.
