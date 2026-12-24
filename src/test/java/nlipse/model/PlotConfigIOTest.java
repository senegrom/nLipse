package nlipse.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import nlipse.render.Viewport;

class PlotConfigIOTest {
    @TempDir
    Path tempDirectory;

    @Test
    void setupSurvivesASaveLoadRoundTripExactly() throws Exception {
        final PlotConfig original = new PlotConfig(
                CurveType.CASSIN, CurveType.CASSIN.defaultParameter(),
                List.of(new Focus(-1.25, 0.5, 1), new Focus(1.75, -2.125, 0.375)),
                0.0625, 17.5, 42,
                new Viewport(-4.5, 3.25, -2.75, 5.5),
                false, true, false, true, false);
        final Path file = tempDirectory.resolve("setup.properties");

        PlotConfigIO.save(file, new PlotModel(original).snapshot());

        assertEquals(original, PlotConfigIO.load(file));
    }

    @Test
    void loadReportsTheOffendingKey() throws Exception {
        final Path file = tempDirectory.resolve("broken.properties");
        Files.writeString(file, """
                format=1
                curveType=CASSIN
                focus.count=1
                focus.0.x=not-a-number
                """);
        final IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> PlotConfigIO.load(file));
        assertTrue(failure.getMessage().contains("focus.0.x"));
    }

    /** A setup that is not UTF-8 is named: the decoder said only "Input length = 1". */
    @Test
    void aSetupThatIsNotUtf8NamesTheFile() throws Exception {
        final Path file = tempDirectory.resolve("ansi.properties");
        // 0xE4, an ANSI editor's "ä" in a comment, is not UTF-8
        Files.write(file, new byte[] {'#', ' ', 'M', (byte) 0xE4, 'r', 'z', '\n',
                'f', 'o', 'r', 'm', 'a', 't', '=', '1', '\n'});
        final IOException failure = assertThrows(IOException.class, () -> PlotConfigIO.load(file));
        assertTrue(failure.getMessage().contains(file.toString()), failure.getMessage());
        assertTrue(failure.getMessage().contains("UTF-8"), failure.getMessage());
    }

    /** The message was only the path, here and below. */
    @Test
    void aMissingSetupIsReportedAsMissing() {
        final Path file = tempDirectory.resolve("missing.properties");
        assertEquals("The file does not exist: " + file,
                assertThrows(IOException.class, () -> PlotConfigIO.load(file)).getMessage());
    }

    @Test
    void aSetupThatMayNotBeReadIsReportedAsForbidden() throws Exception {
        final Path file = tempDirectory.resolve("forbidden.properties");
        assumeTrue(file.getFileSystem().supportedFileAttributeViews().contains("posix"));
        PlotConfigIO.save(file, new PlotModel(PlotConfig.defaults()).snapshot());
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("-w-------"));
        assumeTrue(!Files.isReadable(file), "root may read everything");
        assertEquals("No permission to read the file: " + file,
                assertThrows(IOException.class, () -> PlotConfigIO.load(file)).getMessage());
    }

    /**
     * Windows PowerShell 5.1 and some editors start UTF-8 text with a byte order mark. It
     * used to join the first key, so this setup was reported as missing 'format'.
     */
    @Test
    void aByteOrderMarkBeforeTheFirstKeyIsSkipped() throws Exception {
        final Path file = tempDirectory.resolve("marked.properties");
        Files.writeString(file, Character.toString(0xFEFF) + """
                format=1
                curveType=LIPSE
                focus.count=1
                focus.0.x=0.5
                focus.0.y=-0.25
                focus.0.weight=1
                distanceMin=0
                distanceMax=2
                curveCount=5
                viewport.xMin=-1
                viewport.xMax=1
                viewport.yMin=-1
                viewport.yMax=1
                showBackground=true
                showExtrema=true
                antiAlias=true
                logSpacing=false
                """);
        final byte[] start = Files.readAllBytes(file);
        assertEquals(0xEFBBBF, (start[0] & 0xFF) << 16 | (start[1] & 0xFF) << 8 | start[2] & 0xFF,
                "the file must begin with the UTF-8 byte order mark");

        assertEquals(new PlotConfig(CurveType.LIPSE, CurveType.LIPSE.defaultParameter(),
                List.of(new Focus(0.5, -0.25, 1)),
                0, 2, 5, new Viewport(-1, 1, -1, 1),
                true, true, true, false, true), PlotConfigIO.load(file));
    }

    /** Looking for the mark must not trip over a file that ends before its first character. */
    @Test
    void anEmptySetupIsReportedAsMissingItsFormat() throws Exception {
        final Path file = tempDirectory.resolve("empty.properties");
        Files.write(file, new byte[0]);
        final IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> PlotConfigIO.load(file));
        assertTrue(failure.getMessage().contains("'format'"), failure.getMessage());
    }

    @Test
    void unknownFormatVersionIsRejected() throws Exception {
        final Path file = tempDirectory.resolve("future.properties");
        Files.writeString(file, "format=99\n");
        final IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> PlotConfigIO.load(file));
        assertTrue(failure.getMessage().contains("format 99"));
    }

    @Test
    void applyReplacesModelStateAndClearsSelection() {
        final PlotModel model = new PlotModel(PlotConfig.defaults());
        model.setSelectedFocusIndex(1);
        final PlotConfig loaded = new PlotConfig(
                CurveType.HYPERB, CurveType.HYPERB.defaultParameter(),
                List.of(new Focus(9, 9, 2)),
                1, 2, 3,
                new Viewport(-1, 1, -1, 1),
                false, false, false, false, false);

        model.apply(loaded);

        final PlotSnapshot state = model.snapshot();
        assertEquals(loaded, new PlotConfig(state.curveType(), state.familyParameter(),
                state.foci(), state.distanceMin(), state.distanceMax(), state.curveCount(),
                state.viewport(), state.showBackground(), state.showExtrema(),
                state.antiAlias(), state.logSpacing(), state.showLegend()));
        assertEquals(-1, model.getSelectedFocusIndex());
        model.resetViewport();
        assertEquals(loaded.viewport(), model.getViewport());
    }
    @Test
    void everyCurveFamilySurvivesPersistence() throws Exception {
        for (final CurveType type : CurveType.values()) {
            final PlotConfig config = new PlotConfig(type, type.defaultParameter(),
                    List.of(new Focus(0, 0, 1)),
                    -2, 3, 5, new Viewport(-1, 1, -1, 1),
                    true, true, true, type.defaultLogSpacing(), true);
            final Path file = tempDirectory.resolve(type.name() + ".properties");

            PlotConfigIO.save(file, new PlotModel(config).snapshot());

            assertEquals(config, PlotConfigIO.load(file));
        }
    }

    @Test
    void invalidCurveFamilyReportsAllValidNames() throws Exception {
        final Path file = tempDirectory.resolve("unknown-family.properties");
        final PlotConfig config = PlotConfig.defaults();
        PlotConfigIO.save(file, new PlotModel(config).snapshot());
        Files.writeString(file, Files.readString(file)
                .replace("curveType=LIPSE", "curveType=UNKNOWN"));

        final IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> PlotConfigIO.load(file));
        for (final CurveType type : CurveType.values()) {
            assertTrue(failure.getMessage().contains(type.name()));
        }
    }

    @Test
    void parameterizedFamilyAndInfinitySurvivePersistence() throws Exception {
        final PlotConfig config = new PlotConfig(CurveType.POWER_MEAN,
                Double.POSITIVE_INFINITY,
                List.of(new Focus(0, 0, 1), new Focus(1, 0, 2)),
                0, 5, 7, new Viewport(-2, 2, -2, 2),
                true, false, true, false, true);
        final Path file = tempDirectory.resolve("power-mean.properties");

        PlotConfigIO.save(file, new PlotModel(config).snapshot());

        assertEquals(config, PlotConfigIO.load(file));
        assertTrue(Files.readString(file).contains("familyParameter=Infinity"));
    }

    @Test
    void powerParameterAcceptsHumanReadableInfinityInSetupFiles() throws Exception {
        final PlotConfig source = new PlotConfig(CurveType.POWER_MEAN, 1,
                List.of(new Focus(0, 0, 1)),
                0, 2, 5, new Viewport(-1, 1, -1, 1),
                true, true, true, false, true);
        final Path file = tempDirectory.resolve("unicode-infinity.properties");
        PlotConfigIO.save(file, new PlotModel(source).snapshot());
        Files.writeString(file, Files.readString(file)
                .replace("familyParameter=1.0", "familyParameter=−∞"));

        assertEquals(Double.NEGATIVE_INFINITY, PlotConfigIO.load(file).familyParameter());
    }

    @Test
    void oldSetupWithoutFamilyParameterUsesTheFamilyDefault() throws Exception {
        final PlotConfig source = new PlotConfig(CurveType.GAUSSIAN,
                CurveType.GAUSSIAN.defaultParameter(),
                List.of(new Focus(0, 0, 1)),
                -1, 1, 5, new Viewport(-1, 1, -1, 1),
                true, true, true, false, true);
        final Path file = tempDirectory.resolve("old-setup.properties");
        PlotConfigIO.save(file, new PlotModel(source).snapshot());
        Files.writeString(file, Files.readString(file)
                .replaceAll("(?m)^familyParameter=.*\\R", ""));

        assertEquals(CurveType.GAUSSIAN.defaultParameter(),
                PlotConfigIO.load(file).familyParameter(), 0);
    }

    @Test
    void oldSetupWithoutShowLegendDefaultsToVisible() throws Exception {
        final PlotConfig source = new PlotConfig(
                CurveType.LIPSE, CurveType.LIPSE.defaultParameter(),
                List.of(new Focus(0, 0, 1)),
                0, 2, 5, new Viewport(-1, 1, -1, 1),
                true, true, true, false, false);
        final Path file = tempDirectory.resolve("pre-legend.properties");
        PlotConfigIO.save(file, new PlotModel(source).snapshot());
        Files.writeString(file, Files.readString(file)
                .replaceAll("(?m)^showLegend=.*\\R", ""));

        assertTrue(PlotConfigIO.load(file).showLegend());
    }

    @Test
    void invalidFamilyParameterNamesTheOffendingKey() throws Exception {
        final PlotConfig source = new PlotConfig(CurveType.GAUSSIAN,
                CurveType.GAUSSIAN.defaultParameter(), List.of(new Focus(0, 0, 1)),
                -1, 1, 5, new Viewport(-1, 1, -1, 1),
                true, true, true, false, true);
        final Path file = tempDirectory.resolve("bad-parameter.properties");
        PlotConfigIO.save(file, new PlotModel(source).snapshot());
        Files.writeString(file, Files.readString(file)
                .replace("familyParameter=1.0", "familyParameter=0"));

        final IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> PlotConfigIO.load(file));
        assertTrue(failure.getMessage().contains("familyParameter"));
    }

    @Test
    void saveReplacesTheTargetWithoutLeavingTemporaryFiles() throws Exception {
        final Path file = tempDirectory.resolve("atomic.properties");
        final PlotModel model = new PlotModel(PlotConfig.defaults());

        PlotConfigIO.save(file, model.snapshot());
        model.setFocusPosition(0, 12.5, -8.25);
        PlotConfigIO.save(file, model.snapshot());

        assertEquals(12.5, PlotConfigIO.load(file).foci().get(0).x(), 0);
        try (var children = Files.list(tempDirectory)) {
            assertEquals(List.of(file), children.sorted().toList());
        }
    }

}
