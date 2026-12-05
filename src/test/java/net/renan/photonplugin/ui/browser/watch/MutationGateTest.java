package net.renan.photonplugin.ui.browser.watch;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MutationGateTest {
    @Test
    void remainsSuppressedUntilAllNestedMutationsEnd() {
        MutationGate gate = new MutationGate();
        gate.begin();
        gate.begin();
        assertTrue(gate.isSuppressed());
        gate.end();
        assertTrue(gate.isSuppressed());
        gate.end();
        assertTrue(gate.isSuppressed(), "recent filesystem echoes remain suppressed briefly");
    }

    @Test
    void unmatchedEndDoesNotCreateAnActiveMutation() {
        MutationGate gate = new MutationGate();
        gate.end();
        assertTrue(gate.isSuppressed(), "ending a mutation starts the echo grace period");
        gate.begin();
        gate.end();
        assertTrue(gate.isSuppressed());
    }
}
