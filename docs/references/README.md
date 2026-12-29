# Game design references

The [Active Kids design guide](../../GAME_DESIGN.md) uses David Norman’s
[Game Mechanic Mixer](https://davidnorman.dev/game-mixer/). His [Markdown edition](https://davidnorman.dev/game-mixer/mechanics.md)
contains 500 cards in ten families and 250 proposed prototypes. Norman credits
James West Jr.’s [Game Mechanic Compendium](https://compendium.tallmove.com/)
under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Norman contributed
the selection, grouping, revised descriptions, questions and pairings with AI assistance.

| Card | Active Kids adaptation | Regression test |
| --- | --- | --- |
| [069 · Draft to pass](https://davidnorman.dev/game-mixer/?card=069) | In a footrace or flight, follow one rival and move out of their wake for a burst. | `GameMechanicsTest.onlyASideStepByTheFollowerReleasesTheBurst` |
| [109 · Call and response](https://davidnorman.dev/game-mixer/?card=109) | Magic Piano plays a phrase before the player repeats its lanes. | `GameMechanicsTest.aChildListeningToTheDemonstrationCannotMissNotes` |
| [174 · Chain reactions](https://davidnorman.dev/game-mixer/?card=174) | Fruit Punch extends a combo to nearby ordinary fruit after resolving both players’ real hits. | `GameMechanicsTest.aComboReachesTwoExtraFruitWithoutDetonatingTheCloserBomb` |

## Local reference

The unmodified snapshot from 2026-12-29 lives at `docs/references/mechanics.md`.
The repository links to Norman’s edition and keeps the full download local.
To retrieve the same edition from the project root, run the following commands.
The checksum will fail if the upstream edition has changed.

```sh
curl -fSL https://davidnorman.dev/game-mixer/mechanics.md -o docs/references/mechanics.md
echo '4dcea139e68adc7ef3a1f7205b48d83ff5c866daa974525c7c454ade8f103a24  docs/references/mechanics.md' | shasum -a 256 -c -
```
