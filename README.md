# nLipse

nLipse is a Java Swing visualiser for implicit curves defined by weighted distances to multiple focus points.

## Curve families

For a point `(x, y)`, let `dᵢ` be its Euclidean distance from focus `i`, `wᵢ` that focus's weight, and `zᵢ = |wᵢ|dᵢ` for magnitude-based families. A zero weight disables a focus wherever `zᵢ` is used.

- **n-Ellipse:** `Σ wᵢdᵢ`, the signed weighted sum of focal distances.
- **Cassini family:** `∏ dᵢ ^ wᵢ`, accumulated in the logarithmic domain; negative weights form distance ratios.
- **n-Hyperbola:** the mean pairwise absolute difference between the signed values `wᵢdᵢ`.
- **Nearest-focus envelope:** `min zᵢ`, producing multiplicatively weighted Voronoi-style level sets.
- **Farthest-focus envelope:** `max zᵢ`.
- **Quadratic n-Ellipse:** `√Σzᵢ²`, the root-sum-square or L2 aggregate.
- **Weighted-distance range:** `max zᵢ − min zᵢ`, measuring the span of active focal distances.
- **Inverse-distance potential:** `Σ wᵢ/dᵢ`, with signed source and sink weights and genuine singularities at active foci. Shading, "Fit levels" and the sliders leave out the few extreme samples right beside such a pole (also those of a Cassini product with a negative weight); higher levels can be set in the setup dialog.
- **Generalised power mean:** `(mean zᵢᵖ)¹⁄ᵖ`. The parameter `p` may be any real `double`, including `0`, `+∞`, and `−∞`; `p=0` is the geometric mean, `p=1` the arithmetic mean, `p=2` the RMS distance, and `p=±∞` uses the exact envelope implementations.
- **Median weighted distance:** `median zᵢ`, with an overflow-safe average of the two central values for an even number of active foci.
- **Smooth nearest envelope:** `−τ ln(mean exp(−zᵢ/τ))` for finite `τ > 0`.
- **Smooth farthest envelope:** `τ ln(mean exp(zᵢ/τ))` for finite `τ > 0`.
- **Gaussian radial-basis field:** `Σ wᵢ exp(−dᵢ²/(2σ²))` for finite `σ > 0`; signed weights create peaks, wells, saddles, and nodal contours.

The levels of the Cassini family are spaced logarithmically by default, and "Log spacing" does so for any other family. Shading, "Fit levels" and the sliders then span the middle 98% of the positive values. A lower level of 0 or less has no place among such levels. In a field without negative values they start a little above its smallest value instead; in any other they stay evenly spaced, and the status line says so.

The magnitude-only envelope, quadratic, range, power-mean, median, and smooth-envelope families ignore weight signs. Weight signs remain meaningful for the n-ellipse, Cassini, n-hyperbola, inverse potential, and Gaussian families. Both the setup dialog and the right-hand control bar show the selected family's formula, geometric interpretation, weight semantics, parameter meaning, and current parameter value.

The parameter box accepts ordinary integer or decimal text. For the power mean it also accepts `inf`, `+inf`, `-inf`, `infinity`, `+∞`, and `−∞`. Press Enter or move focus away from the box to validate the value and refresh the right-hand explanation.

## Requirements

- JDK 25 or newer
- Maven 3.9 or newer

The build intentionally emits Java 25 bytecode and does not support older Java releases.

## Build and run

```bash
mvn verify
java -jar target/nlipse.jar
```

For the optimized JDK 25 launch path, first create a platform- and JDK-specific AOT cache and then run with compact object headers enabled:

```bash
./scripts/create-aot-cache.sh
./scripts/run-optimized.sh
```

PowerShell equivalents are available as `scripts/create-aot-cache.ps1` and `scripts/run-optimized.ps1`. The AOT cache and its metadata fingerprint are generated under `target/`. If the JVM makes no usable cache, `create-aot-cache` says so and fails. The optimized launchers automatically ignore the cache and warn when the application or JDK fingerprint has changed; recreate it after changing the operating system or CPU architecture.

## Controls

- Left-click empty plot space to add a focus.
- Left-drag a focus to move it.
- Right-click a focus, or select it and press Delete, to remove it.
- Middle-drag to pan.
- Use the mouse wheel to zoom around the cursor.
- Use the arrow keys to move the selected focus; hold Shift for fine movement.
- Edit focus coordinates and weights in the table.
- Edit the family parameter (`p`, `τ`, or `σ`) in the right-hand panel when enabled.

One unit is equally long in both directions, so a circle looks like one. The plot shows at least the region set in the setup dialog, and more where the window has room to spare.

The levels are spread between the lowest and the highest one asked for. If one of these lies beyond the values in view, it is drawn a little inside them, because at its smallest and largest value a field has points and no curves, and the others are spread anew. Without "Log spacing" a 0 stays where it is when the field comes close to it: it has no curve then, so 0 to 3 with four levels means 1, 2 and 3. Levels that miss the view altogether are replaced by fitted ones. What was asked for is kept, and returns as soon as a view reaches it.

Two kinds of levels in the setup dialog count as nobody's choice, and a fit replaces them for good. One is 14.5 to 45, which stands there at first and after another curve family was picked: it always means a fit. The other is the levels of the last session, if the plot was changed in the dialog and they miss it.

## Legend and export

The optional level legend (Display → "Level legend") lists the drawn contour levels with their colours in the top-right corner, highest level first; when more than twelve levels are drawn it shows an even subsample that always includes both endpoints. The numbers there, beside the sliders and at the cursor have as many digits as it takes to tell neighbouring levels apart. On a small canvas the row count is reduced automatically, and the legend is omitted rather than clipped if even one row cannot fit. Because the legend is part of the rendered image, PNG exports include it.

"Export PNG…" and "Export SVG…" capture a fresh full-quality, exact-arithmetic render from the committed controls and focus table at the current canvas size. Interactive renders retain a bounded precision-fallback allowance for responsiveness, but accepted exports use an unlimited allowance and are rejected if a render engine reports a precision-limited result. They run through the bounded background scheduler, so encoding never blocks Swing and later mouse movement cannot cancel an accepted export. A second simultaneous export is rejected instead of building an unbounded queue. PNG contains the complete raster image; SVG writes contour polylines, axes, focus and extrema markers, and the legend, while deliberately omitting the raster heatmap background. A setup, like the last session offered at the next start, holds the levels that were asked for and not only those in sight. Setup, PNG and SVG writes use a same-directory temporary file and replace the destination only after the complete output has been produced.

Editable coordinates, weights, viewport bounds and field levels use locale-independent round-trip decimal text, so opening and committing a cell does not silently discard valid `double` precision.

## Rendering architecture

Rendering runs on a bounded single-worker scheduler rather than Swing's event-dispatch thread. Interactive work is latest-wins. Drags, the wheel, held keys and a window that changes its size use coalesced previews, at most 25 a second, followed by a full-quality render; a preview that has started is finished and shown, so the plot follows a drag. Other changes are mostly rendered in full quality at once. Durable PNG/SVG exports share the same scheduler but are never superseded by later interaction. While middle-dragging, the last completed image is translated immediately; releasing the mouse starts the full-quality render. When the window is resized, that image stays in the middle until the next one is drawn.

Full-resolution field samples are cached in memory-bounded 32×32 world-space tiles. An integer-pixel pan retains a canonical lattice identity consisting of its origin, sample steps and integer indices, so overlapping samples are reused exactly and only newly exposed rows and columns are evaluated. Fractional pans and zooms create a new lattice. Exact viewport grids remain cached separately for fast redraws and coarse previews can be derived from a cached full grid without evaluating the field again.

Contours are extracted in one multi-level marching-squares pass. Ambiguous saddle cells use the bilinear asymptotic decider, with a centre sample only for an exact numerical tie. Where the field changes by more than a factor of 2 or its sign from one sample to the next, the samples on either side tell how it runs in between, so that a curve is smooth in a Gaussian seen from far away, too. Individual cell segments are stitched into continuous world-coordinate polylines and cached independently of background shading, anti-aliasing and focus selection. Marker-free raster layers are cached separately, so selection-only redraws do not resample the field or retrace contours. Coarse previews retain the existing bounded one-level refinement for small hidden loops; a full adaptive quadtree remains deliberately deferred until representative benchmarks justify its added complexity.

Render requests are rejected before allocation when their pixel count would exceed a conservative heap-derived budget: one thirty-second of the maximum heap, capped at sixty-four million pixels and never below the 2×2 minimum. This protects field, image and cache buffers from integer overflow and predictable out-of-memory failures while retaining ordinary 4K and 8K display sizes on appropriately sized heaps.

CPU-bound sampling uses a daemon pool of its own instead of Java's common pool. The default worker count is capped at 32 and can be overridden with `-Dnlipse.renderThreads=<count>`. The combined cache budget defaults to one-eighth of the maximum heap, bounded between 32 and 256 MiB, and can be overridden with `-Dnlipse.cacheMiB=<MiB>`.

The mathematical evaluators use compensated, scaled, logarithmic-domain or adaptive arbitrary-precision fallback arithmetic according to the family. Ordinary pixels stay on primitive `double` paths; the fallback starts at modest precision and increases it only until the bound of the error, which it carries along, leaves a single correctly rounded `double`. So ordinary-magnitude fallbacks settle near the initial precision instead of paying each family's worst case. Exact focus coordinates and weights are cached once per immutable field. Weighted norms and aggregates near binary64 underflow or overflow are resolved after the complete mathematical expression rather than after each component or term. Cassini products and general power means use logarithmic-domain accumulation, and normalization factors that become low-precision subnormals are detected before a large logarithm or distance can magnify their rounding. The harmonic mean has a scaled reciprocal-free special case, smooth envelopes retain both their zero- and infinite-temperature limits, the quadratic family uses overflow-resistant `hypot` accumulation, inverse potentials detect numerically ill-conditioned mixed-sign cancellation, Gaussian amplitudes resolve underflowed or coarsely rounded kernels before amplification, median selection avoids a full sort for larger focus sets, and larger n-hyperbola fields use a sorted O(n log n) formulation.

Interactive renders declare a per-field budget of exact evaluations: as many as the image's width and height add up to, but at least 4,096 and at most 65,536. Ill-conditioned samples normally form a curve and stay well inside that allowance, so cancellation is resolved wherever it would otherwise destroy a value. A degenerate configuration whose weighted distances are near-equal across the whole viewport — what a far-out zoom does to any focus arrangement — would otherwise evaluate every pixel exactly and take seconds; such renders spend the budget and keep the primitive result elsewhere, where the error stays bounded by the inputs' own rounding. The status line marks such a display as precision limited, its newly computed samples are not cached, and extrema-derived fit/clamp changes are deferred rather than committing approximate limits to the model. The displayed field extrema remain explicitly labelled approximate. A settled full render with a pending fit or clamp immediately schedules a cancellable unlimited exact retry; exports likewise require an exact render. Overflow, a primitive zero caused by underflow and non-finite intermediates ignore the budget. Gaussian sums in a picture are the exception: some 37 widths away from every focus, where the kernels underflow, the terms are added up relative to the nearest focus. What is too small for a `double` becomes a zero with the sign of the sum, which contours of level 0 follow, so that nodal lines run on straight and zooming far away from every focus stays interactive. Only where rounding leaves that sign in doubt, as with kernels so wide that even their differences cancel, such a sample spends the allowance as well. A finite magnitude near underflow or overflow whose final rounding is ambiguous may spend the same precision allowance; if that allowance is exhausted the frame is marked precision limited and kept out of exact state and caches. Cursor readouts, direct API use and exact exports are unlimited. A picture, an exported one too, makes do with as few as 18 good bits where a Cassini product or a far Gaussian sum has lost the others, for its contours and shades show no more; values asked for one at a time, like the cursor's, are resolved exactly there.

Viewport sampling, panning, zooming and inverse pixel mapping use overflow-safe scaled or fused arithmetic. Every finite ordered pair of viewport endpoints is accepted even when its span is larger than `Double.MAX_VALUE`; adjacent endpoints whose per-pixel step underflows still preserve both explicit edges, and strictly off-screen points remain off-screen after pixel rounding.

Every completed render also produces one immutable `RenderPackage` containing the snapshot, dimensions, deduplicated levels, colours, extrema and stitched contour geometry. Raster display, legends and SVG export consume that same package so they cannot combine state from different renders.

## Correctness and performance checks

The JUnit suite includes deterministic exponent-biased differential tests against independent high-precision or direct references. Seeds are fixed so a failure can be reproduced. They cover algebraic fields, inverse-potential cancellation, transcendental families, power-mean ordering and smooth-envelope bounds.

The separate Java 25 JMH harness measures ordinary batched ellipse, potential and Gaussian sampling, deliberately exceptional ellipse and potential evaluations, and end-to-end cold, cached and integer-pixel-pan rendering:

```bash
mvn -DskipTests install
mvn -f benchmarks/pom.xml package
java -jar benchmarks/target/benchmarks.jar
```

The manually dispatched **JMH benchmark** GitHub workflow accepts an include regex and a fork count from 1 to 8 and uploads JSON results; it fails if a benchmark does.

## Continuous integration

GitHub Actions runs the complete Maven test suite and the tests of the real windows on Ubuntu, builds and smoke-tests the JMH harness, and verifies the JDK 25 AOT-training path for pull requests and every push to `main`. A Windows smoke job runs the platform-sensitive persistence tests, creates the AOT cache through the native PowerShell launcher and verifies that the cache can be loaded.
