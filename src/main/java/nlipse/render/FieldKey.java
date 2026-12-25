package nlipse.render;

/** Cache key for data that changes the sampled scalar field. The lattice knows the size of the picture. */
record FieldKey(FieldIdentity identity, SamplingLattice samplingLattice, int sampleStep) {
    static FieldKey from(final RenderRequest request) {
        final var snapshot = request.snapshot();
        return new FieldKey(
                new FieldIdentity(snapshot.curveType(), snapshot.familyParameter(), snapshot.foci()),
                snapshot.viewport().samplingLattice(request.width(), request.height()),
                request.quality().sampleStep());
    }

    FieldKey withSampleStep(final int newSampleStep) {
        return new FieldKey(identity, samplingLattice, newSampleStep);
    }
}
