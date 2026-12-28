# What the Blood version is held against

The reference is the Java version 0.12.40, under the tag `archive/java`: 10,500 lines, of them 3,000 in nlipse.math, with 380 tests
without a window and 61 with one. Where the two disagree, one of them is wrong, so every disagreement is worth a look.

## Looks odd, is meant that way

nlipse.math:
- The sign of a zero is data. Contours of level 0 follow it: a negative sum too small for a double must be -0.0, an exact zero +0.0.
  Compare bits, never with ==, and print bits, not text.
- Ball (midpoint and radius) must always contain the true value. AdaptiveDecimal accepts a value only when the whole ball lies in one
  binary64 rounding cell; 34 digits, doubled up to 4096. That cap holds for the steps, never for the 24 guard digits.
- DecimalMath.exp returns 0 below 10^-(p+648); Ball.exp gives that 0 a radius.
- FocusSet.squaredRatioDifference works in quarters and multiplies by 16 (against overflow). RadialFields.relativeSum squares in two halves
  and adds up separately what kernels near 1 fall short of 1 (against cancellation).
- ExactBudget.unlimited() means a single value, limited(n) a picture. Their last digits may differ on purpose. An exact picture is
  limited(Long.MAX_VALUE).
- ExactFieldMath does not handle a field without active foci, nor a potential or Cassini product at the place of a focus: the fields answer
  that before they ask.

nlipse.render:
- MarchingSquares.steepCrossing must give both cells beside an edge the same place; keep the order of its operations.
- Samples are cached by lattice, by exact bit patterns. A new preview must not cancel the running one, or a drag shows nothing.

Levels: 14.5 to 45 always means "fit". Typed levels are spread anew over the values in the picture.

## What can be compared

- Bit for bit: everything ExactFieldMath returns. It is correctly rounded, so it does not depend on the implementation
  (ExactFieldMathDifferentialTest, against 700 digits). It is package-private: a program that calls it belongs in package nlipse.math.
- With a tolerance: the ordinary path. Java promises Math.exp, log, log1p, expm1, log10 and hypot only to about one unit in the last place.
  DistanceFieldsDifferentialTest shows tolerances that hold. Math.fma, sqrt, scalb, ulp and nextUp have to be exact.

## Known limits of the Java version, not copied

- Pictures of very wide Gaussians are marked "precision limited" although they are right. Where the differences cancel too, the first frame is
  noise from a width of about 1e8 or 1e4 on, until the exact picture replaces it.
- Means of subnormal weights are off by a few of the smallest doubles.
- Zoomed out by 36 wheel steps or more, a nodal line is 0.1 to 0.5 pixels off, in previews up to 2.
- WorldFieldCache would overflow at a pan offset of -2^63 pixels; no gesture gets there.
- The sign of a zero in pictures of very narrow bell curves is sometimes wrong, on lines where the two nearest foci cancel exactly: 22 of 164
  million places, in both directions. For instance GAUSSIAN with a width of 0.05 (3fa999999999999a) and the foci (1, 4, -1), (3, 4, -1), (0, 4, 1),
  (0, 0, 1), (1, 0, 0), at (0.5, 7): Java's picture has 0.0, right is -0.0, as the third nearest focus decides. It comes from
  RadialFields.GaussianField.relativeSum, whose comment knows of it. The port is right in all 22.

## Two sessions

The Java version saves its last plot as .nlipse-session.properties in the home folder. The Blood version has a file of its own, or the two would
overwrite each other's plot. It only reads the other one, at its first start.
