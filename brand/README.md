# Brand

The logo is the owner's design redrawn as vector paths: a white capital A and a double-storey a with a
two-leaf sprig, on deep green (`#286851`).

| File | Use |
|---|---|
| `vocabsprig.svg` | master: the mark on its green square |
| `vocabsprig-foreground.svg` | white mark, transparent, placed as the launcher foreground; for dark backgrounds |
| `vocabsprig-mark.svg` | green mark, cropped; for light backgrounds |
| `feature-graphic.svg` | README banner and Google Play feature graphic; the wordmark is Inter (SIL OFL 1.1) converted to paths |

`python3 brand/export.py` rebuilds the two variants, the Android drawables and the Play PNG files in
`docs/store/images/` from these SVG files.
