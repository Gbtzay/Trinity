package org.trinityloader.bridge.fabric.transfer;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

/**
 * Minimal atomic transaction compatible with Fabric's {@code Transaction}
 * contract: registered rollback actions run in reverse order unless the
 * transaction is committed.
 */
public final class TransferTransaction implements AutoCloseable {
    private final Deque<Runnable> rollbackActions = new ArrayDeque<>();
    private boolean committed;
    private boolean closed;

    public void onRollback(Runnable action) {
        Objects.requireNonNull(action, "action must not be null");
        if (committed) {
            throw new IllegalStateException("Transaction already committed");
        }
        if (closed) {
            throw new IllegalStateException("Transaction already closed");
        }
        rollbackActions.push(action);
    }

    public void commit() {
        if (closed) {
            throw new IllegalStateException("Transaction already closed");
        }
        committed = true;
        rollbackActions.clear();
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (committed) {
            return;
        }

        RuntimeException failure = null;
        while (!rollbackActions.isEmpty()) {
            Runnable action = rollbackActions.pop();
            try {
                action.run();
            } catch (RuntimeException e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) {
            throw new IllegalStateException("Transfer transaction rollback failed", failure);
        }
    }

    public boolean isCommitted() {
        return committed;
    }

    public int pendingRollbacks() {
        return rollbackActions.size();
    }
}
