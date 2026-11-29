# Third-Party Notices

This project incorporates third-party visual assets under the following license:

## `nexu-io/opengame` Space Assets (`app/src/main/assets/meteor_shield/`)

- **Source repository**: <https://github.com/nexu-io/opengame>
- **License**: Apache License, Version 2.0 (<http://www.apache.org/licenses/LICENSE-2.0>)

### Included Files & Modifications

| Local Path | Upstream Source Path | Notes |
| --- | --- | --- |
| `app/src/main/assets/meteor_shield/meteor.webp` | `templates/games/comet-guard/assets/meteor.webp` | Unmodified |
| `app/src/main/assets/meteor_shield/station.webp` | `templates/games/comet-guard/assets/station.webp` | Unmodified |
| `app/src/main/assets/meteor_shield/nebula.webp` | `templates/games/comet-guard/assets/nebula.webp` | Unmodified |
| `app/src/main/assets/meteor_shield/interceptor.webp` | `templates/games/comet-guard/assets/interceptor.webp` | Unmodified |
| `app/src/main/assets/meteor_shield/crystal.webp` | `templates/games/starlight-bastion/assets/crystal.webp` | Modified (Apache-2.0 §4(b)): trimmed the bottom metallic turret pedestal and isolated stray pixels into a floating repair crystal sprite |

## Wikimedia Commons Horse-Riding Footage (`app/src/main/assets/horse_jump/`)

- **Source file**: [`File:Preliminary Cross Country at Stuart HT on Helmet Cam.webm`](https://commons.wikimedia.org/wiki/File:Preliminary_Cross_Country_at_Stuart_HT_on_Helmet_Cam.webm)
- **Creator**: Pete Landon
- **License**: Creative Commons Attribution 3.0 Unported (<https://creativecommons.org/licenses/by/3.0>)

### Included Files & Modifications

| Local Path | Upstream Source | Notes |
| --- | --- | --- |
| `app/src/main/assets/horse_jump/course_meadow.mp4` | `Preliminary_Cross_Country_at_Stuart_HT_on_Helmet_Cam.webm` | Modified (CC BY 3.0): trimmed to `0:08.5–5:26.5` (318.0s), cropped `768×520` at `(192, 92)` to remove the helmet brim while preserving wide horizon depth, scaled to `768×432` 24fps H.264 MP4 (`yuv420p`, `+faststart`), audio track removed |

