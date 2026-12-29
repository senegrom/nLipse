# nLipse

nLipse draws curves with several focal points, and lets you move the points. It is a program for Windows, written in [Blood](https://blood-lang.org).

![The window with five foci and their curves](nlipse.png)

**Download** `nlipse-windows-x86_64.zip` from the [latest release](https://github.com/senegrom/nLipse/releases/latest), unpack it, and start `nlipse.exe`. It is one
file and needs nothing but a 64-bit Windows 10 or 11. It is not signed, so Windows asks before the first start: "More info", then "Run anyway". How it is used is
written in its panel. It also writes PNG and SVG files, and keeps its last plot.

Up to version 0.12.40 nLipse was a Java program for every system. That version is under the tag [`archive/java`](https://github.com/senegrom/nLipse/tree/archive/java).
This one reads its setup files and its last plot.

## The curves

A curve joins all places where a value is the same. The value comes from the distances `dᵢ` to the foci and their weights `wᵢ`; `zᵢ` is `|wᵢ|dᵢ`.

| | |
|---|---|
| n-Ellipse | `Σ wᵢdᵢ` |
| Cassini family | `∏ dᵢ ^ wᵢ` |
| n-Hyperbola | the mean of `\|wᵢdᵢ − wⱼdⱼ\|` over all pairs |
| Nearest-focus envelope | `min zᵢ` |
| Farthest-focus envelope | `max zᵢ` |
| Quadratic n-Ellipse | `√Σ zᵢ²` |
| Weighted-distance range | `max zᵢ − min zᵢ` |
| Inverse-distance potential | `Σ wᵢ / dᵢ` |
| Generalised power mean | `(mean zᵢᵖ)¹⁄ᵖ`, also for `p` = 0, ∞ and −∞ |
| Median weighted distance | the median of `zᵢ` |
| Smooth nearest-focus envelope | `−τ ln(mean exp(−zᵢ/τ))` |
| Smooth farthest-focus envelope | `τ ln(mean exp(zᵢ/τ))` |
| Gaussian radial-basis field | `Σ wᵢ exp(−dᵢ² / (2σ²))` |

## The code

- `plots`: the mathematics, the pictures, the rules for levels and views, and the files. It knows no window.
- `window`: the program itself. `state` has what the window shows and what the mouse, the keys and the controls do to it, `view` draws it, `work` computes the
  pictures in a second thread, `main` has the loop and the files, and `windows` what only Windows itself can do.
- `reference`: tables of what the Java version computed, the Java programs that made them, and `three.svg`, a small plot of our own.

To build it, go to this folder with Blood 0.0.25, Clang 16 or newer, and Microsoft's Build Tools for C++ with a Windows SDK:

    blood pkg fetch
    blood build --release nlipse_window.main -o nlipse.exe
    blood test

After a change in `rough`, `fine` or `pairs`, 300 random runs in place of 8:

    blood test plots/field_tests.blood --release --seeds 1000:300

The last plot is kept in `%APPDATA%\nLipse\session.properties`.

## How a value is computed

The value under the mouse is rounded correctly to a double, or to all the digits that are shown. The values of a picture are right to 24 binary digits
and have the right sign; of those below 1e-300 only the sign counts. Three steps lead there, and each is only taken where the one before does not suffice:

1. `rough`: in doubles, with a bound of the error. That does nearly every place, in 20 to 140 nanoseconds with three foci,
   and in up to 370 with twelve (`frames`).
2. `fine`: the five families whose terms can cancel, in pairs of doubles (`pairs`), with some 106 binary digits.
3. `exact_fields` and `powers`: exact numbers (`exact`), sums of square roots (`roots`) and numbers in balls that hold their error (`balls`).

`field` puts them together, `picture` has the values of a picture and their range, `curves` traces the levels, `plot` is the finished plot with its legend,
`drawing` makes pixels of it and `svg` a vector file. `leveling` and `sight` have the rules for which levels and which part of the plane are shown,
`numbers` how numbers are written and read, `families` what is said about each family, and `setup` the files.

## How it is proven

It was held against the Java version. [REFERENCE.md](REFERENCE.md) says what can be compared, and what only looks odd there.

- The exact values are the same as Java's in every bit, in 81,496 places (`against`, with `reference/fields.txt` and a larger table made the same way).
- The values of pictures are right in 164 million places of 8,600 pictures and 13,000 small fields. Java disagrees in 22 of them, and is wrong there
  (the sign of a zero in very narrow bell curves).
- The bounds of the errors were attacked by independent searches in well over a billion places. What was found is repaired and has a test.
- 2,600 scenes have the range, the levels, the shades and the 412,181 pieces of curves that Java's have (`against_curves`, with `reference/curves.txt` and a
  larger table). Two shades differ by one step, where the value lies exactly between two.
- Forty setups saved by the Java version are read here to the last bit, and the Java version reads all forty that are saved here (`reference/setups.txt`).

The tables were made with JDK 25 from the sources of the Java version, here in the folder `JAVA`, for instance:

    javac -d OUT -sourcepath JAVA/src/main/java reference/java/nlipse/render/Curves.java
    java -cp OUT nlipse.render.Curves reference/curves.txt 78 20 15

On Windows the lines of a new table end with CR LF. Apart from that it is the same.

Three more programs are there to look at things: `nlipse.frames` and `nlipse.snapshot` measure times, `nlipse_window.photo` takes a picture of the window
without opening one. Each says at its top how it is started. `try.ps1` starts the packed program on GitHub's machines, before a release.

## What is different from the Java version

- There is no dialog before the window. The levels and the edges of the view can be typed in the window itself, and the last plot is there at once.
  "New plot" leads back to the first one, and "Remove others" leaves only the selected focus.
- "Undo" or Ctrl+Z takes back one change of the foci or the family after the other, also "New plot" and a setup that was opened, and Ctrl+Y brings it back. Levels, view and colours that were set meanwhile stay as they are. The Java version forgets what was there.
- Pictures are always complete. The Java version draws coarse ones while something moves, and marks some as limited in precision; here nothing is.
- Curves are always smooth, so there is no switch for it. Setup files keep Java's switch turned on.
- With a constant ratio between the levels, the sliders work in ratios too.
- Ten steps of an arrow key from 0 give 1, and not 0.9999999999999999.
- A number that is refused does not hold up anything else.
- The explanations of the families are shorter, in plain words.
- The list of levels is a part of the window, so it stays in its place while the plane is moved. PNG files have it with drawn letters. It is
  complete up to 20 levels, not only up to 12.
- Views end at 1e100, and zooming out ends at 1e20. Beyond that there is nothing to see, and pictures would take seconds.
- A press on a slider beside the middle of its knob moves the knob there. That is a fault of Blood's window package, reported as
  [#9842](https://github.com/anomalyco/blood/issues/9842).

The licence is AGPL-3.0.
