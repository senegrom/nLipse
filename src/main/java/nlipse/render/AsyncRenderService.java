package nlipse.render;

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;

/**
 * Bounded single-worker scheduler for interactive renders and durable exports.
 *
 * <p>Interactive work is latest-wins: a newer request replaces the pending one,
 * cancels a full render and suppresses its callbacks. A preview that is already
 * running is only cut short by a full request: during a drag it is the live
 * picture, and newer previews arrive faster than one is drawn. One durable
 * export may be active or queued and is never superseded by later
 * interaction.</p>
 */
public final class AsyncRenderService implements AutoCloseable {
    @FunctionalInterface
    public interface ExportOperation {
        void write(RenderResult result) throws Exception;
    }

    private static final class WorkItem {
        private final boolean export;
        private final RenderRequest request;
        private final Consumer<RenderResult> onSuccess;
        private final Consumer<Throwable> onFailure;
        private final ExportOperation exportOperation;
        private volatile boolean cancelled;

        WorkItem(final boolean export, final RenderRequest request,
                final Consumer<RenderResult> onSuccess,
                final Consumer<Throwable> onFailure,
                final ExportOperation exportOperation) {
            this.export = export;
            this.request = request;
            this.onSuccess = onSuccess;
            this.onFailure = onFailure;
            this.exportOperation = exportOperation;
        }

        boolean isPreview() {
            return request.quality() == RenderQuality.PREVIEW;
        }
    }

    private record Outcome(RenderResult result, Throwable failure) {
        static Outcome success(final RenderResult result) {
            return new Outcome(result, null);
        }

        static Outcome failure(final Throwable failure) {
            return new Outcome(null, failure);
        }
    }

    private final RenderEngine engine;
    private final Executor callbackExecutor;
    private final Object monitor = new Object();
    private final Thread worker;

    private long nextSequence;
    private long latestInteractiveSequence = -1;
    /** Interactive work up to this sequence was cancelled altogether, previews waiting for delivery included. */
    private long cancelledSequence;
    private WorkItem active;
    private WorkItem pendingInteractive;
    private WorkItem pendingExport;
    private volatile boolean closed;

    public AsyncRenderService(final RenderEngine engine) {
        this(engine, SwingUtilities::invokeLater);
    }

    public AsyncRenderService(final RenderEngine engine, final Executor callbackExecutor) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.callbackExecutor = Objects.requireNonNull(callbackExecutor, "callbackExecutor");
        worker = Thread.ofPlatform().name("nlipse-renderer").daemon().start(this::workerLoop);
    }

    public long submitInteractive(final RenderRequest request,
            final Consumer<RenderResult> onSuccess,
            final Consumer<Throwable> onFailure) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(onSuccess, "onSuccess");
        Objects.requireNonNull(onFailure, "onFailure");
        synchronized (monitor) {
            ensureOpen();
            final long sequence = ++nextSequence;
            latestInteractiveSequence = sequence;
            cancel(pendingInteractive);
            pendingInteractive = new WorkItem(false, request.withSequence(sequence),
                    onSuccess, onFailure, null);
            if (active != null && !active.export
                    && !(active.isPreview() && pendingInteractive.isPreview())) {
                cancel(active);
                worker.interrupt();
            }
            monitor.notifyAll();
            return sequence;
        }
    }

    /**
     * Attempts to enqueue one full-quality durable export.
     *
     * @return {@code false} when another export is already active or queued
     */
    public boolean submitExport(final RenderRequest request,
            final ExportOperation operation,
            final Consumer<RenderResult> onSuccess,
            final Consumer<Throwable> onFailure) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(onSuccess, "onSuccess");
        Objects.requireNonNull(onFailure, "onFailure");
        if (request.quality() != RenderQuality.FULL) {
            throw new IllegalArgumentException("Exports require a full-quality render");
        }
        synchronized (monitor) {
            ensureOpen();
            if (hasOutstandingExport()) {
                return false;
            }
            final long sequence = ++nextSequence;
            pendingExport = new WorkItem(true,
                    request.requiringExact().withSequence(sequence),
                    onSuccess, onFailure, operation);
            // Do not discard a display render that is already producing a
            // useful frame. The export has priority over queued interaction
            // once the active render finishes.
            monitor.notifyAll();
            return true;
        }
    }

    private void workerLoop() {
        while (true) {
            final WorkItem item;
            synchronized (monitor) {
                item = awaitNextItem();
                if (item == null) {
                    return;
                }
                active = item;
            }

            // Cancellation interrupts belong to the previous interactive task.
            Thread.interrupted();
            final Outcome outcome;
            try {
                outcome = execute(item);
            } finally {
                synchronized (monitor) {
                    if (active == item) {
                        active = null;
                    }
                }
            }
            dispatch(item, outcome);
        }
    }

    private WorkItem awaitNextItem() {
        while (!closed && pendingExport == null && pendingInteractive == null) {
            try {
                monitor.wait();
            } catch (final InterruptedException ignored) {
                // Re-evaluate closed state and pending work.
            }
        }
        if (closed) {
            return null;
        }
        if (pendingExport != null) {
            final WorkItem item = pendingExport;
            pendingExport = null;
            return item;
        }
        final WorkItem item = pendingInteractive;
        pendingInteractive = null;
        return item;
    }

    private Outcome execute(final WorkItem item) {
        final CancellationToken token = () -> item.cancelled
                || Thread.currentThread().isInterrupted() || closed;
        try {
            final RenderResult result = engine.render(item.request, token);
            validateResult(item.request, result);
            token.throwIfCancelled();
            if (item.export) {
                item.exportOperation.write(result);
                token.throwIfCancelled();
            }
            return Outcome.success(result);
        } catch (final RenderCancelledException ignored) {
            return null;
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return item.cancelled || closed ? null : Outcome.failure(interrupted);
        } catch (final OutOfMemoryError | StackOverflowError exhausted) {
            // A render too big for this heap fails like any other request. It
            // must not kill the only worker: every later submit would be
            // accepted and never run, leaving "Rendering…" on screen for good.
            return item.cancelled || closed ? null : Outcome.failure(exhausted);
        } catch (final VirtualMachineError fatal) {
            throw fatal;
        } catch (final Throwable failure) {
            return item.cancelled || closed ? null : Outcome.failure(failure);
        }
    }

    private static void validateResult(final RenderRequest request,
            final RenderResult result) {
        if (result == null) {
            throw new IllegalStateException("Render engine returned no result");
        }
        if (result.sequence() != request.sequence()
                || result.quality() != request.quality()
                || result.image().getWidth() != request.width()
                || result.image().getHeight() != request.height()) {
            throw new IllegalStateException(
                    "Render engine returned a result for a different request");
        }
        if (request.exactRequired() && result.precisionLimited()) {
            throw new IllegalStateException(
                    "Exact render exhausted its precision allowance");
        }
        result.renderPackage().ifPresent(completed -> {
            if (!completed.snapshot().equals(request.snapshot())
                    || completed.width() != request.width()
                    || completed.height() != request.height()
                    || completed.quality() != request.quality()) {
                throw new IllegalStateException(
                        "Render package does not match its request");
            }
        });
    }

    private void dispatch(final WorkItem item, final Outcome outcome) {
        if (outcome == null) {
            return;
        }
        try {
            callbackExecutor.execute(() -> {
                if (!shouldDeliver(item)) {
                    return;
                }
                if (outcome.failure() == null) {
                    item.onSuccess.accept(outcome.result());
                } else {
                    item.onFailure.accept(outcome.failure());
                }
            });
        } catch (final RuntimeException failed) {
            if (!closed) {
                System.err.println("Could not deliver render callback: " + failed.getMessage());
            }
        }
    }

    private boolean shouldDeliver(final WorkItem item) {
        synchronized (monitor) {
            final long sequence = item.request.sequence();
            return !closed && !item.cancelled
                    && (item.export || sequence == latestInteractiveSequence
                            || item.isPreview() && sequence > cancelledSequence);
        }
    }

    /** Cancels only interactive work; an accepted export remains durable. */
    public void cancel() {
        synchronized (monitor) {
            cancelledSequence = nextSequence;
            cancelInteractive(false);
        }
    }

    /**
     * Cancels interactive full renders, also one whose result waits for delivery:
     * once the user has changed something, it shows and measures a state that is
     * gone. Previews go on; they only show, and a newer one follows.
     */
    public void cancelFullRender() {
        synchronized (monitor) {
            cancelInteractive(true);
        }
    }

    private void cancelInteractive(final boolean keepPreviews) {
        latestInteractiveSequence = -1;
        if (pendingInteractive != null && !(keepPreviews && pendingInteractive.isPreview())) {
            cancel(pendingInteractive);
            pendingInteractive = null;
        }
        if (active != null && !active.export && !(keepPreviews && active.isPreview())) {
            cancel(active);
            worker.interrupt();
        }
    }

    private boolean hasOutstandingExport() {
        return pendingExport != null || active != null && active.export;
    }

    private static void cancel(final WorkItem item) {
        if (item != null) {
            item.cancelled = true;
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Render service is closed");
        }
    }

    /**
     * Waits up to the given time for the worker to stop after {@link #close()}.
     * The worker is a daemon thread, so without this an application that exits
     * right after closing would not let a cancelled export remove its
     * temporary file.
     *
     * @return whether the worker has stopped
     */
    public boolean awaitWorker(final long timeoutMillis) {
        try {
            worker.join(timeoutMillis);
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        return !worker.isAlive();
    }

    @Override
    public void close() {
        synchronized (monitor) {
            if (closed) {
                return;
            }
            closed = true;
            latestInteractiveSequence = -1;
            cancel(active);
            cancel(pendingInteractive);
            cancel(pendingExport);
            pendingInteractive = null;
            pendingExport = null;
            worker.interrupt();
            monitor.notifyAll();
        }
    }
}
