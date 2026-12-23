package nlipse.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import nlipse.render.Viewport;
import org.junit.jupiter.api.Test;

class PlotModelTest {
    @Test
    void snapshotsAreIndependentOfLaterMutations() {
        final PlotModel model = new PlotModel(PlotConfig.defaults());
        final PlotSnapshot before = model.snapshot();
        model.setFocusPosition(0, 99, 100);
        final PlotSnapshot after = model.snapshot();
        assertNotEquals(before.foci().get(0), after.foci().get(0));
        assertEquals(2, before.foci().get(0).x(), 1e-12);
    }

    @Test
    void removingSelectedFocusClearsSelection() {
        final PlotModel model = new PlotModel(PlotConfig.defaults());
        model.setSelectedFocusIndex(1);
        assertTrue(model.removeFocus(1));
        assertEquals(-1, model.getSelectedFocusIndex());
        assertEquals(2, model.getFocusCount());
    }

    @Test
    void removingBelowSelectionShiftsSelectionDown() {
        final PlotModel model = new PlotModel(PlotConfig.defaults());
        model.setSelectedFocusIndex(2);
        assertTrue(model.removeFocus(0));
        assertEquals(1, model.getSelectedFocusIndex());
    }

    @Test
    void lastFocusCannotBeRemoved() {
        final PlotModel model = new PlotModel(PlotConfig.defaults());
        model.removeFocus(2);
        model.removeFocus(1);
        assertEquals(1, model.getFocusCount());
        org.junit.jupiter.api.Assertions.assertFalse(model.removeFocus(0));
    }

    @Test
    void invalidDistanceRangesAreRejected() {
        final PlotModel model = new PlotModel(PlotConfig.defaults());
        assertThrows(IllegalArgumentException.class, () -> model.setDistanceRange(2, 1));
        assertThrows(IllegalArgumentException.class,
                () -> model.setDistanceRange(Double.NaN, 1));
    }

    @Test
    void canonicalizesSignedZeroLevelState() {
        final PlotConfig defaults = PlotConfig.defaults();
        final PlotConfig config = new PlotConfig(defaults.curveType(),
                defaults.familyParameter(), defaults.foci(), -0.0, 0.0,
                defaults.curveCount(), defaults.viewport(), defaults.showBackground(),
                defaults.showExtrema(), defaults.antiAlias(), defaults.logSpacing(),
                defaults.showLegend());
        final PlotModel model = new PlotModel(config);

        assertEquals(Double.doubleToLongBits(0.0),
                Double.doubleToLongBits(config.distanceMin()));
        assertEquals(Double.doubleToLongBits(0.0),
                Double.doubleToLongBits(model.snapshot().distanceMin()));

        model.setDistanceRange(-0.0, -0.0);
        assertEquals(Double.doubleToLongBits(0.0),
                Double.doubleToLongBits(model.getDistanceMin()));
        assertEquals(Double.doubleToLongBits(0.0),
                Double.doubleToLongBits(model.getDistanceMax()));
    }

    /** The setup dialog offers the levels of the last session, which belong to its field and its view. */
    @Test
    void levelsAreLeftOverWhereOnlyTheFieldOrTheViewWasChanged() {
        final PlotConfig last = PlotConfig.defaults();
        assertFalse(last.hasLevelsLeftOverFrom(last), "opened as it was");
        assertFalse(changed(last, last.foci(), 1, last.viewport()).hasLevelsLeftOverFrom(last), "typed");
        final List<Focus> moved = List.of(new Focus(5, 5, 1));
        assertFalse(changed(last, moved, 1, last.viewport()).hasLevelsLeftOverFrom(last), "typed for other foci");

        final double minimum = last.distanceMin();
        assertTrue(changed(last, moved, minimum, last.viewport()).hasLevelsLeftOverFrom(last), "other foci");
        assertTrue(changed(last, last.foci(), minimum, new Viewport(0, 1, 0, 1)).hasLevelsLeftOverFrom(last),
                "another view");
    }

    private static PlotConfig changed(final PlotConfig config, final List<Focus> foci,
            final double distanceMin, final Viewport viewport) {
        return new PlotConfig(config.curveType(), config.familyParameter(), foci, distanceMin,
                config.distanceMax(), config.curveCount(), viewport, config.showBackground(),
                config.showExtrema(), config.antiAlias(), config.logSpacing(), config.showLegend());
    }

    @Test
    void familyParametersAreValidatedAndIncludedInSnapshots() {
        final PlotModel model = new PlotModel(PlotConfig.defaults());
        model.setCurveType(CurveType.POWER_MEAN);
        assertEquals(CurveType.POWER_MEAN.defaultParameter(), model.getFamilyParameter(), 0);

        model.setFamilyParameter(Double.NEGATIVE_INFINITY);
        assertEquals(Double.NEGATIVE_INFINITY, model.snapshot().familyParameter());

        model.setCurveType(CurveType.GAUSSIAN);
        assertEquals(CurveType.GAUSSIAN.defaultParameter(), model.getFamilyParameter(), 0);
        assertThrows(IllegalArgumentException.class, () -> model.setFamilyParameter(0));
    }

    @Test
    void modelEnforcesTheSharedFocusLimit() {
        final java.util.List<Focus> foci = java.util.stream.IntStream
                .range(0, PlotConfig.MAX_FOCI)
                .mapToObj(index -> new Focus(index, 0, 1))
                .toList();
        final PlotConfig config = new PlotConfig(CurveType.LIPSE,
                CurveType.LIPSE.defaultParameter(), foci,
                0, 1, 1, new nlipse.render.Viewport(-1, 1, -1, 1),
                true, true, true, false, true);
        final PlotModel model = new PlotModel(config);

        assertThrows(IllegalStateException.class,
                () -> model.addFocus(new Focus(0, 0, 1)));
    }

}
