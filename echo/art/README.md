The pictures here are cut by `build.py` from the three source images, which are the project
owner's own artwork (four-frame animations: `source-title.gif`, `source-avatars.gif`,
`source-chat.gif`).

`patrick-hand-latin.woff2` is Patrick Hand by Patrick Wagesreiter, the Latin subset as served by
Google Fonts, under the SIL Open Font License 1.1 (https://openfontlicense.org).

`build.py --cut` also writes the app's copies: the title strip and title art as four separate
frames each, and the launcher's cat, into `android/app/src/main/res/drawable-nodpi/`. The app's
`res/font/patrick_hand.ttf` is the same Patrick Hand, same licence.

`boogaloo.ttf` is Boogaloo by John Vargas Beltrán, under the SIL Open Font License 1.1. `build.py`
uses it to letter the product's name and tagline into the title art and the title strip, in place
of the earlier name drawn in the source images.
